package com.example.spatialpaperplane.quality

import android.content.Context
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.*
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Eleven checks: authored tip bounds, three-plane native contact matrix and cue timing. */
internal object NoseSelfChecks {
    suspend fun run(context: Context, record: (String, Boolean, Any) -> Unit) {
        record("nose-regions-enclose-generated-tips-only", PlaneType.entries.all { type ->
            val data = JSONObject(context.assets.open("models/${type.name.lowercase()}.json").bufferedReader().use { it.readText() })
            val tipZ = data.getJSONArray("normalizedBounds").getJSONArray(0).getDouble(2).toFloat() * type.visualScale * 0.5f
            val offset = NoseContact.offset(type); val size = NoseContact.size(type)
            tipZ in (offset.z - size.z * 0.5f)..(offset.z + size.z * 0.5f) &&
                offset.z + size.z * 0.5f < tipZ * 0.5f && size.x < PaperPlaneFactory.collisionSize(type).x * 0.2f
        }, "Actual generated model front bounds are inside the small nose sweep, wings and tail outside")
        record("rebound-cue-recovers-without-speed-boost", BouncePresentation.motionScale(0f) == 0.28f &&
            BouncePresentation.motionScale(0.10f) == 0.28f && BouncePresentation.motionScale(0.45f) == 1f &&
            (0..60).map { BouncePresentation.motionScale(it / 100f) }.zipWithNext().all { it.first <= it.second && it.second <= 1f },
            "100ms at28percent, smooth recovery by450ms; no multiplier exceeds normal time")
        HandState.right = null; HandState.left = null
        GameplayManager.spawnPlane(forceRespawn = true)
        withTimeout(5000) { while (!GameState.roomReady) delay(20) }
        check(LandingChallenge.prepare(force = true)) { LandingChallenge.searchSummary }
        val surface = checkNotNull(LandingChallenge.target).position
        for (type in PlaneType.entries) {
            for ((name, rotation) in listOf("wing" to Quat(Vector3(0f,0f,1f),0.70f),
                "tail" to Quat(Vector3(1f,0f,0f),0.70f))) {
                GameplayManager.switchPlane(type)
                GameplayManager.spawnPlane(forceRespawn = true)
                val plane = checkNotNull(GameplayManager.getCurrentPlane())
                val tx = checkNotNull(plane.components[TransformComponent::class.java])
                val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
                tx.position = surface + Vector3(0f,0.06f,0f); tx.quaternion = rotation
                val scene = checkNotNull(GameplayManager.planeRoot.scene)
                val body = ShapeResource.createBox(PaperPlaneFactory.collisionSize(type))
                val nose = ShapeResource.createBox(NoseContact.size(type))
                // Keep a forward glide: a0.2m/s stalled paper tips nose-down during
                // this interval, creating a later valid nose hit instead of a side-only fixture.
                val direction = Vector3(0f,0f,-1.8f)
                val bodyHit: Boolean; val noseClear: Boolean
                try {
                    val group = CollisionGroup(GameConfig.GROUP_SPATIAL_MESH)
                    // Sweep onto the already-touching pose. Native initial-overlap
                    // casts can return NaN contact vectors on this room mesh.
                    bodyHit = scene.convexCast(body,tx.position+Vector3(0f,0.25f,0f),rotation,Vector3(0f,-1f,0f),0.25f,
                        CollisionCastHitMode.ALL,group,GameplayManager.planeRoot).results.any { MeshScanManager.isRoomMesh(it.entity) }
                    noseClear = scene.convexCast(nose,NoseContact.position(tx.position,rotation,type),rotation,
                        direction / direction.length(),0.03f,CollisionCastHitMode.ALL,group,GameplayManager.planeRoot)
                        .results.none { MeshScanManager.isRoomMesh(it.entity) }
                } finally { body.close(); nose.close() }
                val before = GameState.coins
                comp.isBeingHeld = false; comp.velocity = direction
                GameplayManager.onPlaneReleased(plane)
                delay(80)
                record("${type.name}-real-$name-contact-does-not-score", bodyHit && noseClear &&
                    !comp.hasHitMesh && comp.bounceCount == 0 && GameState.coins == before,
                    "Old full-plane bounds touch real surface=$bodyHit; nose initially clear=$noseClear; end=${comp.endReason}; time=${comp.flightTime}; nose=${NoseContact.position(tx.position,tx.quaternion,type)}; surface=$surface; coins=$before->${GameState.coins}")
            }
            GameplayManager.spawnPlane(forceRespawn = true)
            val plane = checkNotNull(GameplayManager.getCurrentPlane())
            val tx = checkNotNull(plane.components[TransformComponent::class.java])
            val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
            tx.position = surface + Vector3(0f,0.16f,0f)
            tx.quaternion = Quat.identity()
            comp.isBeingHeld = false; comp.velocity = Vector3(0f,-1.2f,0f)
            GameState.lastLaunchSpeed = 1.2f
            GameplayManager.onPlaneReleased(plane)
            val hit = withTimeoutOrNull(1500) { while (!comp.hasHitMesh) delay(5); true } == true
            record("${type.name}-real-nose-contact-settles", hit && comp.endReason == FlightEnd.MESH_HIT,
                "Native moving nose cast against measured floor; end=${comp.endReason}; time=${comp.flightTime}")
        }
        GameplayManager.spawnPlane(forceRespawn = true)
    }
}
