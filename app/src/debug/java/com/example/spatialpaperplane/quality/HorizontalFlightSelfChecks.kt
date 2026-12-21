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

internal object HorizontalFlightSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, snapshot: () -> JSONObject) {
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
            withTimeoutOrNull(1000) { while (comp.isBeingHeld && GameplayManager.getCurrentPlane() === plane) delay(5) }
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
    }
}
