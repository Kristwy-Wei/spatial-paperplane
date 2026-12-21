package com.example.spatialpaperplane.quality

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.components.FlightEnd
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.ecs.systems.HandThrowSystem
import com.example.spatialpaperplane.ecs.systems.GlideMotion
import com.example.spatialpaperplane.ecs.systems.ThrowMotion
import com.example.spatialpaperplane.ecs.systems.LandingChallenge
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** Debug APK only. Synthetic joints exercise the real ECS on the connected, scanned room. */
class SelfTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        execute(context, intent) { pending.finish() }
    }

    internal fun execute(context: Context, intent: Intent, onComplete: () -> Unit) {
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val command = intent.getStringExtra("command") ?: "snapshot"
                if (command == "coordinate-probe") {
                    val owner = GameplayManager.planeRoot.getParent() ?: error("No scene")
                    val probe = com.pico.spatial.core.ecs.Entity()
                    probe.components.set(com.pico.spatial.core.ecs.AnchorComponent(
                        com.pico.spatial.core.ecs.anchor.AnchorTarget.createCameraTarget(),
                        com.pico.spatial.core.ecs.AnchorComponent.TrackingMode.CONTINUOUS))
                    owner.addChild(probe)
                    try {
                        val rows = JSONArray()
                        repeat(10) {
                            delay(100)
                            rows.put(JSONObject().put("nativeCamera", owner.convertPositionFrom(Vector3.ZERO, probe).toString())
                                .put("providerCamera", GameplayManager.cameraAnchor?.let { owner.convertPositionFrom(Vector3.ZERO, it) }.toString())
                                .put("scanBounds", MeshScanManager.boundsSummary()))
                        }
                        val anchors = com.pico.spatial.sense.mesh.MeshTrackingManager.loadAllAnchors()
                        val differences = anchors.mapNotNull { anchor ->
                            val entity = MeshScanManager.root.getChildren().firstOrNull {
                                it.getName() == "RoomMesh_${anchor.anchorUUID.toString().take(8)}"
                            } ?: return@mapNotNull null
                            val tx = entity.components[TransformComponent::class.java] ?: return@mapNotNull null
                            (MeshScanManager.root.convertPositionFrom(anchor.transform.position, null) - tx.position).length()
                        }
                        context.filesDir.resolve("coordinate-probe.json").writeText(JSONObject()
                            .put("pid", android.os.Process.myPid()).put("rows", rows)
                            .put("anchorPosesCompared", differences.size).put("maxAnchorPoseDifference", differences.maxOrNull())
                            .put("snapshotReady", MeshScanManager.snapshotReady).toString(2))
                    } finally { probe.destroy() }
                    return@launch
                }
                if (command == "soak") {
                    SoakSession.start(context, intent.getIntExtra("seconds", 1800),
                        intent.getStringExtra("profile") ?: "mixed")
                    return@launch
                }
                if (command == "soak-status") {
                    context.filesDir.resolve("soak-status.json").writeText(SoakSession.status().toString(2))
                    return@launch
                }
                if (command == "soak-stop") {
                    SoakSession.stop()
                    return@launch
                }
                if (command == "mesh-geometry") {
                    withTimeout(10_000) { while (GameState.meshCount == 0) delay(50) }
                    val rows = MeshScanManager.root.getChildren().map { entity ->
                        val mesh = checkNotNull(entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.mesh)
                        val positions = mesh.getPositions()
                        val indices = mesh.getTriangleIndices()
                        JSONObject().put("name", entity.getName()).put("id", entity.id)
                            .put("vertexCount", positions.size / 3).put("indexCount", indices.size)
                            .put("triangleCount", mesh.getTriangleCount()).put("bounds", mesh.getBoundingBox().toString())
                            .put("valid", positions.isNotEmpty() && positions.size % 3 == 0 && indices.isNotEmpty() &&
                                indices.size % 3 == 0 && indices.all { it in 0 until positions.size / 3 })
                    }
                    context.filesDir.resolve("mesh-geometry.json").writeText(JSONObject()
                        .put("pid", android.os.Process.myPid()).put("meshCount", GameState.meshCount)
                        .put("allGeometryReadable", rows.isNotEmpty() && rows.all { it.getBoolean("valid") })
                        .put("rows", JSONArray(rows)).toString(2))
                    return@launch
                }
                if (command == "coverage-probes") {
                    val plane = checkNotNull(GameplayManager.getCurrentPlane())
                    val root = GameplayManager.planeRoot
                    val grab = checkNotNull(plane.components[TransformComponent::class.java]).position
                    val start = grab + Vector3(0f, 0.65f, 0f)
                    val directions = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f),
                        Vector3(0f,0f,1f), Vector3(0f,0f,-1f), Vector3(0f,-1f,0f))
                    val rows = directions.map { direction ->
                        val hit = root.scene!!.rayCast(start, direction, 8f, CollisionCastHitMode.NEAREST,
                            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root).results.firstOrNull()
                        JSONObject().put("direction", "$direction").put("start", "$start")
                            .put("startCovered", MeshScanManager.contains(start, root))
                            .put("releaseCovered", MeshScanManager.contains(start + direction * 0.126f, root))
                            .put("hitDistance", hit?.distance).put("hitName", hit?.entity?.getName())
                    }
                    context.filesDir.resolve("coverage-probes.json").writeText(JSONObject()
                        .put("pid", android.os.Process.myPid()).put("grab", "$grab")
                        .put("bounds", MeshScanManager.boundsSummary()).put("rows", JSONArray(rows)).toString(2))
                    return@launch
                }
                if (command == "coverage-diagnostic") {
                    val plane = checkNotNull(GameplayManager.getCurrentPlane())
                    val root = GameplayManager.planeRoot
                    val grab = checkNotNull(plane.components[TransformComponent::class.java]).position
                    val points = listOf(grab, grab + Vector3(0f, 0.65f, 0f),
                        grab + Vector3(-0.126f, 0.65f, 0f), grab + Vector3(0f, 0.65f, -0.126f))
                    val rows = points.map { point ->
                        val hit = root.scene!!.rayCast(point, Vector3(0f,-1f,0f), 8f,
                            CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root)
                            .results.firstOrNull()
                        val entity = hit?.entity
                        val tx = entity?.components?.get(TransformComponent::class.java)
                        val mesh = entity?.components?.get(com.pico.spatial.core.ecs.ModelComponent::class.java)?.mesh
                        val positions = mesh?.getPositions()
                        val indices = mesh?.getTriangleIndices()
                        val meshPoint = MeshScanManager.root.convertPositionFrom(point, root)
                        val rebuilt = if (positions != null && indices != null && tx != null)
                            com.example.spatialpaperplane.manager.RoomCoverageSnapshot.create(positions, indices,
                                tx.position, tx.quaternion) else null
                        JSONObject().put("point", "$point").put("coverage", MeshScanManager.contains(point,root))
                            .put("hit",entity?.getName()).put("hitDistance",hit?.distance)
                            .put("hitPosition", "${hit?.position}").put("meshPoint", "$meshPoint")
                            .put("entityPosition", "${tx?.position}").put("entityRotation", "${tx?.quaternion}")
                            .put("rebuiltCoverage",rebuilt?.coversBelow(meshPoint))
                            .put("positions",positions?.let { JSONArray(it.toList()) })
                            .put("indices",indices?.let { JSONArray(it.toList()) })
                    }
                    context.filesDir.resolve("coverage-diagnostic.json").writeText(JSONObject()
                        .put("pid",android.os.Process.myPid()).put("bounds",MeshScanManager.boundsSummary())
                        .put("rows",JSONArray(rows)).toString(2))
                    return@launch
                }
                if (command == "probe-throw") {
                    withTimeout(10_000) {
                        while (!GameState.roomReady || GameplayManager.getCurrentPlane() == null) delay(50)
                    }
                    val savedHelp = GameState.showHelp
                    HandState.testInput = true
                    GameState.showHelp = false
                    val rows = JSONArray()
                    try {
                        GameplayManager.spawnPlane(forceRespawn = true)
                        val plane = checkNotNull(GameplayManager.getCurrentPlane())
                        val root = GameplayManager.planeRoot
                        val grab = checkNotNull(plane.components[TransformComponent::class.java]).position
                        val start = grab + Vector3(0f,0.65f,0f)
                        val direction = Vector3(0f,0f,-1f)
                        val hit = root.scene!!.rayCast(start, direction,8f,
                            CollisionCastHitMode.NEAREST,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),root)
                            .results.firstOrNull()
                        rows.put(JSONObject().put("stage","before").put("snapshot",snapshot())
                            .put("target",hit?.entity?.getName()).put("hitDistance",hit?.distance))
                        repeat(8) { SyntheticHands.feedHand(grab,true,true); delay(16) }
                        repeat(15) { i -> SyntheticHands.feedHand(grab + Vector3(0f,0.65f*(i+1)/15,0f),true,true);delay(16) }
                        repeat(7) { i -> SyntheticHands.feedHand(start + direction * (i*0.018f),true,true);delay(16) }
                        rows.put(JSONObject().put("stage","before-release").put("snapshot",snapshot())
                            .put("releaseCovered",MeshScanManager.contains(start+direction*0.126f,root)))
                        SyntheticHands.feedHand(start + direction * 0.126f,false,true)
                        delay(32)
                        rows.put(JSONObject().put("stage","after-release").put("snapshot",snapshot())
                            .put("samePlane",GameplayManager.getCurrentPlane()===plane))
                        context.filesDir.resolve("probe-throw.json").writeText(JSONObject()
                            .put("pid",android.os.Process.myPid()).put("rows",rows).toString(2))
                    } finally {
                        HandState.testInput = false
                        HandState.right = null; HandState.left = null
                        GameplayManager.spawnPlane(forceRespawn = true)
                        GameState.showHelp = savedHelp
                    }
                    return@launch
                }
                if (command == "run") runTests(context) else {
                    if (command == "restore") {
                        GameState.coins = intent.getIntExtra("coins", GameState.coins)
                        GameState.saveProgress()
                    }
                    if (command == "start") { GameState.showHelp = false; GameplayManager.spawnPlane() }
                    context.filesDir.resolve("selftest-snapshot.json").writeText(snapshot(includeHandDiagnostics = true).toString(2))
                    Log.i(TAG, "Snapshot: ${snapshot()}")
                }
            } catch (e: Exception) {
                context.filesDir.resolve("selftest-error.txt").writeText(e.stackTraceToString())
                Log.e(TAG, "Selftest failed", e)
            } finally { onComplete() }
        }
    }

    private fun snapshot(includeHandDiagnostics: Boolean = false): JSONObject {
        val plane = GameplayManager.getCurrentPlane()
        val comp = plane?.components?.get(PaperPlaneComponent::class.java)
        val tx = plane?.components?.get(TransformComponent::class.java)
        val root = GameplayManager.planeRoot
        val camera = GameplayManager.cameraAnchor
        fun vec(p: Vector3?) = if (p == null) JSONObject.NULL else JSONArray(listOf(p.x, p.y, p.z))
        return JSONObject().put("meshCount", GameState.meshCount).put("coins", GameState.coins)
            .put("roomReady", GameState.roomReady).put("roomReadStatus", GameState.roomReadStatus)
            .put("roomCalibrationConfirmed", GameState.roomCalibrationConfirmed)
            .put("meshTrackingState", MeshScanManager.trackingState)
            .put("roomGeometryFrozen", MeshScanManager.frozen)
            .put("meshLoadingStage", MeshScanManager.loadingStage)
            .put("roomReadAttempts", GameState.roomReadAttempts)
            .put("roomReadRevision", GameState.roomReadRevision)
            .put("roomCalibrationPending", GameState.roomCalibrationPending)
            .put("roomCalibrationReturns", GameState.roomCalibrationReturns)
            .put("roomCalibrationError", GameState.roomCalibrationError)
            .put("totalDistance", GameState.totalDistance)
            .put("unlockedPlanes", JSONArray(GameState.unlockedPlanes.filterValues { it }.keys.map { it.name }))
            .put("lastLaunchSpeed", GameState.lastLaunchSpeed)
            .put("releaseDiagnostics", JSONArray((if (includeHandDiagnostics) HandThrowSystem.releaseDiagnostics() else emptyList()).map { row ->
                JSONObject().put("synthetic",row.synthetic).put("right",row.right).put("pinch",row.pinch)
                    .put("samples",row.samples).put("sampleSpanMs",row.sampleSpanMs)
                    .put("newestSampleAgeMs",row.newestSampleAgeMs).put("handVelocity",vec(row.handVelocity))
                    .put("launchVelocity",vec(row.launchVelocity)).put("planePosition",vec(row.planePosition))
            }))
            .put("showHelp", GameState.showHelp)
            .put("handDiagnostics", JSONArray((if (includeHandDiagnostics) HandThrowSystem.diagnostics() else emptyList()).map { row ->
                JSONObject().put("frameAgeMs", row.frameAgeMs).put("right", row.right)
                    .put("pinch", row.pinch).put("distance", row.distance).put("reason", row.reason)
                    .put("handPosition", vec(row.handPosition)).put("planePosition", vec(row.planePosition))
                    .put("cameraPosition", vec(row.cameraPosition))
            }))
            .put("lastThrowRejection", GameplayManager.lastThrowRejection)
            .put("lastThrowRejectedPosition", vec(GameplayManager.lastThrowRejectedPosition))
            .put("status", GameState.status).put("lastResult", GameState.lastResult)
            .put("parent", plane?.getParent()?.getName()).put("planePosition", vec(tx?.position))
            .put("cameraPosition", vec(camera?.let { root.convertPositionFrom(Vector3.ZERO, it) }))
            .put("insideScanBounds", tx?.position?.let { MeshScanManager.contains(it) })
            .put("held", comp?.isBeingHeld).put("hit", comp?.hasHitMesh)
            .put("endReason", comp?.endReason?.name)
            .put("flightTime", comp?.flightTime).put("distance", GameState.currentDistance)
            .put("scanBounds", MeshScanManager.boundsSummary())
            .put("coverageRevision", MeshScanManager.coverageRevision)
            .put("rayProbes", JSONArray(listOf(2u, 4u, UInt.MAX_VALUE).map { group ->
                val origin = tx?.position ?: Vector3.ZERO
                val hits = root.scene?.rayCast(origin, Vector3(0f, -1f, 0f), 20f,
                    CollisionCastHitMode.ALL, CollisionGroup(group), root)?.results.orEmpty()
                "$group: ${hits.map { it.entity.getName() + ":" + it.distance }}"
            }))
    }

    private suspend fun runTests(context: Context) {
        check(!HandState.testInput) { "A selftest is already running" }
        val runId = System.currentTimeMillis()
        context.filesDir.resolve("selftest.json").writeText(JSONObject().put("runId", runId)
            .put("complete", false).put("pid", android.os.Process.myPid()).put("results", JSONArray()).toString())
        // A fresh launch reads calibration asynchronously. Await readiness before owning input.
        try {
            check(GameState.roomCalibrationConfirmed) { "System room calibration has not been confirmed" }
            withTimeout(10_000) {
                while (!GameState.roomReady || GameState.meshCount == 0 || GameplayManager.planeRoot.scene == null) delay(50)
            }
        } catch (e: Exception) {
            context.filesDir.resolve("selftest.json").writeText(JSONObject().put("runId",runId)
                .put("pid",android.os.Process.myPid()).put("complete",false).put("error",e.toString())
                .put("results",JSONArray()).toString(2))
            throw e
        }
        check(GameState.meshCount > 0) { "No scanned room meshes" }
        val results = JSONArray()
        var error: String? = null
        val savedCoins = GameState.coins; val savedBest = GameState.bestDistance
        val savedType = GameState.currentPlane; val savedHelp = GameState.showHelp
        val savedResult = GameState.lastResult
        val savedLastDistance = GameState.lastFlightDistance
        val savedUpgrades = GameState.upgrades.toMap()
        val savedTotalDistance = GameState.totalDistance
        val savedUnlocked = GameState.unlockedPlanes.toMap()
        val savedRecord = GameState.lastFlightWasRecord
        val savedUnlockMessage = GameState.lastUnlockMessage
        val savedChallenge = GameState.challengeIndex
        val savedChallengeCompleted = GameState.lastChallengeCompleted
        val savedChallengeTarget = GameState.lastChallengeTarget
        val savedLandingHits = GameState.landingHits
        val savedLandingHit = GameState.lastLandingHit
        val savedBounceCount = GameState.lastBounceCount
        val savedTrickBonus = GameState.lastTrickBonus
        HandState.testInput = true
        GameState.upgrades.clear()
        fun record(name: String, passed: Boolean, evidence: Any) {
            results.put(JSONObject().put("name", name).put("passed", passed).put("evidence", evidence))
            Log.i(TAG, "$name ${if (passed) "PASS" else "FAIL"}: $evidence")
        }
        try {
            record("default-entry-has-no-help-gate", !GameState.showHelp && GameplayManager.canThrow() && GameState.roomReady,
                "Normal launch state before any guide override; help=$savedHelp ${GameState.roomReadStatus}")
            val hud = GameplayManager.planeRoot.getParent()?.getChildren()?.firstOrNull {
                it.components[com.pico.spatial.core.ecs.AccessibilityComponent::class.java]?.label == "飞行状态"
            }
            val hudAnchor = hud?.components?.get(com.pico.spatial.core.ecs.AnchorComponent::class.java)
            record("hud-uses-continuous-camera-following", hudAnchor?.trackingMode ==
                com.pico.spatial.core.ecs.AnchorComponent.TrackingMode.CONTINUOUS &&
                (hudAnchor.positionOffset-Vector3(0f,0.36f,-1.2f)).length() < 0.001f,
                "Native camera AnchorComponent mode=${hudAnchor?.trackingMode} offset=${hudAnchor?.positionOffset}; not a physical head-motion test")
            record("flight-audio-prepared-before-release", GameplayManager.flightAudioPrepared() && !GameplayManager.audioIsPlaying(),
                "Audio decoded before grab/release; prepared=${GameplayManager.flightAudioPrepared()}")
            val entryPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val entryTransform = checkNotNull(entryPlane.components[TransformComponent::class.java])
            val entryRoot = GameplayManager.planeRoot
            val realSurface = entryRoot.scene!!.rayCast(entryTransform.position + Vector3(0f,0.5f,0f),
                Vector3(0f,-1f,0f),20f,CollisionCastHitMode.NEAREST,
                CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),entryRoot).results.first()
            entryTransform.position = realSurface.position - Vector3(0f,0.1f,0f)
            GameState.planeGrabbed = false
            GameplayManager.onScanCoverageChanged()
            val settledSurface = withTimeoutOrNull(1500) {
                var current = realSurface
                while (true) {
                    GameplayManager.refreshRoomReadiness()
                    val hit = entryRoot.scene!!.rayCast(entryTransform.position + Vector3(0f,1f,0f), Vector3(0f,-1f,0f),
                        20f,CollisionCastHitMode.NEAREST,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),entryRoot)
                        .results.firstOrNull()
                    if (hit != null) current = hit
                    if (GameState.roomReady && entryTransform.position.y > current.position.y + 0.1f &&
                        MeshScanManager.contains(entryTransform.position,entryRoot)) break
                    delay(20)
                }
                current
            }
            record("idle-plane-rests-above-real-scanned-surface", settledSurface != null &&
                MeshScanManager.isRoomMesh(settledSurface.entity), "settledSurface=${settledSurface?.position} plane=${entryTransform.position}")
            val entryPosition = entryTransform.position
            repeat(8) { SyntheticHands.feedHand(entryPosition, true, true); delay(16) }
            record("default-entry-grab", GameState.planeGrabbed && GameplayManager.getCurrentPlane() === entryPlane, snapshot())
            HandState.right = null; HandState.left = null
            GameState.showHelp = true
            GameplayManager.spawnPlane(forceRespawn = true)
            val helpPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val helpPosition = checkNotNull(helpPlane.components[TransformComponent::class.java]).position
            repeat(8) { SyntheticHands.feedHand(helpPosition, true, true); delay(16) }
            record("optional-help-does-not-block-grab", GameState.showHelp && GameState.planeGrabbed &&
                GameplayManager.getCurrentPlane() === helpPlane, snapshot())
            GameState.showHelp = false
            for (right in listOf(false, true)) {
                HandState.right = null; HandState.left = null
                GameplayManager.spawnPlane(forceRespawn = true)
                val selected = checkNotNull(GameplayManager.getCurrentPlane())
                val position = checkNotNull(selected.components[TransformComponent::class.java]).position
                repeat(8) {
                    SyntheticHands.feedHand(position + Vector3(0.5f,0f,0f), false, !right, keepOther = true)
                    SyntheticHands.feedHand(position, true, right, keepOther = true)
                    delay(16)
                }
                record("both-hands-select-pinching-$right", GameState.planeGrabbed &&
                    GameState.handLabel == if (right) "右手已识别" else "左手已识别", snapshot())
            }
            HandState.right = null; HandState.left = null
            GameplayManager.spawnPlane(forceRespawn = true)
            val softPinchPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val softPinchPosition = checkNotNull(softPinchPlane.components[TransformComponent::class.java]).position
            repeat(8) { SyntheticHands.feedHand(softPinchPosition,true,true,pinchStrength=0.75f);delay(16) }
            repeat(4) { SyntheticHands.feedHand(softPinchPosition,true,true,pinchStrength=0.65f);delay(16) }
            record("soft-pinch-acquires-and-relaxed-grip-remains-held", GameState.planeGrabbed &&
                GameplayManager.getCurrentPlane() === softPinchPlane &&
                softPinchPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true,
                "0.75 acquires, 0.65 remains held; release still requires 0.4")
            SyntheticHands.feedHand(softPinchPosition,true,true)
            val capturedFrame = HandState.snapshot()
            val selectedRight = capturedFrame.right
            SyntheticHands.feedHand(softPinchPosition+Vector3(0.01f,0f,0f),true,true)
            val nextFrame = HandState.snapshot()
            record("captured-hand-frame-stays-coherent-after-publish", selectedRight != null &&
                selectedRight === capturedFrame.right && selectedRight !== nextFrame.right &&
                capturedFrame.timeNs < nextFrame.timeNs,
                "New provider frame changes its hand object; cached frame retains pose identity and its matching time")
            record("bounded-hand-diagnostic-has-positions", HandThrowSystem.diagnostics().size in 1..48 &&
                HandThrowSystem.diagnostics().any { it.handPosition != null && it.planePosition != null && it.distance != null },
                HandThrowSystem.diagnostics().last().toString())
            HandState.right = null; HandState.left = null
            GameplayManager.spawnPlane(forceRespawn = true)
            val hintPosition = checkNotNull(GameplayManager.getCurrentPlane()?.components?.get(TransformComponent::class.java)).position
            repeat(5) { SyntheticHands.feedHand(hintPosition,false,true); delay(16) }
            record("open-hand-near-plane-shows-pinch-step", !GameState.planeGrabbed &&
                GameState.status.startsWith("手已靠近"), GameState.status)
            repeat(5) { SyntheticHands.feedHand(hintPosition+Vector3(0.5f,0f,0f),false,true); delay(16) }
            record("open-hand-far-plane-shows-approach-step", !GameState.planeGrabbed &&
                GameState.status.startsWith("把手靠近"), GameState.status)
            HandState.right = null; HandState.left = null
            fun glide(type: PlaneType, hz: Int): Pair<Vector3, Vector3> {
                var velocity = Vector3(0f,1f,-4.5f)
                var position = Vector3.ZERO
                repeat(hz * 2) {
                    val previous = velocity
                    velocity = GlideMotion.velocity(previous, type, 1f, 1f / hz)
                    position += (previous + velocity) * (0.5f / hz)
                }
                return position to velocity
            }
            val classic60 = glide(PlaneType.CLASSIC,60)
            val classic90 = glide(PlaneType.CLASSIC,90)
            val glider90 = glide(PlaneType.GLIDER,90)
            record("glide-stable-at-60-and-90-hz", (classic60.first - classic90.first).length() < 0.04f,
                "60=${classic60.first} 90=${classic90.first}")
            val slow = GlideMotion.velocity(Vector3(0f,0f,-1f),PlaneType.CLASSIC,1f,1f/90f)
            val fast = GlideMotion.velocity(Vector3(0f,0f,-5f),PlaneType.CLASSIC,1f,1f/90f)
            record("low-speed-loses-lift-naturally", slow.y < -0.09f && fast.y > slow.y + 0.08f,
                "slow=$slow fast=$fast; gravity is active, lift depends on airflow")
            fun landedRange(type: PlaneType): Float {
                var velocity = Vector3(0f,1f,-4.5f)
                var position = Vector3(0f,1.5f,0f)
                repeat(720) {
                    val before = velocity
                    velocity = GlideMotion.velocity(before,type,1f,1f/90f)
                    position += (before+velocity) * (0.5f/90f)
                    if (position.y <= 0f) return -position.z
                }
                error("Aircraft did not land within the flight lifetime")
            }
            val classicRange = landedRange(PlaneType.CLASSIC)
            val gliderRange = landedRange(PlaneType.GLIDER)
            record("glider-keeps-more-height-and-ground-range", gliderRange > classicRange * 1.1f && glider90.first.y > classic90.first.y,
                "same release height/velocity, full range: classic=$classicRange glider=$gliderRange; two-second height classic=${classic90.first.y} glider=${glider90.first.y}")
            val turned = GlideMotion.orientation(Quat.identity(), Vector3(4f,-1f,0f),1f/90f)
            val directionChange = (turned.rotateVector(Vector3(0f,0f,-1f)) - Vector3(0f,0f,-1f)).length()
            record("flight-heading-eases-without-snap", directionChange in 0.01f..0.15f,
                "first-frame direction change=$directionChange")
            fun samples(speed: Float, hz: Int, noise: Boolean = false): List<ThrowMotion.Sample> =
                (0..(hz / 10).coerceAtLeast(3)).map { i ->
                    val time = i / hz.toFloat()
                    ThrowMotion.Sample(Vector3(2f + speed * time + (if (noise && i % 2 == 0) 0.001f else 0f),1f,-3f),
                        1_000_000_000L + (time * 1_000_000_000L).toLong())
                }
            val releaseSpeeds = listOf(1.5f,3f,5.5f).map {
                ThrowMotion.launchVelocity(Vector3(0f,0.2f,-it),PlaneType.CLASSIC,1f).length()
            }
            record("release-speed-proportional-without-base-thrust", releaseSpeeds[1] > releaseSpeeds[0] * 1.8f &&
                releaseSpeeds[2] > releaseSpeeds[1] * 1.7f &&
                ThrowMotion.launchVelocity(Vector3.ZERO,PlaneType.JET,1.5f).length() == 0f, releaseSpeeds)
            val direction = Vector3(2f,1f,-3f)
            val launch = ThrowMotion.launchVelocity(direction,PlaneType.GLIDER,1.3f)
            record("release-direction-and-angle-preserved", (launch / launch.length() - direction / direction.length()).length() < 0.001f,
                "hand=$direction launch=$launch")
            val noisy = ThrowMotion.estimateVelocity(samples(3f,90,true))
            record("release-velocity-regression-tolerates-small-jitter", (noisy - Vector3(3f,0f,0f)).length() < 0.1f,noisy)
            val at30 = ThrowMotion.estimateVelocity(samples(3f,30))
            val at90 = ThrowMotion.estimateVelocity(samples(3f,90))
            record("release-velocity-independent-of-tracking-cadence", (at30-at90).length() < 0.01f, "30=$at30 90=$at90")
            val lowRate = ThrowMotion.estimateVelocity(listOf(ThrowMotion.Sample(Vector3.ZERO,1_000_000_000L),
                ThrowMotion.Sample(Vector3(0f,0f,-0.15f),1_050_000_000L)))
            record("two-valid-low-rate-frames-retain-throw-velocity", (lowRate-Vector3(0f,0f,-3f)).length() < 0.001f,
                "Two frames 50 ms apart: $lowRate")
            record("insufficient-release-history-has-no-impulse", ThrowMotion.estimateVelocity(emptyList()).length() == 0f &&
                ThrowMotion.estimateVelocity(samples(3f,90).take(2)).length() == 0f, "No invented launch when tracking history is insufficient")
            fun range(speed: Float, glideBonus: Float = 1f): Float {
                var velocity = Vector3(0f,speed * 0.18f,-speed * 0.984f)
                var position = Vector3(0f,1.5f,0f)
                repeat(720) {
                    val before = velocity
                    velocity = GlideMotion.velocity(before,PlaneType.CLASSIC,glideBonus,1f/90f)
                    position += (before+velocity) * (0.5f/90f)
                    if (position.y <= 0f) return -position.z
                }
                return -position.z
            }
            val ranges = listOf(1.5f,3f,5.5f).map(::range)
            record("three-strengths-produce-distinct-natural-ranges", ranges[1] > ranges[0] * 1.8f && ranges[2] > ranges[1] * 2f,
                "Same height/angle, mathematical free flight to ground (no rendered fake room): $ranges")
            record("glide-upgrade-improves-natural-range", range(3f,1.6f) > range(3f) * 1.1f,
                "base=${range(3f)} upgrade=${range(3f,1.6f)}")
            var energyPosition = Vector3(0f,1.5f,0f)
            var energyVelocity = Vector3(0f,1f,-5f)
            val initialEnergy = 0.5f * energyVelocity.length() * energyVelocity.length() + 9.81f * energyPosition.y
            var peakEnergy = initialEnergy
            repeat(180) {
                val before = energyVelocity
                energyVelocity = GlideMotion.velocity(before,PlaneType.CLASSIC,1f,1f/90f)
                energyPosition += (before+energyVelocity) * (0.5f/90f)
                peakEnergy = maxOf(peakEnergy,0.5f*energyVelocity.length()*energyVelocity.length()+9.81f*energyPosition.y)
            }
            val finalEnergy = 0.5f*energyVelocity.length()*energyVelocity.length()+9.81f*energyPosition.y
            record("lift-does-not-create-flight-energy", peakEnergy <= initialEnergy + 0.01f && finalEnergy < initialEnergy,
                "initial=$initialEnergy peak=$peakEnergy final=$finalEnergy")
            val measuredStrengths = mutableListOf<Float>()
            for ((index,step) in listOf(0.012f,0.026f,0.05f).withIndex()) {
                GameplayManager.spawnPlane(forceRespawn = true)
                val plane = checkNotNull(GameplayManager.getCurrentPlane())
                val position = checkNotNull(plane.components[TransformComponent::class.java]).position
                repeat(8) { SyntheticHands.feedHand(position,true,true);delay(16) }
                repeat(12) { i -> SyntheticHands.feedHand(position + Vector3(0f,0.45f*(i+1)/12,0f),true,true);delay(16) }
                repeat(8) { i -> SyntheticHands.feedHand(position + Vector3(0f,0.45f+i*step,0f),true,true);delay(16) }
                SyntheticHands.feedHand(position + Vector3(0f,0.45f+8*step,0f),false,true)
                delay(25)
                measuredStrengths.add(GameState.lastLaunchSpeed)
                record("real-ecs-release-strength-$index", GameplayManager.getCurrentPlane() === plane &&
                    plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == false &&
                    GameState.lastLaunchSpeed in (step / 0.026f)..(step / 0.010f),
                    "step=$step measuredLaunch=${GameState.lastLaunchSpeed}")
                HandState.right=null;HandState.left=null
            }
            record("real-ecs-release-force-ordering", measuredStrengths[1] > measuredStrengths[0] * 1.4f &&
                measuredStrengths[2] > measuredStrengths[1] * 1.4f, measuredStrengths)
            record("first-throw-excludes-drop-and-vertical-fall", !FlightGoals.isFirstThrow(0f,0f) &&
                !FlightGoals.isFirstThrow(0.01f,3f), "A drop or vertical fall does not finish the first-throw goal")
            record("first-throw-accepts-short-natural-flight", FlightGoals.isFirstThrow(0.25f,0.4f),
                "0.25 horizontal meters with measured release speed 0.4 m/s is enough")
            GameState.challengeIndex = 0
            val goalCoins = GameState.coins
            GameState.recordFlight(0.49f,1)
            record("room-challenge-does-not-award-below-target", GameState.challengeIndex == 0 &&
                !GameState.lastChallengeCompleted && GameState.coins == goalCoins+1, GameState.challengeIndex)
            val goalBefore = GameState.coins
            GameState.recordFlight(0.5f,1)
            record("room-challenge-awards-short-first-target", GameState.challengeIndex == 1 &&
                GameState.lastChallengeCompleted && GameState.coins == goalBefore+4 &&
                GameState.challengeTarget() == 1f, "0.5 m: base 1 + challenge 3; next target 1 m")
            val repeatBefore = GameState.coins
            GameState.recordFlight(0.8f,1)
            record("room-challenge-cannot-farm-completed-target", GameState.challengeIndex == 1 &&
                !GameState.lastChallengeCompleted && GameState.coins == repeatBefore+1, GameState.challengeIndex)
            GameState.recordFlight(5f,1)
            record("room-challenge-advances-one-target-per-flight", GameState.challengeIndex == 2 &&
                GameState.challengeTarget() == 1.5f, "Long throw advances one milestone, not all milestones")
            GameState.challengeIndex = FlightGoals.count
            val completedCoins = GameState.coins
            GameState.recordFlight(5f,1)
            record("completed-room-challenges-give-no-repeat-bonus", GameState.challengeTarget() == null &&
                !GameState.lastChallengeCompleted && GameState.coins == completedCoins+6, GameState.challengeIndex)
            GameState.currentPlane = PlaneType.CLASSIC
            GameState.totalDistance = 0f
            GameState.unlockedPlanes.clear();GameState.unlockedPlanes[PlaneType.CLASSIC]=true
            record("locked-aircraft-cannot-be-selected", !GameplayManager.switchPlane(PlaneType.GLIDER) &&
                GameState.currentPlane == PlaneType.CLASSIC,"Only classic starts unlocked")
            GameState.totalDistance = 14.5f
            GameState.recordFlight(0.4f,1)
            record("aircraft-remains-locked-before-distance-milestone", !GameState.isUnlocked(PlaneType.GLIDER),GameState.totalDistance)
            GameState.recordFlight(0.2f,1)
            record("cumulative-distance-unlocks-glider-without-switching", GameState.isUnlocked(PlaneType.GLIDER) &&
                GameState.currentPlane == PlaneType.CLASSIC && GameState.lastUnlockMessage.contains("滑翔机"),GameState.totalDistance)
            GameState.recordFlight(35f,1)
            GameState.recordFlight(0.1f,1)
            record("distance-ledger-and-record-settlement", GameState.isUnlocked(PlaneType.JET) &&
                GameState.totalDistance in 50.19f..50.21f && !GameState.lastFlightWasRecord && GameState.bestDistance >= 35f,
                "total=${GameState.totalDistance} best=${GameState.bestDistance}")
            GameState.totalDistance = savedTotalDistance
            GameState.bestDistance = savedBest
            GameState.coins = savedCoins
            // All aircraft are enabled only in this synthetic harness to cover their real ECS behavior.
            PlaneType.entries.forEach { GameState.unlockedPlanes[it]=true }
            val floor = floatArrayOf(0f,0f,0f, 2f,0f,0f, 2f,0f,1f, 1f,0f,1f, 1f,0f,2f, 0f,0f,2f)
            val faces = intArrayOf(0,1,3, 1,2,3, 0,3,5, 3,4,5)
            val footprint = com.example.spatialpaperplane.manager.RoomCoverageSnapshot.create(floor, faces, Vector3.ZERO, Quat.identity())
            record("scan-footprint-keeps-concave-gap", footprint.coversBelow(Vector3(0.25f,1f,0.25f)) &&
                footprint.coversBelow(Vector3(0.25f,1f,1.75f)) && !footprint.coversBelow(Vector3(1.75f,1f,1.75f)) &&
                !footprint.coversBelow(Vector3(0.25f,-0.1f,0.25f)), "L-shaped footprint; no rendered synthetic room")
            val offset = Vector3(3f,0.5f,-2f); val rotation = Quat(Vector3.UP,0.7f)
            val transformed = com.example.spatialpaperplane.manager.RoomCoverageSnapshot.create(floor, faces, offset, rotation)
            val coveredPoint = offset + rotation.rotateVector(Vector3(0.25f,1f,0.25f))
            record("scan-snapshot-repeatable-transform", (1..1000).all { transformed.coversBelow(coveredPoint) } &&
                !transformed.coversBelow(offset + rotation.rotateVector(Vector3(1.75f,1f,1.75f))), "1000 identical queries after translation and rotation")
            record("loaded-room-id-matching", MeshScanManager.root.getChildren().all { MeshScanManager.isRoomMesh(it) },
                "${GameState.meshCount} loaded room entities")
            MeshScanManager.setPreviewVisible(false)
            record("hidden-mesh-retains-collision", MeshScanManager.root.getChildren().all {
                it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible == false &&
                    it.components[com.pico.spatial.core.ecs.CollisionComponent::class.java] != null
            }, "Only rendering is hidden; collision components remain")
            MeshScanManager.setPreviewVisible(true)
            record("mesh-preview-can-be-enabled", MeshScanManager.root.getChildren().all {
                it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible == true
            }, "Loaded real geometry is visible")
            MeshScanManager.setPreviewVisible(false)
            var frozenRoomSignature: List<String>? = null
            fun roomSignature() = MeshScanManager.root.getChildren().sortedBy { it.id }.map {
                val mesh = checkNotNull(it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.mesh)
                "${it.id}:${mesh.getPositions().contentHashCode()}:${mesh.getTriangleIndices().contentHashCode()}"
            }
            for (type in PlaneType.entries) {
                for (right in listOf(true, false)) {
                    GameplayManager.switchPlane(type)
                    delay(100)
                    val plane = GameplayManager.getCurrentPlane() ?: error("No plane")
                    val comp = plane.components[PaperPlaneComponent::class.java] ?: error("No component")
                    val tx = plane.components[TransformComponent::class.java] ?: error("No transform")
                    val grabPosition = tx.position
                    // Lift from the resting headset's desk height into clear space while holding.
                    val start = grabPosition + Vector3(0f, 0.65f, 0f)
                    val root = GameplayManager.planeRoot
                    val scene = root.scene ?: error("No scene")
                    val dirs = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f),
                        Vector3(0f,0f,-1f), Vector3(0f,-1f,0f))
                    val candidates = dirs.mapNotNull { dir ->
                        if (!(0..7).all { MeshScanManager.contains(start + dir * (it * 0.018f), root) })
                            return@mapNotNull null
                        scene.rayCast(start, dir, 8f, CollisionCastHitMode.NEAREST,
                            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root).results.firstOrNull()
                            ?.takeIf { MeshScanManager.isRoomMesh(it.entity) && it.distance > 0.45f }
                            ?.let { dir to it }
                    }
                    val target = candidates.filter { it.first.y == 0f }.minByOrNull { it.second.distance }
                        ?: candidates.minByOrNull { it.second.distance } ?: error("No real mesh within 8m")
                    record("${type.name}-$right-room-target", true, "${target.second.entity.getName()} ${target.second.distance}m")
                    repeat(8) { SyntheticHands.feedHand(grabPosition, true, right); delay(16) }
                    record("${type.name}-$right-grab", GameState.status.startsWith("已抓住"), snapshot())
                    if (frozenRoomSignature == null) frozenRoomSignature = roomSignature()
                    repeat(15) { i -> SyntheticHands.feedHand(grabPosition + Vector3(0f, 0.65f * (i + 1) / 15, 0f), true, right); delay(16) }
                    val direction = target.first
                    repeat(7) { i -> SyntheticHands.feedHand(start + direction * (i * 0.018f), true, right); delay(16) }
                    val launchPos = start + direction * 0.126f
                    val before = GameState.coins
                    repeat(3) { SyntheticHands.feedHand(launchPos, false, right); delay(16) }
                    withTimeoutOrNull(1000) {
                        while (comp.isBeingHeld && GameplayManager.getCurrentPlane() === plane) delay(10)
                    }
                    record("${type.name}-$right-release", !comp.isBeingHeld, snapshot())
                    var moved = (tx.position - launchPos).length()
                    var frames = 0
                    while (!comp.isBeingHeld && !comp.hasHitMesh && frames++ < 480) {
                        moved = maxOf(moved, (tx.position - launchPos).length())
                        delay(16)
                    }
                    moved = maxOf(moved, (tx.position - launchPos).length())
                    record("${type.name}-$right-motion", moved > 0.05f, "movement=$moved meters")
                    record("${type.name}-$right-real-mesh-hit", comp.endReason == FlightEnd.MESH_HIT &&
                        GameState.coins == before + 3 + GameState.currentDistance.toInt() +
                            (if (GameState.lastLandingHit) 8 else 0) + GameState.lastTrickBonus,
                        "${GameState.lastResult}; coins=$before->${GameState.coins}; time=${comp.flightTime}")
                    withTimeout(2000) { while (GameplayManager.getCurrentPlane() === plane) delay(20) }
                    record("${type.name}-$right-respawn", GameplayManager.getCurrentPlane() !== plane,
                        snapshot())
                    HandState.right = null; HandState.left = null
                }
            }
            record("room-geometry-stays-fixed-during-play", MeshScanManager.frozen &&
                frozenRoomSignature == roomSignature(), "Paired room geometry and poses stay fixed during play")
            // Horizontal flights exercise distance scoring, not just a vertical hit on furniture.
            for (type in PlaneType.entries) {
                GameplayManager.switchPlane(type)
                delay(100)
                val plane = GameplayManager.getCurrentPlane()!!
                val comp = plane.components[PaperPlaneComponent::class.java]!!
                val tx = plane.components[TransformComponent::class.java]!!
                val grabPosition = tx.position
                repeat(8) { SyntheticHands.feedHand(grabPosition, true, true); delay(16) }
                repeat(15) { i -> SyntheticHands.feedHand(grabPosition + Vector3(0f, 0.65f * (i + 1) / 15, 0f), true, true); delay(16) }
                val start = grabPosition + Vector3(0f, 0.65f, 0f)
                val horizontalShape = com.pico.spatial.core.ecs.resource.ShapeResource.createBox(
                    com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(type) + Vector3(0f,0.25f,0f))
                val horizontalDirection = try {
                    listOf(Vector3(0f,0f,-1f), Vector3(-1f,0f,0f), Vector3(1f,0f,0f), Vector3(0f,0f,1f))
                        .first { dir -> (0..20).all { MeshScanManager.contains(start + dir * (it * 0.02f), GameplayManager.planeRoot) } &&
                            GameplayManager.planeRoot.scene!!.convexCast(horizontalShape, start, tx.quaternion, dir, 0.4f,
                                CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot)
                                .results.isEmpty() }
                } finally { horizontalShape.close() }
                val coinsBefore = GameState.coins
                repeat(7) { i -> SyntheticHands.feedHand(start + horizontalDirection * (i * 0.018f), true, true); delay(16) }
                SyntheticHands.feedHand(start + horizontalDirection * 0.126f, false, true)
                delay(20)
                record("${type.name}-spatial-flight-audio", GameplayManager.audioIsPlaying(), snapshot())
                if (type == PlaneType.CLASSIC) {
                    val emitter = plane.components[com.pico.spatial.core.ecs.ObjectAudioComponent::class.java]
                    record("flight-emitter-attached-and-audible-gain", emitter != null && emitter.volume > 0.1f &&
                        emitter.distanceAttenuationMode == com.pico.spatial.core.ecs.audio.DistanceAttenuationMode.FIXED,
                        "Native positional emitter on moving plane; volume=${emitter?.volume}")
                }
                var frames = 0
                while (!comp.hasHitMesh && frames++ < 500) delay(16)
                record("${type.name}-horizontal-distance", GameState.currentDistance > 0.1f,
                    "distance=${GameState.currentDistance} ${GameState.lastResult}")
                record("${type.name}-stops-in-scanned-room", comp.hasHitMesh && MeshScanManager.contains(tx.position), snapshot())
                record("${type.name}-distance-coins", GameState.coins > coinsBefore, snapshot())
                withTimeout(2000) { while (GameplayManager.getCurrentPlane() === plane) delay(20) }
                HandState.right = null; HandState.left = null
            }
            // A head transform change must not move an already placed world-space plane.
            GameplayManager.spawnPlane(forceRespawn = true)
            val fixedPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val fixedTx = checkNotNull(fixedPlane.components[TransformComponent::class.java])
            val root = GameplayManager.planeRoot
            val head = checkNotNull(GameplayManager.cameraAnchor)
            val headTx = checkNotNull(head.components[TransformComponent::class.java])
            val savedHeadPosition = headTx.position
            val savedHeadRotation = headTx.quaternion
            val fixedWorldPosition = root.convertPositionTo(fixedTx.position, null)
            val forward = Vector3(0f, 0f, -1f)
            val fixedWorldForward = root.convertRotationTo(fixedTx.quaternion, null).rotateVector(forward)
            val oldHeadRelative = head.convertPositionFrom(fixedWorldPosition, null)
            try {
                headTx.position = savedHeadPosition + Vector3(0.45f, 0.1f, 0.2f)
                val translatedHeadRelative = head.convertPositionFrom(fixedWorldPosition, null)
                val rotated = Quat(Vector3.UP, 0.6f)
                headTx.quaternion = if ((rotated.rotateVector(forward) - savedHeadRotation.rotateVector(forward)).length() > 0.1f)
                    rotated else Quat(Vector3.UP, 1.2f)
                val newWorldPosition = root.convertPositionTo(fixedTx.position, null)
                val newWorldForward = root.convertRotationTo(fixedTx.quaternion, null).rotateVector(forward)
                record("head-motion-keeps-plane-in-world", (newWorldPosition - fixedWorldPosition).length() < 0.001f &&
                    (newWorldForward - fixedWorldForward).length() < 0.001f &&
                    (translatedHeadRelative - oldHeadRelative).length() > 0.4f,
                    "worldMovement=${(newWorldPosition - fixedWorldPosition).length()} worldDirectionChange=${(newWorldForward - fixedWorldForward).length()} headRelativeMovement=${(translatedHeadRelative - oldHeadRelative).length()}; synthetic head position and rotation")
            } finally { headTx.position = savedHeadPosition; headTx.quaternion = savedHeadRotation }

            // The other hand opening must not release the hand that owns the grab.
            val ownedPlane = fixedPlane
            val ownedPosition = fixedTx.position
            repeat(8) { SyntheticHands.feedHand(ownedPosition, true, true); delay(16) }
            repeat(4) {
                SyntheticHands.feedHand(ownedPosition + Vector3(0.1f, 0f, 0f), false, false, keepOther = true)
                SyntheticHands.feedHand(ownedPosition, true, true, keepOther = true)
                delay(16)
            }
            record("other-hand-cannot-release-grab", GameplayManager.getCurrentPlane() === ownedPlane &&
                ownedPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameState.status.startsWith("已抓住"), snapshot())
            GameplayManager.spawnPlane(forceRespawn = true)
            val offsetPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val offsetTx = checkNotNull(offsetPlane.components[TransformComponent::class.java])
            val originalPosition = offsetTx.position
            val grip = originalPosition + Vector3(0.06f,0f,0f)
            repeat(8) { SyntheticHands.feedHand(grip,true,true); delay(16) }
            val movedGrip = grip + Vector3(0.03f,0f,0f)
            repeat(6) {
                SyntheticHands.feedHand(movedGrip,true,true,palmRotation=Quat(Vector3(0f,0f,1f),1.2f))
                delay(16)
            }
            record("grab-keeps-offset-and-level-plane", GameplayManager.getCurrentPlane() === offsetPlane &&
                (offsetTx.position - originalPosition - Vector3(0.03f,0f,0f)).length() < 0.003f &&
                offsetTx.quaternion.rotateVector(Vector3.UP).y > 0.99f,
                "Palm roll 1.2 radians; 6 cm grasp point inside aircraft bounds retained, paper remains level")
            GameplayManager.spawnPlane(forceRespawn = true)
            val assistedPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val assistedTx = checkNotNull(assistedPlane.components[TransformComponent::class.java])
            val assistedStart = assistedTx.position
            val gripDirection = assistedTx.quaternion.rotateVector(Vector3(1f,0f,0f))
            val assistedGrip = assistedStart + gripDirection * 0.28f
            repeat(8) { SyntheticHands.feedHand(assistedGrip,true,true);delay(16) }
            val localGrip = assistedTx.quaternion.conjugate().rotateVector(assistedTx.position-assistedGrip)
            val halfSize = com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(
                checkNotNull(assistedPlane.components[PaperPlaneComponent::class.java]).planeType) * 0.5f
            record("assisted-grab-keeps-fingers-on-aircraft-bounds", GameState.planeGrabbed &&
                kotlin.math.abs(localGrip.x) <= halfSize.x + 0.003f && kotlin.math.abs(localGrip.z) <= halfSize.z + 0.003f,
                "local grasp=$localGrip half aircraft bounds=$halfSize")
            val assistedBefore = assistedTx.position
            SyntheticHands.feedHand(assistedGrip+gripDirection*0.06f,true,true)
            delay(25)
            record("fast-held-motion-follows-without-smoothing-lag", (assistedTx.position-assistedBefore-gripDirection*0.06f).length() < 0.003f,
                "movement=${assistedTx.position-assistedBefore}")
            GameplayManager.spawnPlane(forceRespawn = true)
            val recoilPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val recoilTx = checkNotNull(recoilPlane.components[TransformComponent::class.java])
            val recoilGrab = recoilTx.position
            repeat(8) { SyntheticHands.feedHand(recoilGrab,true,true); delay(16) }
            repeat(15) { i -> SyntheticHands.feedHand(recoilGrab + Vector3(0f,0.65f*(i+1)/15,0f),true,true); delay(16) }
            val raised = recoilGrab + Vector3(0f,0.65f,0f)
            repeat(7) { i -> SyntheticHands.feedHand(raised+Vector3(0f,0f,-i*0.018f),true,true);delay(16) }
            val beforeOpen = recoilTx.position
            SyntheticHands.feedHand(raised+Vector3(2f,0f,0f),true,true,pinchStrength=0.5f,
                palmLocal = raised + Vector3(0f,0f,-0.108f))
            delay(25)
            SyntheticHands.feedHand(raised+Vector3(2f,0f,0f),false,true,
                palmLocal = raised + Vector3(0f,0f,-0.108f))
            withTimeoutOrNull(1000) {
                while (recoilPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                    GameplayManager.getCurrentPlane() === recoilPlane) delay(10)
            }
            record("release-excludes-finger-opening-recoil", GameplayManager.getCurrentPlane() === recoilPlane &&
                recoilPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == false &&
                (recoilTx.position-beforeOpen).length() < 0.5f,
                "Partially open and fully open frames shift 2 meters sideways; last held pose stays in the room")
            val releaseReceipt = HandThrowSystem.releaseDiagnostics().lastOrNull()
            record("partial-opening-does-not-change-throw-direction", releaseReceipt != null &&
                kotlin.math.abs(releaseReceipt.launchVelocity.x) < 0.2f && releaseReceipt.launchVelocity.z < -0.3f,
                "launch=${releaseReceipt?.launchVelocity}")
            record("release-receipt-records-input-source-and-sample-age", releaseReceipt?.synthetic == true &&
                releaseReceipt.samples >= 2 && releaseReceipt.sampleSpanMs >= 25f && releaseReceipt.newestSampleAgeMs >= 0f,
                releaseReceipt.toString())
            GameplayManager.spawnPlane(forceRespawn = true)
            val openingPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val openingTx = checkNotNull(openingPlane.components[TransformComponent::class.java])
            val openingGrab = openingTx.position
            repeat(8) { SyntheticHands.feedHand(openingGrab, true, true); delay(16) }
            repeat(15) { i -> SyntheticHands.feedHand(openingGrab + Vector3(0f, 0.65f * (i + 1) / 15, 0f), true, true); delay(16) }
            val openingStart = openingGrab + Vector3(0f, 0.65f, 0f)
            val openingDirection = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f), Vector3(0f,0f,-1f))
                .first { direction -> (0..12).all { MeshScanManager.contains(openingStart + direction * (it * 0.02f), GameplayManager.planeRoot) } }
            repeat(7) { i -> SyntheticHands.feedHand(openingStart + openingDirection * (i * 0.018f), true, true); delay(16) }
            val openingBefore = openingTx.position
            val openingPalm = openingStart + openingDirection * 0.15f
            SyntheticHands.feedHand(openingPalm + Vector3(2f,0f,0f), true, true,
                pinchStrength = 0.5f, palmLocal = openingPalm)
            delay(25)
            record("opening-hand-motion-keeps-paper-attached", (openingTx.position - openingBefore).length() > 0.02f &&
                (openingTx.position - openingPalm).length() < 0.01f, "Palm advances while fingertips change shape by 2 meters")
            val finalPalm = openingStart + openingDirection * 0.22f
            SyntheticHands.feedHand(finalPalm + Vector3(2f,0f,0f), false, true, palmLocal = finalPalm)
            delay(30)
            val openingReceipt = HandThrowSystem.releaseDiagnostics().lastOrNull()
            record("final-opening-acceleration-contributes-to-throw", openingReceipt != null &&
                (openingReceipt.handVelocity.x * openingDirection.x + openingReceipt.handVelocity.z * openingDirection.z) > 1.4f,
                openingReceipt.toString())
            record("opening-fingertip-shape-does-not-steer-release", openingReceipt != null &&
                (openingReceipt.handVelocity - openingDirection * openingReceipt.handVelocity.length()).length() < 0.1f &&
                openingReceipt.newestSampleAgeMs == 0f, openingReceipt.toString())
            GameplayManager.spawnPlane(forceRespawn = true)
            val jumpingPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val jumpingCoins = GameState.coins
            val jumpingGrab = checkNotNull(jumpingPlane.components[TransformComponent::class.java]).position
            repeat(8) { SyntheticHands.feedHand(jumpingGrab, true, true); delay(16) }
            SyntheticHands.feedHand(jumpingGrab + Vector3(2f, 0f, 0f), true, true)
            delay(25)
            SyntheticHands.feedHand(jumpingGrab + Vector3(2f, 0f, 0f), false, true)
            delay(30)
            record("implausible-palm-jump-cancels-release", GameplayManager.getCurrentPlane() !== jumpingPlane &&
                GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true &&
                GameState.coins == jumpingCoins && GameplayManager.lastThrowRejection in
                    listOf("incoherent hand tracking", "hand outside loaded mesh coverage"),
                "A discontinuous palm frame cannot launch or award coins; rejection=${GameplayManager.lastThrowRejection}")
            GameplayManager.spawnPlane(forceRespawn = true)
            val pausedPlane = checkNotNull(GameplayManager.getCurrentPlane())
            val pausedGrab = checkNotNull(pausedPlane.components[TransformComponent::class.java]).position
            repeat(8) { SyntheticHands.feedHand(pausedGrab,true,true); delay(16) }
            repeat(12) { i -> SyntheticHands.feedHand(pausedGrab+Vector3(0f,(i+1)*0.04f,0f),true,true); delay(16) }
            val pausedPosition = pausedGrab+Vector3(0f,0.48f,0f)
            repeat(16) { SyntheticHands.feedHand(pausedPosition,true,true,pinchStrength=0.5f); delay(16) }
            SyntheticHands.feedHand(pausedPosition,false,true)
            delay(30)
            record("long-opening-pause-does-not-reuse-old-throw", GameplayManager.getCurrentPlane() === pausedPlane &&
                pausedPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == false &&
                GameState.lastLaunchSpeed == 0f, "Opening pause exceeds 150 ms; stale previous motion adds no impulse")
            HandState.publishFrame(null, null, SystemClock.elapsedRealtimeNanos())
            GameplayManager.spawnPlane(forceRespawn = true)
            LandingChallenge.nextTarget()
            val targetReady = LandingChallenge.prepare(force = true)
            val landing = LandingChallenge.target
            record("landing-target-is-measured-room-surface", targetReady && landing != null && landing.supportIds.isNotEmpty() &&
                MeshScanManager.contains(landing.position + Vector3(0f, 0.08f, 0f), GameplayManager.planeRoot), "${landing} ${LandingChallenge.searchSummary}")
            record("landing-marker-has-no-virtual-collider", LandingChallenge.root.getChildrenCount() == 1 &&
                LandingChallenge.root.getChildren().none { it.components[com.pico.spatial.core.ecs.CollisionComponent::class.java] != null },
                "The ring is visual only; all flight collisions remain real room Mesh")
            if (landing != null) {
                LandingChallenge.beginFlight()
                record("landing-rejects-missed-radius", !LandingChallenge.settle(landing.position + Vector3(landing.radius + 0.2f, 0.05f, 0f), 1f, 1f), landing.radius)
                LandingChallenge.beginFlight()
                record("landing-rejects-contact-above-surface", !LandingChallenge.settle(landing.position + Vector3(0f, 0.4f, 0f), 1f, 1f), landing.position)
                LandingChallenge.beginFlight()
                record("landing-rejects-carry-and-drop", !LandingChallenge.settle(landing.position + Vector3(0f, 0.05f, 0f), 0f, 0f), "A real flight is required, not carrying the paper into the ring")
                LandingChallenge.beginFlight()
                val firstLanding = LandingChallenge.settle(landing.position + Vector3(0f, 0.05f, 0f), 1f, 1f)
                record("measured-landing-settles-only-once", firstLanding && !LandingChallenge.settle(landing.position + Vector3(0f, 0.05f, 0f), 1f, 1f), landing.supportIds)
                for (right in listOf(false, true)) {
                    GameplayManager.spawnPlane(forceRespawn = true)
                    val landingPlane = checkNotNull(GameplayManager.getCurrentPlane())
                    val landingTx = checkNotNull(landingPlane.components[TransformComponent::class.java])
                    val landingSweep = com.pico.spatial.core.ecs.resource.ShapeResource.createBox(
                        com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(PlaneType.CLASSIC))
                    val landingDirection = try {
                        listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f), Vector3(0f,0f,-1f))
                            .first { direction ->
                                val start = landing.position - direction * 0.55f + Vector3(0f,0.8f,0f)
                                (0..40).all { MeshScanManager.contains(start + direction * (it * 0.02f), GameplayManager.planeRoot) } &&
                                    GameplayManager.planeRoot.scene!!.convexCast(landingSweep,
                                        start, landingTx.quaternion, direction, 0.8f,
                                        CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot)
                                        .results.isEmpty()
                            }
                    } finally { landingSweep.close() }
                    val landingStart = landing.position - landingDirection * 0.55f + Vector3(0f, 0.8f, 0f)
                    landingTx.position = landingStart
                    GameplayManager.refreshRoomReadiness()
                    repeat(8) { SyntheticHands.feedHand(landingStart, true, right); delay(16) }
                    val hitsBefore = GameState.landingHits
                    repeat(8) { i -> SyntheticHands.feedHand(landingStart + landingDirection * (i * 0.028f), true, right); delay(16) }
                    SyntheticHands.feedHand(landingStart + landingDirection * 0.196f, false, right)
                    val contact = withTimeoutOrNull(2000) {
                        while (landingPlane.components[PaperPlaneComponent::class.java]?.hasHitMesh != true) delay(10)
                        true
                    } == true
                    record("real-ecs-landing-target-$right", contact && GameState.lastLandingHit && GameState.landingHits == hitsBefore + 1 &&
                        landingPlane.components[PaperPlaneComponent::class.java]?.endReason == FlightEnd.MESH_HIT, snapshot())
                }
            } else {
                for (name in listOf("landing-rejects-missed-radius", "landing-rejects-contact-above-surface", "landing-rejects-carry-and-drop", "measured-landing-settles-only-once", "real-ecs-landing-target-false", "real-ecs-landing-target-true"))
                    record(name, false, "Current room did not supply a real flat target")
            }
            HandState.right = null; HandState.left = null
            GameState.coins = 200
            for (upgrade in Upgrade.entries) {
                val old = GameState.levelOf(upgrade); val price = GameState.costAtLevel(upgrade)
                val before = GameState.coins
                val bought = GameState.tryUpgrade(upgrade)
                record("upgrade-${upgrade.name}", bought && GameState.levelOf(upgrade) == old + 1 &&
                    GameState.coins == before - price, "level=${GameState.levelOf(upgrade)} coins=${GameState.coins}")
            }
            GameState.coins = 0
            record("cannot-buy-without-coins", !GameState.tryUpgrade(Upgrade.THROW_FORCE), GameState.coins)
            GameplayManager.spawnPlane(forceRespawn = true)
            val plane = GameplayManager.getCurrentPlane()!!
            val start = plane.components[TransformComponent::class.java]!!.position
            repeat(8) { SyntheticHands.feedHand(start, true, true); delay(16) }
            HandState.right = null; HandState.left = null
            delay(750)
            record("lost-hand-cancels-without-launch", GameplayManager.getCurrentPlane() !== plane &&
                GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true, snapshot())
            val outsidePlane = checkNotNull(GameplayManager.getCurrentPlane())
            val inside = checkNotNull(outsidePlane.components[TransformComponent::class.java]).position
            val coinsBeforeOutside = GameState.coins
            repeat(8) { SyntheticHands.feedHand(inside, true, true); delay(16) }
            repeat(3) { SyntheticHands.feedHand(Vector3(100f, 100f, 100f), true, true); delay(16) }
            SyntheticHands.feedHand(Vector3(100f, 100f, 100f), false, true)
            delay(50)
            record("outside-scan-release-is-cancelled", GameplayManager.getCurrentPlane() !== outsidePlane &&
                GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true &&
                GameState.coins == coinsBeforeOutside, snapshot())

            GameplayManager.switchPlane(PlaneType.CLASSIC)
            delay(100)
            BounceSelfChecks.run(::record)
            GameplayManager.spawnPlane(forceRespawn = true)
            val touching = checkNotNull(GameplayManager.getCurrentPlane())
            val touchingTx = checkNotNull(touching.components[TransformComponent::class.java])
            val touchingComp = checkNotNull(touching.components[PaperPlaneComponent::class.java])
            val touchingStart = touchingTx.position
            repeat(8) { SyntheticHands.feedHand(touchingStart, true, true); delay(16) }
            val contact = GameplayManager.planeRoot.scene!!.rayCast(touchingStart + Vector3(0f,0.65f,0f),
                Vector3(0f,-1f,0f), 4f, CollisionCastHitMode.NEAREST,
                CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot).results.first()
            check(MeshScanManager.isRoomMesh(contact.entity))
            val contactGrip = contact.position + Vector3(0f,
                com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(PlaneType.CLASSIC).y * 0.5f - 0.005f, 0f)
            // Carry the hand continuously; teleporting to the surface correctly triggers
            // the discontinuous-tracking guard rather than a physical contact release.
            repeat(20) { i ->
                SyntheticHands.feedHand(touchingStart + (contactGrip - touchingStart) * ((i + 1) / 20f), true, true)
                delay(16)
            }
            repeat(4) { SyntheticHands.feedHand(contactGrip, true, true); delay(16) }
            SyntheticHands.feedHand(contactGrip, false, true)
            val contactSettled = withTimeoutOrNull(1000) { while (!touchingComp.hasHitMesh) delay(10); true } == true
            record("held-contact-release-stops-at-mesh", contactSettled && touchingComp.endReason == FlightEnd.MESH_HIT,
                "${contact.entity.getName()} ${GameState.lastResult}; rejection=${GameplayManager.lastThrowRejection}; " +
                    "samePlane=${GameplayManager.getCurrentPlane() === touching}; held=${touchingComp.isBeingHeld}")
            record("hit-audio-emits-at-real-contact", GameplayManager.lastHitAudioValid &&
                GameplayManager.lastHitAudioPosition?.let { (it - contact.position).length() < 0.15f } == true,
                "native hit emitter=${GameplayManager.lastHitAudioPosition} contact=${contact.position}")
            val effectsBeforePause = GameplayManager.activeEffectCount()
            GameplayManager.resetForPause()
            record("pause-cleans-active-fx", effectsBeforePause > 0 && GameplayManager.activeEffectCount() == 0 &&
                !GameplayManager.audioIsPlaying() && GameplayManager.getCurrentPlane() == null, "effects=$effectsBeforePause->0")
            GameplayManager.resume(); GameplayManager.loadSounds(); GameplayManager.spawnPlane(forceRespawn = true)
            val resumed = checkNotNull(GameplayManager.getCurrentPlane())
            SyntheticHands.throwUpFromCurrentPlane()
            record("pause-resume-audio-reloads", GameplayManager.audioIsPlaying(), snapshot())
            val resumedComp = checkNotNull(resumed.components[PaperPlaneComponent::class.java])
            check(!resumedComp.isBeingHeld && !resumedComp.hasHitMesh) { "No active flight to verify room restart" }
            val oldRevision = MeshScanManager.coverageRevision
            MeshScanManager.start(GameplayManager::onScanCoverageChanged)
            withTimeout(5000) { while (GameState.meshCount == 0) delay(20) }
            record("scan-restart-stops-stale-flight", resumedComp.endReason == FlightEnd.SCAN_CHANGED &&
                resumedComp.velocity.length() == 0f && MeshScanManager.coverageRevision > oldRevision,
                "revision=$oldRevision->${MeshScanManager.coverageRevision} reason=${resumedComp.endReason}")
            delay(1200)
        } catch (e: Exception) {
            error = e.stackTraceToString()
            record("execution-error", false, error)
        } finally {
            HandState.testInput = false
            HandState.right = null; HandState.left = null
            HandState.hasRight = false; HandState.hasLeft = false; HandState.lastFrameNs = 0L
            GameState.handLabel = "未检测到手"; GameState.pinching = false
            GameState.coins = savedCoins; GameState.bestDistance = savedBest
            GameState.upgrades.clear(); GameState.upgrades.putAll(savedUpgrades)
            GameState.totalDistance = savedTotalDistance
            GameState.unlockedPlanes.clear(); GameState.unlockedPlanes.putAll(savedUnlocked)
            GameState.lastFlightWasRecord = savedRecord; GameState.lastUnlockMessage = savedUnlockMessage
            GameState.challengeIndex = savedChallenge
            GameState.lastChallengeCompleted = savedChallengeCompleted
            GameState.lastChallengeTarget = savedChallengeTarget
            GameState.landingHits = savedLandingHits
            GameState.lastLandingHit = savedLandingHit
            GameState.lastBounceCount = savedBounceCount
            GameState.lastTrickBonus = savedTrickBonus
            GameState.showHelp = false
            GameState.currentPlane = savedType
            GameState.lastResult = savedResult
            GameState.lastFlightDistance = savedLastDistance
            GameState.saveProgress()
            GameplayManager.spawnPlane(forceRespawn = true)
            GameState.showHelp = savedHelp
            val output = JSONObject().put("runId", runId).put("pid", android.os.Process.myPid())
                .put("complete", error == null && results.length() == EXPECTED_CHECKS)
                .put("error", error ?: JSONObject.NULL)
                .put("input", "synthetic hand joint poses; real SDK ECS and real scanned room")
                .put("results", results).put("restoredProgress", true)
                .put("restoredPlaneType", GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.planeType?.name)
            context.filesDir.resolve("selftest.json").writeText(output.toString(2))
            Log.i(TAG, "SELFTEST COMPLETE results=${results.length()}")
        }
    }


    companion object { private const val TAG = "PaperPlaneSelfTest"; private const val EXPECTED_CHECKS = 144 }
}

