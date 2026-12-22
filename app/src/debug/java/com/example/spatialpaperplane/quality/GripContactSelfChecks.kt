package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.ecs.systems.HandThrowSystem
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Check the loaded fuselage triangles, not a contact inferred from the implementation offset. */
internal object GripContactSelfChecks {
    private fun descendants(root: Entity): List<Entity> = listOf(root) + root.getChildren().flatMap(::descendants)

    private fun onFuselage(plane: Entity, point: Vector3): Boolean {
        val body = plane.getChildren().single { it.getName() == "GeneratedBody" }
        return descendants(body).any { node ->
            val mesh = node.components[ModelComponent::class.java]?.mesh ?: return@any false
            val positions = mesh.getPositions()
            val indices = mesh.getTriangleIndices()
            fun vertex(index: Int) = node.convertPositionTo(Vector3(positions[index * 3],
                positions[index * 3 + 1], positions[index * 3 + 2]), plane)
            indices.toList().chunked(3).any { face ->
                val a = vertex(face[0]); val ab = vertex(face[1]) - a; val ac = vertex(face[2]) - a
                val ap = point - a; val normal = Vector3.cross(ab, ac)
                if (normal.length() < 1e-9f || abs(Vector3.dot(ap, normal)) / normal.length() > 0.00002f)
                    return@any false
                // Cross-product areas avoid cancellation for the classic's very thin keel.
                // At a shared edge, use the same physical20 micrometer tolerance as the face.
                val area = Vector3.dot(normal, normal)
                val u = Vector3.dot(Vector3.cross(ap, ac), normal) / area
                val v = Vector3.dot(Vector3.cross(ab, ap), normal) / area
                if (u >= 0f && v >= 0f && u + v <= 1f) return@any true
                fun edgeDistance(from: Vector3, to: Vector3): Float {
                    val edge = to - from
                    val square = Vector3.dot(edge, edge)
                    val t = if (square > 0f) (Vector3.dot(point - from, edge) / square).coerceIn(0f, 1f) else 0f
                    return (point - (from + edge * t)).length()
                }
                minOf(edgeDistance(a, a + ab), edgeDistance(a, a + ac), edgeDistance(a + ab, a + ac)) <= 0.00002f
            }
        }
    }

    suspend fun run(record: (String, Boolean, Any) -> Unit) {
        try {
            for (type in PlaneType.entries) {
                GameplayManager.spawnPlane(type, forceRespawn = true)
                val plane = checkNotNull(GameplayManager.getCurrentPlane())
                val tx = checkNotNull(plane.components[TransformComponent::class.java])
                val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
                val grip = GeneratedPlaneModels.gripPosition(type)
                record("${type.name.lowercase()}-grip-is-on-loaded-fuselage", onFuselage(plane, grip),
                    "Grip=$grip lies on an actual loaded fixed-body triangle within20 micrometers")
                val point = tx.position
                val palm = point - Vector3(0f, 0.06f, -0.04f)
                val initial = tx.quaternion
                repeat(9) { SyntheticHands.feedHand(point, true, true, palmLocal = palm); delay(16) }
                var attached = GameState.planeGrabbed
                for (pose in listOf(Quat(Vector3.UP, 0.65f), Quat(Vector3(1f, 0f, 0f), 0.9f),
                    Quat(Vector3(0f, 0f, 1f), -1.1f),
                    Quat(Vector3.UP, -0.4f) * Quat(Vector3(1f, 0f, 0f), -0.5f) * Quat(Vector3(0f, 0f, 1f), 0.7f))) {
                    var tips=point
                    repeat(8) { i ->
                        val movingPalm=palm+Vector3(0.012f,0.008f,0f)*i.toFloat()
                        tips=movingPalm+pose.rotateVector(point-palm+Vector3(0.025f,0f,0f))
                        SyntheticHands.feedHand(tips, true, true, palmRotation = pose,
                            palmLocal = movingPalm,pinchStrength=0.25f); delay(16)
                    }
                    val desired = pose * initial
                    attached = attached && GameplayManager.getCurrentPlane() === plane && comp.isBeingHeld &&
                        (plane.convertPositionTo(grip, GameplayManager.planeRoot) - tips).length() < 0.002f &&
                        Vector3.dot(tx.quaternion.rotateVector(Vector3.UP), desired.rotateVector(Vector3.UP)) > 0.999f &&
                        Vector3.dot(tx.quaternion.rotateVector(Vector3(0f, 0f, -1f)),
                            desired.rotateVector(Vector3(0f, 0f, -1f))) > 0.999f && comp.velocity == Vector3.ZERO
                }
                record("${type.name.lowercase()}-real-contact-follows-pitch-roll-yaw", attached,
                    "Four wrist poses with relaxed39mm pinch and fast palm translation keep contact within2mm; no flight impulse")
            }
            GameplayManager.spawnPlane(forceRespawn = true)
            val plane = checkNotNull(GameplayManager.getCurrentPlane())
            val tx = checkNotNull(plane.components[TransformComponent::class.java])
            val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
            val point = tx.position; val palm = point - Vector3(0f, 0.07f, -0.04f)
            repeat(9) { SyntheticHands.feedHand(point, true, true, palmLocal = palm); delay(16) }
            val before = HandThrowSystem.releaseDiagnostics().size
            repeat(2) { SyntheticHands.feedHand(point + Vector3(0.025f, 0.02f, 0f), true, true,
                palmLocal = palm, pinchStrength = 0.05f); delay(16) }
            val contact = plane.convertPositionTo(GeneratedPlaneModels.gripPosition(comp.planeType), GameplayManager.planeRoot)
            record("clear-opening-keeps-last-held-model-contact", comp.isBeingHeld &&
                (contact - point).length() < 0.002f && HandThrowSystem.releaseDiagnostics().size == before,
                "Two distinct clear-opening frames retain contact without completing a release")
            repeat(8) { SyntheticHands.feedHand(point, true, true, palmLocal = palm); delay(16) }
            record("closing-fingers-restores-current-model-contact", comp.isBeingHeld &&
                (plane.convertPositionTo(GeneratedPlaneModels.gripPosition(comp.planeType), GameplayManager.planeRoot) - point).length() < 0.002f &&
                comp.velocity == Vector3.ZERO, "Reclosing resumes current finger contact without an automatic launch")
        } finally {
            HandState.right = null; HandState.left = null
            GameplayManager.spawnPlane(forceRespawn = true)
        }
    }
}
