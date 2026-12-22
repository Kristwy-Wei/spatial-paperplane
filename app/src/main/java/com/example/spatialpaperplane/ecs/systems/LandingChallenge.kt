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
    var airPosition: Vector3? = null
        private set
    var airNormal: Vector3 = Vector3(0f,0f,1f)
        private set
    var passedThrough = false
        private set
    internal var enabledInSelfTest = false
    private var airClearanceShape: ShapeResource? = null
    private var marker: Entity? = null
    private var mesh: MeshResource? = null
    private var material: PhysicallyBasedMaterial? = null
    private var innerMesh: MeshResource? = null
    private var innerMaterial: PhysicallyBasedMaterial? = null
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

    fun beginFlight() { settled = false; passedThrough = false; GameState.airRingCleared = false }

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
        // Prefer a clear near-hand approach, then retain a real distant goal for bank shots.
        for(preferDirect in listOf(true,false)) {
        for (step in bearings.indices) {
            val bearing = bearings[(step + nextBearing) % bearings.size]
            val direction = forward * cos(bearing) + side * sin(bearing)
            for (distance in listOf(2.4f, 3f, 3.6f, 4.2f, 4.8f)) {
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
                val gateCenter = Vector3(measuredCenter.x,maxOf(measuredCenter.y+0.78f,origin.y+0.18f),measuredCenter.z)
                if(preferDirect && !RoomFlightPath.releaseOptions(origin,gateCenter).any {
                        RoomFlightPath.clear(it,gateCenter,0.04f)
                    }) {
                    reject("flightCorridor");continue
                }
                val viewer = GameplayManager.cameraAnchor?.let { owner.convertPositionFrom(Vector3.ZERO,it) } ?: origin
                val relative = gateCenter-viewer
                if (sqrt(relative.x*relative.x+relative.z*relative.z)<2.4f) { reject("gateTooNear"); continue }
                val towardPlayer = Vector3(origin.x-gateCenter.x,0f,origin.z-gateCenter.z)
                if (towardPlayer.length() < 0.1f) { reject("gateDirection"); continue }
                val gateNormal = towardPlayer / towardPlayer.length()
                val gateAxis = Vector3.cross(Vector3.UP,gateNormal)
                val gateRotation = Quat(gateAxis / gateAxis.length(),Math.PI.toFloat()*0.5f)
                val gateClearance = airClearanceShape ?: ShapeResource.createBox(Vector3(0.80f,0.10f,0.80f))
                    .also { airClearanceShape=it }
                if (!MeshScanManager.contains(gateCenter,owner) || scene.convexCast(gateClearance,
                        gateCenter+gateNormal*0.025f,gateRotation,gateNormal*-1f,0.05f,
                        CollisionCastHitMode.ALL,mask,owner).results.isNotEmpty()) { reject("airGateClearance"); continue }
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
                airPosition = gateCenter
                airNormal = gateNormal
                searchSummary = "surfaces=$surfaces flatPatches=$flatPatches supportMeshes=${support.size}"
                showMarker(gateCenter,0.38f,gateRotation)
                GameState.landingTargetText = "穿过金环 +8"
                updateDescription("真实房间净空中的悬浮金环，直径76厘米；穿过奖励8金币，尚未穿过")
                return true
            }
        }
        }
        GameState.landingTargetText = ""
        GameState.ringDirection = ""
        searchSummary = "surfaces=$surfaces flatPatches=$flatPatches rejected=$rejected; no measured flat target"
        updateDescription("当前已加载网格没有可用的平整落点")
        return false
    }

    /** Called once at a real Mesh contact; expiry/boundary events never count. */
    fun settle(planePosition: Vector3, flightDistance: Float = GameState.currentDistance,
        launchSpeed: Float = GameState.lastLaunchSpeed): Boolean {
        if (settled) return false
        settled = true
        return passedThrough
    }

    fun nextTarget() {
        nextBearing = (nextBearing + 1) % bearings.size
        clearTarget()
        lastAttempt = 0L
    }

    fun clearTarget() {
        target = null
        airPosition = null
        passedThrough = false
        GameState.airRingCleared = false
        GameState.ringDirection = ""
        marker?.destroy()
        marker = null
        GameState.landingTargetText = ""
        updateDescription("正在选择真实落点")
    }

    fun updateHint() {
        val current = target ?: return
        val camera = GameplayManager.cameraAnchor ?: return
        val relative = camera.convertPositionFrom(airPosition ?: current.position, GameplayManager.planeRoot)
        val direction = when {
            relative.z > 0.1f -> "身后"
            relative.x < -0.35f -> "左侧"
            relative.x > 0.35f -> "右侧"
            else -> "前方"
        }
        val plane = GameplayManager.getCurrentPlane()?.components?.get(
            com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java)
        val bonus = if (plane != null && !plane.isBeingHeld && !plane.hasHitMesh) plane.bounceCount * 4 else 0
        GameState.ringDirection = direction
        GameState.landingTargetText = if (passedThrough) "穿环成功 +${8+bonus}" else "$direction 金环 +${8+bonus}"
    }

    /** Called with the actual nose segment clipped before the nearest real furniture hit. */
    fun sweep(plane: Entity,start: Vector3,end: Vector3) {
        val center=airPosition ?: return
        val comp=plane.components[com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java] ?: return
        if ((com.example.spatialpaperplane.data.HandState.testInput && !enabledInSelfTest) ||
            passedThrough || comp.isBeingHeld || comp.hasHitMesh || plane !== GameplayManager.getCurrentPlane() ||
            !GameState.roomReady || !com.example.spatialpaperplane.data.FlightGoals.isFirstThrow(
                GameState.currentDistance,GameState.lastLaunchSpeed)) return
        if (!AirRingContact.crosses(start,end,center,airNormal,0.35f)) return
        passedThrough=true
        GameState.airRingCleared=true
        GameState.status="✨ 穿环成功 +8"
        AirRingFx.spawn(center,airNormal)
        BankShotChallenge.onTarget(true)
        updateDescription("已穿过悬浮金环，奖励在本轮结束时结算一次")
    }

    fun finishPassedThrough(): Boolean {
        if (settled || !passedThrough) return false
        settled=true
        return true
    }

    private fun updateDescription(value: String) {
        root.components[AccessibilityComponent::class.java]?.value = value
    }

    private fun showMarker(position: Vector3, radius: Float, orientation: Quat) {
        marker?.destroy()
        if (mesh == null) {
            val vertices = ArrayList<Vector3>()
            val normals = ArrayList<Vector3>()
            val indices = ArrayList<Int>()
            val innerIndices = ArrayList<Int>()
            // A thin, bevelled frame: 76cm outside, 70cm clear opening, 1.5cm depth.
            val profile = listOf(1f to -0.01f, 1f to 0.01f, 0.992f to 0.02f,
                0.92905f to 0.02f, 0.92105f to 0.01f, 0.92105f to -0.01f,
                0.92905f to -0.02f, 0.992f to -0.02f)
            val major=96
            repeat(major) { i ->
                val a=i*2f*Math.PI.toFloat()/major
                val b=(i+1)*2f*Math.PI.toFloat()/major
                repeat(profile.size) { j ->
                    val from=profile[j];val to=profile[(j+1)%profile.size]
                    val dr=to.first-from.first;val dy=to.second-from.second
                    val length=sqrt(dr*dr+dy*dy)
                    val base=vertices.size
                    for ((angle,p) in listOf(a to from,a to to,b to from,b to to)) {
                        vertices.add(Vector3(cos(angle)*p.first,p.second,sin(angle)*p.first))
                        normals.add(Vector3(cos(angle)*dy/length,-dr/length,sin(angle)*dy/length))
                    }
                    // The inner bevel is warm ivory, a narrow finish on the same physical frame.
                    val faces=if(j in 3..5)innerIndices else indices
                    faces.addAll(listOf(base,base+1,base+2,base+2,base+1,base+3))
                }
            }
            MeshResource.createWithMeshModel(MeshModel(vertices,indices,normals=normals),
                BoundingBox(Vector3.ZERO,Vector3(1f,0.025f,1f)),"ChampagneAirRing").also { it.toGlobal(); mesh=it }
            MeshResource.createWithMeshModel(MeshModel(vertices,innerIndices,normals=normals),
                BoundingBox(Vector3.ZERO,Vector3(1f,0.025f,1f)),"IvoryAirRingBevel").also { it.toGlobal(); innerMesh=it }
        }
        val ringMaterial = material ?: PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.90f,0.76f,0.48f,1f))
            setMetallic(0.68f)
            setRoughness(0.38f)
            setEmissiveColor(Color4(0f,0f,0f,1f))
            setCullingMode(MaterialCullingMode.NONE)
            toGlobal()
        }.also { material = it }
        val bevelMaterial = innerMaterial ?: PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.97f,0.92f,0.80f,1f))
            setMetallic(0.05f);setRoughness(0.52f)
            setEmissiveColor(Color4(0f,0f,0f,1f))
            setCullingMode(MaterialCullingMode.NONE);toGlobal()
        }.also { innerMaterial=it }
        root.components[TransformComponent::class.java]?.apply {
            this.position = position
            quaternion = orientation
        }
        marker = ModelEntity(checkNotNull(mesh), ringMaterial).apply {
            setName("MeasuredSurfaceLandingRing")
            components[TransformComponent::class.java]?.scaleVector = Vector3(radius, radius, radius)
            addChild(ModelEntity(checkNotNull(innerMesh),bevelMaterial).apply {setName("IvoryInnerBevel")})
            root.addChild(this)
        }
    }

    internal fun hasPhysicalPresentation(): Boolean {
        val m = material ?: return false
        val ivory=innerMaterial ?: return false
        val emission=m.getEmissiveColor();val innerEmission=ivory.getEmissiveColor()
        return mesh?.hasNormals()==true && innerMesh?.hasNormals()==true &&
            m.getMetallic() in 0.55f..0.8f && m.getRoughness() in 0.3f..0.5f &&
            ivory.getMetallic()<0.1f && ivory.getRoughness()>0.4f &&
            emission==Color4(0f,0f,0f,1f) && innerEmission==Color4(0f,0f,0f,1f)
    }

    fun reset() {
        clearTarget()
        mesh?.close(); mesh = null
        material?.close(); material = null
        innerMesh?.close();innerMesh=null
        innerMaterial?.close();innerMaterial=null
        clearanceShape?.close(); clearanceShape = null
        airClearanceShape?.close(); airClearanceShape=null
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
