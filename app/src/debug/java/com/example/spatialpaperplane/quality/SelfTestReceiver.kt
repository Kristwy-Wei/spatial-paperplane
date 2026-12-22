package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.ecs.systems.UnlockShowcaseFx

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
import com.example.spatialpaperplane.ecs.systems.BalloonChallenge
import com.example.spatialpaperplane.ecs.systems.BankShotChallenge
import com.example.spatialpaperplane.ecs.systems.CatchCueFx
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
                if (command == "restore-progress") {
                    withTimeout(10_000) { while (GameplayManager.cameraAnchor == null) delay(50) }
                    PlayerProgressGuard.recover(context, intent.getStringExtra("progress"))
                    context.filesDir.resolve("selftest-snapshot.json").writeText(snapshot().toString(2))
                    return@launch
                }
                if (command == "landing-probe") {
                    withTimeout(10_000) { while (!GameState.roomReady) delay(50) }
                    LandingChallenge.nextTarget()
                    val ready = LandingChallenge.prepare(force = true)
                    context.filesDir.resolve("landing-probe.json").writeText(JSONObject()
                        .put("pid", android.os.Process.myPid()).put("ready", ready)
                        .put("summary", LandingChallenge.searchSummary).put("target", "${LandingChallenge.target}")
                        .put("snapshot", snapshot()).toString(2))
                    return@launch
                }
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
                if (command in listOf("run", "balloon-run", "feedback-run", "moving-grip-run", "glide-pop-run"))
                    runTests(context, command in listOf("balloon-run", "glide-pop-run"), command in listOf("feedback-run","moving-grip-run"),
                        command == "moving-grip-run", command == "glide-pop-run") else {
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
                if (intent.getStringExtra("command") in listOf("run", "balloon-run", "feedback-run", "moving-grip-run", "glide-pop-run")) {
                    val file = context.filesDir.resolve("selftest.json")
                    val previous = if (file.exists()) JSONObject(file.readText()) else JSONObject()
                    previous.put("complete", false).put("error", e.stackTraceToString())
                    file.writeText(previous.toString(2))
                    PlayerProgressGuard.recover(context)
                    HandState.testInput = false
                    Log.i(TAG, "SELFTEST ABORTED")
                }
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
            .put("balloons", BalloonChallenge.count()).put("balloonPlacement", BalloonChallenge.searchSummary)
            .put("balloonScore", GameState.currentBalloonScore).put("balloonsPopped", GameState.currentBalloonsPopped)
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

    private suspend fun runTests(context: Context, balloonsOnly: Boolean = false, feedbackOnly: Boolean = false,
        movingGripOnly: Boolean = false, glidePopOnly: Boolean = false) {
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
        if (PlayerProgressGuard.recover(context)) {
            withTimeout(10_000) { while (!GameState.roomReady) delay(50) }
        }
        PlayerProgressGuard.backup(context)
        val savedPreferences = context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE).all.toMap()
        val results = JSONArray()
        var error: String? = null
        val savedCoins = GameState.coins; val savedBest = GameState.bestDistance
        val savedLifetimeCoins = GameState.lifetimeCoins
        val savedType = GameState.currentPlane; val savedHelp = GameState.showHelp
        val savedResult = GameState.lastResult
        val savedLastDistance = GameState.lastFlightDistance
        val savedUpgrades = GameState.upgrades.toMap()
        val savedTotalDistance = GameState.totalDistance
        val savedUnlocked = GameState.unlockedPlanes.toMap()
        val savedRecord = GameState.lastFlightWasRecord
        val savedUnlockMessage = GameState.lastUnlockMessage
        val savedUnlockRevision = GameState.unlockRevision
        val savedUnlockedPlane = GameState.lastUnlockedPlane
        val savedGrowthMessage = GameState.lastGrowthMessage
        val savedChallenge = GameState.challengeIndex
        val savedChallengeCompleted = GameState.lastChallengeCompleted
        val savedChallengeTarget = GameState.lastChallengeTarget
        val savedLandingHits = GameState.landingHits
        val savedLandingHit = GameState.lastLandingHit
        val savedBounceCount = GameState.lastBounceCount
        val savedTrickBonus = GameState.lastTrickBonus
        val savedBounceBonus = GameState.lastBounceBonus
        val savedBounceRevision = GameState.bounceRevision
        val savedBalloonState = listOf(GameState.currentBalloonsPopped, GameState.currentBalloonScore,
            GameState.lastBalloonsPopped, GameState.lastBalloonScore, GameState.bestBalloonScore,
            GameState.balloonRevision, GameState.lastBalloonPoints)
        val savedAirRing = GameState.airRingCleared
        val savedRingDirection = GameState.ringDirection
        val savedInteraction=listOf(GameState.currentRoutePops,GameState.routeTargetCount,GameState.bankShotBonus,GameState.bankShotRevision)
        val savedCatchCue=GameState.catchCueActive
        HandState.testInput = true
        GameState.upgrades.clear()
        fun record(name: String, passed: Boolean, evidence: Any) {
            results.put(JSONObject().put("name", name).put("passed", passed).put("evidence", evidence))
            Log.i(TAG, "$name ${if (passed) "PASS" else "FAIL"}: $evidence")
            val checkpoint = JSONObject().put("runId",runId).put("pid",android.os.Process.myPid())
                .put("complete",false).put("error",JSONObject.NULL).put("checkCount",results.length()).put("latestCheck",name)
            val temp = context.filesDir.resolve("selftest-checkpoint.tmp")
            temp.writeText(checkpoint.toString())
            check(temp.renameTo(context.filesDir.resolve("selftest.json"))) { "Cannot checkpoint selftest" }
        }
        try {
            if (glidePopOnly) GlideMathSelfChecks.run(::record)
            if (!balloonsOnly && !feedbackOnly) {
            InitialHandSelfChecks.run(::record, savedHelp, { snapshot() })
            GlideMathSelfChecks.run(::record)
            val measuredStrengths = mutableListOf<Float>()
            for ((index,step) in listOf(0.012f,0.026f,0.05f).withIndex()) {
                GameplayManager.spawnPlane(forceRespawn = true)
                val plane = checkNotNull(GameplayManager.getCurrentPlane())
                val position = checkNotNull(plane.components[TransformComponent::class.java]).position
                repeat(8) { SyntheticHands.feedHand(position,true,true);delay(16) }
                repeat(12) { i -> SyntheticHands.feedHand(position + Vector3(0f,0.45f*(i+1)/12,0f),true,true);delay(16) }
                repeat(8) { i -> SyntheticHands.feedHand(position + Vector3(0f,0.45f+i*step,0f),true,true);delay(16) }
                SyntheticHands.feedHand(position + Vector3(0f,0.45f+8*step,0f),false,true)
                withTimeoutOrNull(1000) {
                    while (plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                        GameplayManager.getCurrentPlane() === plane) delay(5)
                }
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
            ScoreCoverageSelfChecks.run(::record, savedTotalDistance, savedBest, savedCoins, savedLifetimeCoins)
            RoomContactsSelfChecks.run(::record, { snapshot() })
            HorizontalFlightSelfChecks.run(::record, { snapshot() })
            HeldInputSelfChecks.run(::record, { snapshot() })
            LandingSelfChecks.run(::record) { snapshot() }
            HandState.right = null; HandState.left = null
            CoinGrowthSelfChecks.run(::record)
            PlaneVisualSelfChecks.run(context, ::record)
            CleanupFlightSelfChecks.run(::record, { snapshot() })
            ComboSelfChecks.run(context, ::record)
            NoseSelfChecks.run(context, ::record)
            InputIntentSelfChecks.run(::record)
            CatchSelfChecks.run(::record)
            VisibilitySelfChecks.run(::record)
            }
            runRoomInteractionChecks(context, balloonsOnly, feedbackOnly, movingGripOnly, ::record)
        } catch (e: Exception) {
            error = e.stackTraceToString()
            record("execution-error", false, error)
        } finally {
            HandState.right = null; HandState.left = null
            HandState.hasRight = false; HandState.hasLeft = false; HandState.lastFrameNs = 0L
            GameState.handLabel = "未检测到手"; GameState.pinching = false
            UnlockShowcaseFx.clear()
            GameState.unlockRevision = savedUnlockRevision; GameState.lastUnlockedPlane = savedUnlockedPlane
            GameState.coins = savedCoins; GameState.bestDistance = savedBest
            GameState.lifetimeCoins = savedLifetimeCoins
            GameState.upgrades.clear(); GameState.upgrades.putAll(savedUpgrades)
            GameState.totalDistance = savedTotalDistance
            GameState.unlockedPlanes.clear(); GameState.unlockedPlanes.putAll(savedUnlocked)
            GameState.lastFlightWasRecord = savedRecord; GameState.lastUnlockMessage = savedUnlockMessage
            GameState.lastGrowthMessage = savedGrowthMessage
            GameState.challengeIndex = savedChallenge
            GameState.lastChallengeCompleted = savedChallengeCompleted
            GameState.lastChallengeTarget = savedChallengeTarget
            GameState.landingHits = savedLandingHits
            GameState.lastLandingHit = savedLandingHit
            GameState.lastBounceCount = savedBounceCount
            GameState.lastTrickBonus = savedTrickBonus
            GameState.lastBounceBonus = savedBounceBonus
            GameState.bounceRevision = savedBounceRevision
            GameState.showHelp = false
            GameState.currentPlane = savedType
            GameState.lastResult = savedResult
            GameState.lastFlightDistance = savedLastDistance
            GameState.saveProgress()
            GameplayManager.spawnPlane(forceRespawn = true)
            GameState.currentBalloonsPopped = savedBalloonState[0]; GameState.currentBalloonScore = savedBalloonState[1]
            GameState.lastBalloonsPopped = savedBalloonState[2]; GameState.lastBalloonScore = savedBalloonState[3]
            GameState.bestBalloonScore = savedBalloonState[4]; GameState.balloonRevision = savedBalloonState[5]
            GameState.lastBalloonPoints = savedBalloonState[6]
            GameState.airRingCleared = savedAirRing; GameState.ringDirection = savedRingDirection
            BalloonChallenge.enabledInSelfTest = false
            LandingChallenge.enabledInSelfTest = false
            BankShotChallenge.enabledInSelfTest=false;CatchCueFx.enabledInSelfTest=false
            GameState.currentRoutePops=savedInteraction[0];GameState.routeTargetCount=savedInteraction[1]
            GameState.bankShotBonus=savedInteraction[2];GameState.bankShotRevision=savedInteraction[3]
            GameState.catchCueActive=savedCatchCue
            val durableProgressEqualAtCompletion = savedPreferences ==
                context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE).all
            HandState.testInput = false
            GameState.showHelp = savedHelp
            PlayerProgressGuard.complete(context)
            val output = JSONObject().put("runId", runId).put("pid", android.os.Process.myPid())
                .put("complete", error == null && results.length() == if(glidePopOnly)49 else if(movingGripOnly)35 else if (balloonsOnly) 33 else if(feedbackOnly)108 else EXPECTED_CHECKS)
                .put("scope", if(glidePopOnly)"glide-and-balloon-feedback" else if(movingGripOnly)"moving-grip-and-ring" else if (balloonsOnly) "balloons-only" else if(feedbackOnly)"feedback-and-aim" else "full-regression")
                .put("error", error ?: JSONObject.NULL)
                .put("input", "synthetic hand joint poses; real SDK ECS and real scanned room")
                .put("results", results).put("restoredProgress", true)
                .put("durableProgressEqualAtCompletion", durableProgressEqualAtCompletion)
                .put("restoredPlaneType", GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.planeType?.name)
            context.filesDir.resolve("selftest.json").writeText(output.toString(2))
            Log.i(TAG, "SELFTEST COMPLETE results=${results.length()}")
        }
    }


    // Keep the late interaction suspend points out of the large save/restore
    // continuation; ART on the target device can abort while resuming that frame.
    private suspend fun runRoomInteractionChecks(context: Context, balloonsOnly: Boolean, feedbackOnly: Boolean,
        movingGripOnly: Boolean, record: (String, Boolean, Any) -> Unit) {
        if (movingGripOnly) {
            AirRingSelfChecks.run(record)
            GripSelfChecks.run(record)
            GripContactSelfChecks.run(record)
            return
        }
        if (feedbackOnly) CoinGrowthSelfChecks.run(record)
        BalloonSelfChecks.run(record)
        if (!balloonsOnly) {
            AircraftCatalogSelfChecks.run(context,record)
            AirRingSelfChecks.run(record)
            if(!feedbackOnly)RouteSelfChecks.run(record)
            BankShotSelfChecks.run(record)
            if(!feedbackOnly)CatchCueSelfChecks.run(record)
            AimSelfChecks.run(record)
            GripSelfChecks.run(record)
            GripContactSelfChecks.run(record)
            UnlockShowcaseSelfChecks.run(record)
        }
    }

    companion object { private const val TAG = "PaperPlaneSelfTest"; private const val EXPECTED_CHECKS = 373 }
}

internal object SyntheticHands {
    private var repeatedOpen: Job? = null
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
        palmRotation: Quat = Quat.identity(), pinchStrength: Float? = null, palmLocal: Vector3? = null,
        frameTimeNs: Long = SystemClock.elapsedRealtimeNanos(), repeatOpen: Boolean = true) {
        repeatedOpen?.cancel()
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
            if (!right) hand else if (keepOther) previous.left else null,frameTimeNs)
        if (!closed && repeatOpen) {
            val frame = HandState.snapshot()
            repeatedOpen = CoroutineScope(Dispatchers.Main).launch {
                var published = frame
                repeat(4) {
                    delay(20)
                    if (!HandState.testInput || HandState.snapshot() !== published) return@launch
                    HandState.publishFrame(frame.right,frame.left,SystemClock.elapsedRealtimeNanos())
                    published = HandState.snapshot()
                }
            }
        }
    }

}
