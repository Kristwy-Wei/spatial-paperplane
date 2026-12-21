package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.components.FlightEnd
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.ecs.systems.LandingChallenge
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*
import org.json.JSONObject

/** Keep measured landing checks in a small coroutine, separate from the full suite. */
internal object LandingSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, snapshot: () -> JSONObject) {
        HandState.publishFrame(null, null, SystemClock.elapsedRealtimeNanos())
        GameplayManager.switchPlane(PlaneType.CLASSIC)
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
                GameState.upgrades.clear()
                GameplayManager.spawnPlane(forceRespawn = true)
                val landingPlane = checkNotNull(GameplayManager.getCurrentPlane())
                val landingTx = checkNotNull(landingPlane.components[TransformComponent::class.java])
                val landingSweep = com.pico.spatial.core.ecs.resource.ShapeResource.createBox(
                    com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(PlaneType.CLASSIC))
                val landingDirection = try {
                    listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f), Vector3(0f,0f,-1f))
                        .first { direction ->
                            val start = landing.position - direction * 0.65f + Vector3(0f,0.35f,0f)
                            (0..40).all { MeshScanManager.contains(start + direction * (it * 0.02f), GameplayManager.planeRoot) } &&
                                GameplayManager.planeRoot.scene!!.rayCast(start + Vector3(0f,1f,0f), Vector3(0f,-1f,0f),
                                1.5f, CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot)
                                .results.firstOrNull()?.let { kotlin.math.abs(it.position.y - landing.position.y) < 0.08f } == true &&
                            GameplayManager.planeRoot.scene!!.convexCast(landingSweep,
                                    start, landingTx.quaternion, direction, 0.8f,
                                    CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot)
                                    .results.isEmpty()
                        }
                } finally { landingSweep.close() }
                val landingStart = landing.position - landingDirection * 0.65f + Vector3(0f, 0.35f, 0f)
                landingTx.position = landingStart
                GameplayManager.refreshRoomReadiness()
                repeat(8) { SyntheticHands.feedHand(landingStart, true, right); delay(16) }
                val hitsBefore = GameState.landingHits
                // Use actual sample time so frame cost cannot turn the same fixture into
                // a weaker throw. These are synthetic joints, never a fixed flight impulse.
                val motionStart = SystemClock.elapsedRealtimeNanos()
                var sampleTime = motionStart
                while (sampleTime - motionStart < 180_000_000L) {
                    val moved = 1.2f * (sampleTime - motionStart) / 1_000_000_000f
                    SyntheticHands.feedHand(landingStart + landingDirection * moved, true, right, frameTimeNs=sampleTime)
                    delay(16)
                    sampleTime = SystemClock.elapsedRealtimeNanos()
                }
                val moved = 1.2f * (sampleTime - motionStart) / 1_000_000_000f
                SyntheticHands.feedHand(landingStart + landingDirection * moved, false, right, frameTimeNs=sampleTime)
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
    }
}