internal object SyntheticHands {
    suspend fun throwUpFromCurrentPlane() {
        val plane = checkNotNull(GameplayManager.getCurrentPlane())
        val start = checkNotNull(plane.components[TransformComponent::class.java]).position
        repeat(8) { feedHand(start, true, true); delay(16) }
        repeat(15) { i -> feedHand(start + Vector3(0f,0.65f * (i + 1) / 15,0f), true, true); delay(16) }
        val raised = start + Vector3(0f,0.65f,0f)
        repeat(7) { i -> feedHand(raised + Vector3(0f,i * 0.018f,0f), true, true); delay(16) }
        feedHand(raised + Vector3(0f,0.126f,0f), false, true)
        withTimeout(1000) {
            while (plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameplayManager.getCurrentPlane() === plane) delay(10)
        }
    }

    fun feedHand(local: Vector3, closed: Boolean, right: Boolean, keepOther: Boolean = false,
        palmRotation: Quat = Quat.identity(), pinchStrength: Float? = null, palmLocal: Vector3? = null) {
        val root = GameplayManager.planeRoot
        val gap = pinchStrength?.let { 0.012f + (1f-it) * 0.036f } ?: if (closed) 0.006f else 0.055f
        val rotation = root.convertRotationTo(palmRotation, null)
        val joints = HandJoint.Index.entries.map { index ->
            val offset = when (index) {
                HandJoint.Index.THUMB_TIP -> Vector3(-gap / 2, 0f, 0f)
                HandJoint.Index.INDEX_TIP -> Vector3(gap / 2, 0f, 0f)
                else -> Vector3.ZERO
            }
            HandJoint(root.convertPositionTo(if (index == HandJoint.Index.PALM) palmLocal ?: local else local + offset, null), rotation, index)
        }
        val hand = HandPose(joints)
        val previous = HandState.snapshot()
        HandState.publishFrame(if (right) hand else if (keepOther) previous.right else null,
            if (!right) hand else if (keepOther) previous.left else null,SystemClock.elapsedRealtimeNanos())
    }

}
