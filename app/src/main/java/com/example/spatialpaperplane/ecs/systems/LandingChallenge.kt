package com.example.spatialpaperplane.ecs.systems

import android.os.SystemClock
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A marker on a measured room surface, never a substitute floor or collider. */
object LandingChallenge {
    val root = Entity().apply { setName("RealRoomLandingTarget") }
    data class Target(val position: Vector3, val radius: Float, val supportIds: Set<Long>, val orientation: Quat)
    var target: Target? = null
        private set
    private var marker: Entity? = null
    private var mesh: MeshResource? = null
    private var material: PhysicallyBasedMaterial? = null
    private var clearanceShape: ShapeResource? = null
    private var lastAttempt = 0L
    private var nextBearing = 0
    private val bearings = listOf(0f, -0.45f, 0.45f, -0.8f, 0.8f, -1.2f, 1.2f, -1.6f, 1.6f,
        -2f, 2f, -2.4f, 2.4f, -2.8f, 2.8f, Math.PI.toFloat())
    private var settled = false
    var searchSummary = "Not searched"
        private set

    fun initialize() {
        GameplayManager.planeRoot.addChild(root)
    }

    fun beginFlight() { settled = false }

    fun prepare(force: Boolean = false): Boolean {
        if (!GameState.roomReady || GameState.planeGrabbed) return false
        if (target != null && !force) return true
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastAttempt < 1000L) return false
        lastAttempt = now
        val owner = GameplayManager.planeRoot
        val scene = owner.scene ?: return false
        val plane = GameplayManager.getCurrentPlane() ?: return false
        val tx = plane.components[TransformComponent::class.java] ?: return false
        val origin = tx.position
        val forward = tx.quaternion.rotateVector(Vector3(0f, 0f, -1f))
        val side = Vector3(-forward.z, 0f, forward.x)
        var surfaces = 0
        var flatPatches = 0
        val rejected = mutableMapOf<String, Int>()
        fun reject(reason: String) { rejected[reason] = (rejected[reason] ?: 0) + 1 }
        val mask = CollisionGroup(GameConfig.GROUP_SPATIAL_MESH)
        fun surface(point: Vector3): Pair<Vector3, Long>? {
            return MeshScanManager.surfaceBelow(point,owner) ?: run { reject("missingTriangle"); null }
        }
        for (step in bearings.indices) {
            val bearing = bearings[(step + nextBearing) % bearings.size]
            val direction = forward * cos(bearing) + side * sin(bearing)
            for (distance in listOf(0.55f, 0.9f, 1.4f, 2f, 2.6f, 3.2f, 4f, 4.8f)) {
                val candidate = surface(origin + direction * distance + Vector3(0f, 0.05f, 0f)) ?: continue
                surfaces++
                val center = candidate.first
                if (origin.y - center.y !in 0.04f..2.5f) { reject("height"); continue }
                val support = mutableSetOf(candidate.second)
                val samples = ArrayList<Vector3>()
                val patch = listOf(-0.36f, 0f, 0.36f).all { x ->
                    listOf(-0.36f, 0f, 0.36f).all { z ->
                        val point = center + Vector3(x, 1.2f, z)
                        val sampled = surface(point)
                        if (sampled != null) { support.add(sampled.second); samples.add(sampled.first) }
                        else reject("sampleMissing")
                        if (sampled != null && !MeshScanManager.contains(sampled.first + Vector3(0f, 0.08f, 0f), owner))
                            reject("sampleUncovered")
                        sampled != null &&
                            MeshScanManager.contains(sampled.first + Vector3(0f, 0.08f, 0f), owner)
                    }
                }
                if (!patch) { reject("patch"); continue }
                // Fit the actual sampled surface instead of assuming that room tracking's
                // horizontal axes exactly match a level floor. Reject curvature and steepness.
                val meanY = samples.map { it.y }.average().toFloat()
                val slopeX = samples.sumOf { ((it.x - center.x) * (it.y - meanY)).toDouble() }.toFloat() /
                    samples.sumOf { ((it.x - center.x) * (it.x - center.x)).toDouble() }.toFloat()
                val slopeZ = samples.sumOf { ((it.z - center.z) * (it.y - meanY)).toDouble() }.toFloat() /
                    samples.sumOf { ((it.z - center.z) * (it.z - center.z)).toDouble() }.toFloat()
                if (!slopeX.isFinite() || !slopeZ.isFinite() || !meanY.isFinite()) { reject("fit"); continue }
                if (sqrt(slopeX * slopeX + slopeZ * slopeZ) > 0.16f || samples.any {
                        abs(it.y - meanY - slopeX * (it.x - center.x) - slopeZ * (it.z - center.z)) > 0.025f
                    }) { reject("slopeOrResidual"); continue }
                val measuredCenter = Vector3(center.x, meanY, center.z)
                val axis = Vector3(-slopeZ, 0f, slopeX)
                val orientation = if (axis.length() < 0.001f) Quat.identity() else
                    Quat(axis / axis.length(), acos(1f / sqrt(1f + slopeX * slopeX + slopeZ * slopeZ)))
                val clearance = clearanceShape ?: ShapeResource.createBox(Vector3(0.72f, 0.04f, 0.72f))
                    .also { clearanceShape = it }
                val normal = orientation.rotateVector(Vector3.UP)
                if (scene.convexCast(clearance, measuredCenter + normal * 1.2f, orientation,
                        normal * -1f, 1.13f, CollisionCastHitMode.NEAREST, mask, owner)
                        .results.isNotEmpty()) { reject("clearance"); continue }
                flatPatches++
                // The player's release height can change while holding the paper. A low idle
                // pose beside a desk does not establish the later flight path; real colliders
                // still decide whether the player's throw reaches this measured surface.
                val radius = when {
                    GameState.landingHits >= 6 -> 0.26f
                    GameState.landingHits >= 3 -> 0.30f
                    else -> 0.34f
                }
                target = Target(measuredCenter, radius, support.toSet(), orientation)
                searchSummary = "surfaces=$surfaces flatPatches=$flatPatches supportMeshes=${support.size}"
                showMarker(measuredCenter, radius, orientation)
                GameState.landingTargetText = "落入金色圆环 · +8 金币"
                updateDescription("真实网格平整落点，半径 %.0f 厘米，命中奖励 8 金币".format(radius * 100f))
                return true
            }
        }
        GameState.landingTargetText = ""
        searchSummary = "surfaces=$surfaces flatPatches=$flatPatches rejected=$rejected; no measured flat target"
        updateDescription("当前已加载网格没有可用的平整落点")
        return false
    }

    /** Called once at a real Mesh contact; expiry/boundary events never count. */
    fun settle(planePosition: Vector3, flightDistance: Float = GameState.currentDistance,
        launchSpeed: Float = GameState.lastLaunchSpeed): Boolean {
        if (settled) return false
        settled = true
        if (!com.example.spatialpaperplane.data.FlightGoals.isFirstThrow(flightDistance, launchSpeed)) return false
        val current = target ?: return false
        val delta = planePosition - current.position
        val owner = GameplayManager.planeRoot
        if (sqrt(delta.x * delta.x + delta.z * delta.z) > current.radius || abs(delta.y) > 0.22f) return false
        val hit = owner.scene?.rayCast(planePosition + Vector3(0f, 0.05f, 0f), Vector3(0f, -1f, 0f),
            0.35f, CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), owner)
            ?.results?.firstOrNull() ?: return false
        val contact = current.orientation.conjugate().rotateVector(hit.position - current.position)
        return MeshScanManager.isRoomMesh(hit.entity) && abs(contact.y) <= 0.035f &&
            sqrt(contact.x * contact.x + contact.z * contact.z) <= current.radius
    }

    fun nextTarget() {
        nextBearing = (nextBearing + 1) % bearings.size
        clearTarget()
        lastAttempt = 0L
    }

    fun clearTarget() {
        target = null
        marker?.destroy()
        marker = null
        GameState.landingTargetText = ""
        updateDescription("正在选择真实落点")
    }

    fun updateHint() {
        val current = target ?: return
        val camera = GameplayManager.cameraAnchor ?: return
        val relative = camera.convertPositionFrom(current.position, GameplayManager.planeRoot)
        val direction = when {
            relative.z > 0.1f -> "身后"
            relative.x < -0.35f -> "左侧"
            relative.x > 0.35f -> "右侧"
            else -> "前方"
        }
        val plane = GameplayManager.getCurrentPlane()?.components?.get(
            com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java)
        val bonus = if (plane != null && !plane.isBeingHeld && !plane.hasHitMesh) plane.bounceCount * 4 else 0
        GameState.landingTargetText = "金色圆环在$direction · +${8 + bonus} 金币"
    }

    private fun updateDescription(value: String) {
        root.components[AccessibilityComponent::class.java]?.value = value
    }

    private fun showMarker(position: Vector3, radius: Float, orientation: Quat) {
        marker?.destroy()
        val ringMesh = mesh ?: run {
            val vertices = ArrayList<Vector3>()
            val indices = ArrayList<Int>()
            repeat(48) { i ->
                val a = i * 2f * Math.PI.toFloat() / 48
                val b = (i + 1) * 2f * Math.PI.toFloat() / 48
                val offset = vertices.size
                vertices.addAll(listOf(Vector3(cos(a), 0f, sin(a)), Vector3(cos(b), 0f, sin(b)),
                    Vector3(cos(a) * 0.88f, 0f, sin(a) * 0.88f), Vector3(cos(b) * 0.88f, 0f, sin(b) * 0.88f)))
                indices.addAll(listOf(offset, offset + 2, offset + 1, offset + 1, offset + 2, offset + 3))
            }
            MeshResource.createWithMeshModel(MeshModel(vertices, indices),
                BoundingBox(Vector3.ZERO, Vector3(1f, 0.01f, 1f)), "LandingRing").also { it.toGlobal(); mesh = it }
        }
        val ringMaterial = material ?: PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1f, 0.75f, 0.12f, 1f))
            setEmissiveColor(Color4(0.8f, 0.48f, 0.04f, 1f))
            setMetallic(0f)
            setRoughness(1f)
            setCullingMode(MaterialCullingMode.NONE)
            toGlobal()
        }.also { material = it }
        root.components[TransformComponent::class.java]?.apply {
            this.position = position + orientation.rotateVector(Vector3(0f, 0.025f, 0f))
            quaternion = orientation
        }
        marker = ModelEntity(ringMesh, ringMaterial).apply {
            setName("MeasuredSurfaceLandingRing")
            components[TransformComponent::class.java]?.scaleVector = Vector3(radius, radius, radius)
            root.addChild(this)
        }
    }

    fun reset() {
        clearTarget()
        mesh?.close(); mesh = null
        material?.close(); material = null
        clearanceShape?.close(); clearanceShape = null
        lastAttempt = 0L
        settled = false
        updateDescription("尚未准备真实落点")
    }
}

class LandingChallengeSystem : System() {
    private var hintTime = 0f
    override fun update(context: SceneUpdateContext) {
        if (!GameState.planeGrabbed && GameplayManager.getCurrentPlane()?.components
                ?.get(com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java)?.isBeingHeld == true)
            LandingChallenge.prepare()
        hintTime += context.deltaTime
        if (hintTime >= 0.25f) {
            hintTime = 0f
            LandingChallenge.updateHint()
        }
    }
}
