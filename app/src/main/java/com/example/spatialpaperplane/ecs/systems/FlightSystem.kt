package com.example.spatialpaperplane.ecs.systems

import android.util.Log
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.components.FlightEnd
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Vector3
import kotlin.math.ceil
import kotlin.math.sqrt

/** Kinematic motion and swept collision tests, all in PaperPlaneRoot coordinates (meters). */
class FlightSystem : System() {
    private val sweepShapes = PlaneType.entries.associateWith {
        ShapeResource.createBox(NoseContact.size(it))
    }
    private var lastLogTime = 0f

    override fun update(context: SceneUpdateContext) {
        val plane = GameplayManager.getCurrentPlane() ?: return
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (comp.isBeingHeld || comp.hasHitMesh) return
        val root = GameplayManager.planeRoot
        val scene = root.scene ?: return
        val tx = plane.components[TransformComponent::class.java] ?: return
        // Sweep the moving nose, including its change of orientation, in every substep.
        val frameDt = context.deltaTime.coerceIn(0f, 0.05f)
        val steps = ceil(frameDt / (1f / 90f)).toInt().coerceAtLeast(1)
        val dt = frameDt / steps
        repeat(steps) {
            if (comp.hasHitMesh) return
            comp.flightTime += dt
            val reboundScale = if (comp.bounceCount > 0) BouncePresentation.motionScale(comp.reboundAge) else 1f
            val motionDt = dt * minOf(reboundScale, BalloonHitPresentation.motionScale(comp.balloonHitAge))
            comp.balloonHitAge += dt
            comp.reboundAge += dt
            val previousVelocity = comp.velocity
            comp.velocity = GlideMotion.velocity(previousVelocity, comp.planeType, GameState.glideBonus(), motionDt, comp.glideForward)
            val delta = (previousVelocity + comp.velocity) * (0.5f * motionDt)
            val nextRotation = GlideMotion.orientation(tx.quaternion, comp.velocity, dt)
            val noseStart = NoseContact.position(tx.position, tx.quaternion, comp.planeType)
            val noseDelta = NoseContact.position(tx.position + delta, nextRotation, comp.planeType) - noseStart
            val length = noseDelta.length()
            if (length > 0.00001f) {
                val clearingBounce = comp.bounceCount > 0 && comp.reboundAge < BouncePresentation.DURATION &&
                    Vector3.dot(comp.velocity, comp.lastBounceNormal) > 0f &&
                    (tx.position - comp.lastBouncePosition).length() < 0.35f
                val hit = scene.convexCast(
                    sweepShapes.getValue(comp.planeType), noseStart, tx.quaternion, noseDelta / length, length,
                    if (clearingBounce) CollisionCastHitMode.ALL else CollisionCastHitMode.NEAREST,
                    CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root,
                ).results.filter {
                    // Skip only the separating initial contact. ALL still tests the rest
                    // of this swept path against every other real obstacle.
                    MeshScanManager.isRoomMesh(it.entity) && !(clearingBounce && it.distance <= 0.015f &&
                        Vector3.dot(it.normal, comp.lastBounceNormal) > 0.8f)
                }.minByOrNull { it.distance }
                if (hit != null && MeshScanManager.isRoomMesh(hit.entity)) {
                    val travel = (hit.distance - 0.005f).coerceIn(0f, length)
                    val fraction = travel / length
                    val contactPosition = tx.position + delta * fraction
                    if (!MeshScanManager.contains(contactPosition, root)) {
                        GameplayManager.onPlaneExpired(plane, FlightEnd.SCAN_BOUNDARY)
                        return
                    }
                    tx.position = contactPosition
                    tx.quaternion = com.pico.spatial.core.math.Quat.slerp(tx.quaternion, nextRotation, fraction)
                    BalloonChallenge.sweep(plane, noseStart, NoseContact.position(tx.position, tx.quaternion, comp.planeType))
                    LandingChallenge.sweep(plane, noseStart, NoseContact.position(tx.position, tx.quaternion, comp.planeType))
                    GameState.currentDistance += sqrt(delta.x * delta.x + delta.z * delta.z) * fraction
                    Log.d(GameConfig.LOG_TAG, "Swept nose hit: ${hit.entity.getName()} distance=${hit.distance}")
                    if (GameplayManager.tryBounce(plane, hit.position, hit.normal,hit.entity.id)) return@repeat
                    GameplayManager.onMeshHit(plane, hit.position)
                    return
                }
                val next = tx.position + delta
                if (!MeshScanManager.contains(next, root)) {
                    GameplayManager.onPlaneExpired(plane, FlightEnd.SCAN_BOUNDARY)
                    return
                }
                BalloonChallenge.sweep(plane, noseStart, noseStart + noseDelta)
                LandingChallenge.sweep(plane, noseStart, noseStart + noseDelta)
                tx.position = next
                GameState.currentDistance += sqrt(delta.x * delta.x + delta.z * delta.z)
            }
            tx.quaternion = nextRotation
            if (comp.flightTime >= GameConfig.PLANE_LIFETIME) {
                GameplayManager.onPlaneExpired(plane, FlightEnd.EXPIRED)
                return
            }
        }
        GameplayManager.updateFlightSound(plane, comp.velocity.length(), comp.flightTime)
        GameState.currentFlightProgress = (comp.flightTime / GameConfig.PLANE_LIFETIME).coerceIn(0f, 1f)
        if (comp.flightTime - lastLogTime >= 0.5f || comp.flightTime < lastLogTime) {
            lastLogTime = comp.flightTime
            Log.d(GameConfig.LOG_TAG, "Flight t=${comp.flightTime} pos=${tx.position} distance=${GameState.currentDistance}")
        }
    }
}
