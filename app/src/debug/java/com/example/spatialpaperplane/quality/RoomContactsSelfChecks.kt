package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.*
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*
import org.json.JSONObject

internal object RoomContactsSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, snapshot: () -> JSONObject) {
        var frozenRoomSignature: List<String>? = null
        fun roomSignature() = MeshScanManager.root.getChildren().sortedBy { it.id }.map {
            val mesh = checkNotNull(it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.mesh)
            "${it.id}:${mesh.getPositions().contentHashCode()}:${mesh.getTriangleIndices().contentHashCode()}"
        }
        // Search from an idle, level plane, matching the production target system.
        // The previous strength probe may still be flying with a steep nose pitch.
        HandState.right = null; HandState.left = null
        GameplayManager.spawnPlane(forceRespawn = true)
        withTimeout(5000) { while (!GameState.roomReady) delay(50) }
        LandingChallenge.prepare(force = true)
        val contactSurface = checkNotNull(LandingChallenge.target) { LandingChallenge.searchSummary }.position
        for (type in PlaneType.entries) {
            for (right in listOf(true, false)) {
                GameplayManager.switchPlane(type)
                delay(100)
                val plane = GameplayManager.getCurrentPlane() ?: error("No plane")
                val comp = plane.components[PaperPlaneComponent::class.java] ?: error("No component")
                val tx = plane.components[TransformComponent::class.java] ?: error("No transform")
                // A broad measured floor patch avoids turning a desk-edge escape into
                // an expected contact. Keep the stronger glide and real coverage intact.
                tx.position = contactSurface + Vector3(0f, 0.30f, 0f)
                val grabPosition = tx.position
                val start = grabPosition + Vector3(0f, 0.12f, 0f)
                val root = GameplayManager.planeRoot
                val scene = root.scene ?: error("No scene")
                val dirs = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f),
                    Vector3(0f,0f,-1f), Vector3(0f,-1f,0f))
                val candidates = dirs.mapNotNull { dir ->
                    if (!(0..7).all { MeshScanManager.contains(start + dir * (it * 0.018f), root) })
                        return@mapNotNull null
                    scene.rayCast(start, dir, 8f, CollisionCastHitMode.NEAREST,
                        CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root).results.firstOrNull()
                        ?.takeIf { MeshScanManager.isRoomMesh(it.entity) && it.distance > 0.15f }
                        ?.let { dir to it }
                }
                val target = candidates.firstOrNull { it.first.y < 0f }
                    ?: error("No measured floor below the covered contact fixture")
                record("${type.name}-$right-room-target", true, "${target.second.entity.getName()} ${target.second.distance}m")
                repeat(8) { SyntheticHands.feedHand(grabPosition, true, right); delay(16) }
                record("${type.name}-$right-grab", GameState.status.startsWith("已抓住"), snapshot())
                if (frozenRoomSignature == null) frozenRoomSignature = roomSignature()
                repeat(15) { i -> SyntheticHands.feedHand(grabPosition + Vector3(0f, 0.12f * (i + 1) / 15, 0f), true, right); delay(16) }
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
                    GameState.coins == before + GameConfig.COINS_PER_HIT + FlightRewards.distanceCoins(GameState.currentDistance) +
                        (if (GameState.lastLandingHit) 8 else 0) + GameState.lastTrickBonus + GameState.lastBounceBonus,
                    "${GameState.lastResult}; coins=$before->${GameState.coins}; time=${comp.flightTime}")
                withTimeout(2000) { while (GameplayManager.getCurrentPlane() === plane) delay(20) }
                record("${type.name}-$right-respawn", GameplayManager.getCurrentPlane() !== plane,
                    snapshot())
                HandState.right = null; HandState.left = null
            }
        }
        record("room-geometry-stays-fixed-during-play", MeshScanManager.frozen &&
            frozenRoomSignature == roomSignature(), "Paired room geometry and poses stay fixed during play")
    }
}
