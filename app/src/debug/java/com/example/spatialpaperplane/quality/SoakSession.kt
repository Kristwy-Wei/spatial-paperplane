package com.example.spatialpaperplane.quality

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.data.Upgrade
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.example.spatialpaperplane.data.GameConfig
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** One long-lived debug job; starting it never holds a BroadcastReceiver pending result. */
internal object SoakSession {
    private var job: Job? = null
    private var report = JSONObject()

    fun status(): JSONObject = JSONObject(report.toString())
        .put("jobActive", job?.isActive == true)
        .put("queryTimeMs", SystemClock.elapsedRealtime())
        .put("pid", android.os.Process.myPid())

    fun stop() { job?.cancel() }

    fun start(context: Context, seconds: Int, profile: String = "mixed") {
        check(job?.isActive != true && !HandState.testInput) { "A test already owns hand input" }
        check(GameState.meshCount > 0) { "No scanned room" }
        check(GameState.roomCalibrationConfirmed) { "System room calibration has not been confirmed" }
        check(GameState.roomReady) { "Forward room coverage is not ready" }
        require(seconds in 30..1800)
        require(profile in listOf("boundary", "mesh", "mixed"))
        val app = context.applicationContext
        val started = SystemClock.elapsedRealtime()
        val samples = ArrayDeque<JSONObject>()
        var iterations = 0
        var peakPss = 0
        var baselinePss = 0
        var peakEffects = 0
        var totalDistance = 0f
        var totalCoins = 0
        val endCounts = mutableMapOf<String, Int>()
        val planeHandCounts = mutableMapOf<String, Int>()
        var error: String? = null
        val savedCoins = GameState.coins; val savedBest = GameState.bestDistance
        val savedType = GameState.currentPlane; val savedHelp = GameState.showHelp
        val savedResult = GameState.lastResult; val savedUpgrades = GameState.upgrades.toMap()
        val savedLastDistance = GameState.lastFlightDistance
        val savedTotalDistance = GameState.totalDistance
        val savedUnlocked = GameState.unlockedPlanes.toMap()
        val savedChallenge = GameState.challengeIndex
        val savedChallengeCompleted = GameState.lastChallengeCompleted
        val savedChallengeTarget = GameState.lastChallengeTarget
        val savedLandingHits = GameState.landingHits
        val savedLandingHit = GameState.lastLandingHit
        val savedRecord = GameState.lastFlightWasRecord
        val savedUnlockMessage = GameState.lastUnlockMessage
        val runId = System.currentTimeMillis()
        report = JSONObject().put("runId", runId).put("durationSeconds", seconds)
            .put("complete", false).put("iterations", 0).put("profile", profile)
            .put("input", "synthetic joints; real room/SDK/render/audio")
            .put("meshTargetStrategy", "Prefer a real scanned surface below the plane; horizontal mesh cases remain in short regression")
        HandState.testInput = true
        GameState.showHelp = false
        PlaneType.entries.forEach { GameState.unlockedPlanes[it] = true }
        job = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            fun checkpoint() {
                report.put("elapsedSeconds", (SystemClock.elapsedRealtime() - started) / 1000)
                    .put("iterations", iterations).put("samples", JSONArray(samples.toList()))
                    .put("baselinePssKb", baselinePss).put("peakPssKb", peakPss)
                    .put("peakEffectCount", peakEffects).put("totalFlightDistance", totalDistance)
                    .put("totalEarnedCoins", totalCoins).put("endCounts", JSONObject(endCounts.toMap()))
                    .put("planeHandCounts", JSONObject(planeHandCounts.toMap()))
                    .put("lastHeartbeatMs", SystemClock.elapsedRealtime())
                app.filesDir.resolve("soak.json").writeText(status().toString(2))
            }
            try {
                checkpoint()
                while (SystemClock.elapsedRealtime() - started < seconds * 1000L) {
                    val type = PlaneType.entries[iterations % PlaneType.entries.size]
                    val right = iterations % 2 == 0
                    val forceLevel = (iterations / 3) % (Upgrade.THROW_FORCE.maxLevel + 1)
                    val glideLevel = (iterations / 6) % (Upgrade.GLIDE_DISTANCE.maxLevel + 1)
                    GameState.upgrades[Upgrade.THROW_FORCE] = forceLevel
                    GameState.upgrades[Upgrade.GLIDE_DISTANCE] = glideLevel
                    GameplayManager.switchPlane(type)
                    delay(100)
                    val plane = checkNotNull(GameplayManager.getCurrentPlane())
                    val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
                    val tx = checkNotNull(plane.components[TransformComponent::class.java])
                    val grab = tx.position
                    repeat(8) { SyntheticHands.feedHand(grab, true, right); delay(16) }
                    check(GameState.status.startsWith("已抓住")) { "Failed to grab at iteration $iterations" }
                    repeat(15) { i ->
                        SyntheticHands.feedHand(grab + Vector3(0f, 0.65f * (i + 1) / 15, 0f), true, right)
                        delay(16)
                    }
                    val start = grab + Vector3(0f, 0.65f, 0f)
                    val meshTarget = profile == "mesh" || (profile == "mixed" && iterations % 2 == 1)
                    val root = GameplayManager.planeRoot
                    val direction = if (meshTarget) {
                        val candidates = listOf(Vector3(1f, 0f, 0f), Vector3(-1f, 0f, 0f),
                            Vector3(0f, 0f, 1f), Vector3(0f, 0f, -1f), Vector3(0f, -1f, 0f)).mapNotNull { dir ->
                            if (!(0..7).all { MeshScanManager.contains(start + dir * (it * 0.018f), root) })
                                return@mapNotNull null
                            root.scene?.rayCast(start, dir, 8f, CollisionCastHitMode.NEAREST,
                                CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root)?.results?.firstOrNull()
                                ?.takeIf { MeshScanManager.isRoomMesh(it.entity) && it.distance > 0.45f }
                                ?.let { dir to it.distance }
                        }
                        // A horizontal ray alone does not prove the gravity-driven swept flight can reach it.
                        // Use the scanned surface below as the stable long-run collision fixture.
                        checkNotNull(candidates.firstOrNull { it.first.y < 0f }
                            ?: candidates.filter { it.first.y == 0f }.minByOrNull { it.second }) { "No real Mesh target" }.first
                    } else {
                        // A fixed forward launch can cross a real concave scan gap before release.
                        // Plan only a valid starting corridor; gameplay still decides collision/boundary.
                        val directions = listOf(Vector3(0f,0f,-1f),Vector3(1f,0f,0f),
                            Vector3(-1f,0f,0f),Vector3(0f,0f,1f))
                        checkNotNull(directions.filter { dir ->
                            (0..7).all { MeshScanManager.contains(start+dir*(it*0.018f),root) }
                        }.maxByOrNull { dir ->
                            (1..20).takeWhile { MeshScanManager.contains(start+dir*(it*0.1f),root) }.size
                        }) { "No covered free-flight release corridor" }
                    }
                    repeat(7) { i ->
                        SyntheticHands.feedHand(start + direction * (i * 0.018f), true, right)
                        delay(16)
                    }
                    val coinsBefore = GameState.coins
                    val launchPosition = start + direction * 0.126f
                    SyntheticHands.feedHand(launchPosition, false, right)
                    withTimeout(1000) {
                        while (comp.isBeingHeld && GameplayManager.getCurrentPlane() === plane) delay(10)
                    }
                    check(GameplayManager.getCurrentPlane() === plane) {
                        "Release rejected: ${GameplayManager.lastThrowRejection} at ${GameplayManager.lastThrowRejectedPosition}"
                    }
                    check(!comp.isBeingHeld) { "Failed to release" }
                    check(GameplayManager.audioIsPlaying() || comp.hasHitMesh) { "Flight audio missing" }
                    val flightDeadline = SystemClock.elapsedRealtime() + 10_000
                    while (!comp.hasHitMesh && SystemClock.elapsedRealtime() < flightDeadline) {
                        val position = tx.position
                        if (!MeshScanManager.contains(position)) {
                            val probes = (1..5).map {
                                val hits = root.scene?.rayCast(position, Vector3(0f, -1f, 0f), 20f,
                                    CollisionCastHitMode.ALL, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root)
                                    ?.results.orEmpty()
                                JSONObject().put("contains", MeshScanManager.contains(position))
                                    .put("hits", JSONArray(hits.map { hit ->
                                        JSONObject().put("name", hit.entity.getName()).put("distance", hit.distance)
                                            .put("isRoomMesh", MeshScanManager.isRoomMesh(hit.entity))
                                    }))
                            }
                            report.put("failureSnapshot", JSONObject().put("type", type.name)
                                .put("position", "$position").put("launchPosition", "$launchPosition")
                                .put("velocity", "${comp.velocity}").put("flightTime", comp.flightTime)
                                .put("distance", GameState.currentDistance).put("ended", comp.hasHitMesh)
                                .put("bounds", MeshScanManager.boundsSummary()).put("probes", JSONArray(probes)))
                            error("Plane left scanned coverage")
                        }
                        delay(16)
                    }
                    check(comp.hasHitMesh && comp.endReason != null) { "Flight did not terminate" }
                    if (comp.endReason != com.example.spatialpaperplane.ecs.components.FlightEnd.SCAN_CHANGED) {
                        check(MeshScanManager.contains(tx.position)) { "Flight ended outside scanned coverage: ${comp.endReason} at ${tx.position}" }
                    }
                    if (meshTarget) check(comp.endReason == com.example.spatialpaperplane.ecs.components.FlightEnd.MESH_HIT) {
                        "Expected real Mesh collision, got ${comp.endReason}"
                    }
                    check(GameState.coins > coinsBefore) { "Flight did not settle" }
                    val flightDistance = GameState.currentDistance
                    val earnedCoins = GameState.coins - coinsBefore
                    peakEffects = maxOf(peakEffects, GameplayManager.activeEffectCount())
                    delay(1400)
                    check(GameplayManager.getCurrentPlane() !== plane) { "Respawn did not finish" }
                    check(GameplayManager.planeRoot.getChildrenCount() == 1) { "Plane instances leaked" }
                    check(GameplayManager.activeEffectCount() == 0) { "Effects did not clean up" }
                    totalDistance += flightDistance
                    totalCoins += earnedCoins
                    val ending = checkNotNull(comp.endReason).name
                    endCounts[ending] = (endCounts[ending] ?: 0) + 1
                    val planeHand = "${type.name}-${if (right) "right" else "left"}"
                    planeHandCounts[planeHand] = (planeHandCounts[planeHand] ?: 0) + 1
                    val memory = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
                    peakPss = maxOf(peakPss, memory.totalPss)
                    if (iterations == 9) baselinePss = memory.totalPss
                    samples.addLast(JSONObject().put("iteration", iterations + 1)
                        .put("elapsedSeconds", (SystemClock.elapsedRealtime() - started) / 1000)
                        .put("pssKb", memory.totalPss).put("fdCount", java.io.File("/proc/self/fd").list()?.size)
                        .put("meshCount", GameState.meshCount).put("planeCount", 1).put("effectCount", 0)
                        .put("type", type.name).put("right", right).put("meshTarget", meshTarget)
                        .put("forceLevel", forceLevel).put("glideLevel", glideLevel)
                        .put("coverageRevision", MeshScanManager.coverageRevision)
                        .put("flightDistance", flightDistance).put("earnedCoins", earnedCoins)
                        .put("endReason", comp.endReason?.name))
                    while (samples.size > 60) samples.removeFirst()
                    iterations++
                    HandState.right = null; HandState.left = null
                    checkpoint()
                }
            } catch (e: Exception) {
                error = e.stackTraceToString()
                Log.e("PaperPlaneSoak", "Soak failed", e)
            } finally {
                HandState.testInput = false
                HandState.right = null; HandState.left = null
                HandState.hasRight = false; HandState.hasLeft = false; HandState.lastFrameNs = 0L
                GameState.handLabel = "未检测到手"; GameState.pinching = false
                GameState.coins = savedCoins; GameState.bestDistance = savedBest
                GameState.upgrades.clear(); GameState.upgrades.putAll(savedUpgrades)
                GameState.totalDistance = savedTotalDistance
                GameState.unlockedPlanes.clear(); GameState.unlockedPlanes.putAll(savedUnlocked)
                GameState.challengeIndex = savedChallenge
                GameState.lastChallengeCompleted = savedChallengeCompleted
                GameState.lastChallengeTarget = savedChallengeTarget
                GameState.landingHits = savedLandingHits
                GameState.lastLandingHit = savedLandingHit
                GameState.lastFlightWasRecord = savedRecord; GameState.lastUnlockMessage = savedUnlockMessage
                GameState.currentPlane = savedType; GameState.showHelp = false
                GameState.lastResult = savedResult
                GameState.lastFlightDistance = savedLastDistance
                GameplayManager.spawnPlane(forceRespawn = true)
                GameState.showHelp = savedHelp
                GameState.saveProgress()
                report.put("complete", true).put("passed", error == null)
                    .put("error", error ?: JSONObject.NULL).put("restoredProgress", true)
                checkpoint()
                Log.i("PaperPlaneSoak", "Soak finished: iterations=$iterations passed=${error == null}")
            }
        }
        job?.invokeOnCompletion { app.filesDir.resolve("soak.json").writeText(status().toString(2)) }
    }
}
