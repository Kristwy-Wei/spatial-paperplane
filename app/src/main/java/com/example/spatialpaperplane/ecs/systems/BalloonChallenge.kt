package com.example.spatialpaperplane.ecs.systems

import android.os.SystemClock
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Small, visual-only targets; real room geometry owns every placement and flight limit. */
object BalloonChallenge {
    const val MAX_BALLOONS = 24
    val root = Entity().apply { setName("RoomBalloonChallenge") }
    private data class Balloon(val entity: Entity, val origin: Vector3, val color: Int,
        val phase: Float, val routeTarget: Boolean, var popped: Boolean = false)
    private data class Pop(val entity: Entity, val pieces: List<Entity>,
        val directions: List<Vector3>, val player: AudioPlayerController?, var age: Float = 0f)
    private val balloons = ArrayList<Balloon>()
    private val pops = ArrayList<Pop>()
    private val colors = listOf(Color4(1f, 0.20f, 0.23f, 1f), Color4(1f, 0.45f, 0.08f, 1f),
        Color4(1f, 0.75f, 0.10f, 1f), Color4(1f, 0.35f, 0.27f, 1f),
        Color4(1f, 0.55f, 0.45f, 1f), Color4(1f, 0.30f, 0.48f, 1f))
    private val materials = ArrayList<PhysicallyBasedMaterial>()
    private var sphere: MeshResource? = null
    private var knot: MeshResource? = null
    private var string: MeshResource? = null
    private var shard: MeshResource? = null
    private var white: PhysicallyBasedMaterial? = null
    private var clearance: ShapeResource? = null
    private var popSound: AudioResource? = null
    private var lastAttempt = 0L
    private var time = 0f
    private var generation = 0
    private var routePoints: List<Vector3> = emptyList()
    private val arrows=ArrayList<Entity>()
    private var arrowMesh: MeshResource?=null
    internal var enabledInSelfTest = false
    var searchSummary = "尚未放置气球"
        private set
    var lastPopAudioValid = false
        private set
    var lastPopAudioPosition: Vector3? = null
        private set

    fun initialize() { GameplayManager.planeRoot.addChild(root) }
    private fun enabled() = !HandState.testInput || enabledInSelfTest
    fun count(): Int = balloons.count { !it.popped }
    internal fun centers(): List<Vector3> = balloons.filter { !it.popped }.map { position(it) }
    internal fun origins(): List<Vector3> = balloons.map { it.origin }
    internal fun routeCenters(): List<Vector3> = balloons.filter { !it.popped && it.routeTarget }.map {position(it)}
    internal fun routeOrigins(): List<Vector3> = routePoints.toList()
    internal fun targetIds(): List<Long> = balloons.map { it.entity.id }
    internal fun effectCount(): Int = pops.size
    internal fun fragmentCount(): Int = pops.sumOf { it.pieces.size }
    internal fun purelyVisual(): Boolean = root.getChildren().all { entity ->
        entity.components[CollisionComponent::class.java] == null &&
            entity.components[ParticleComponent::class.java] == null && entity.getChildren().all {
            it.components[CollisionComponent::class.java] == null && it.components[ParticleComponent::class.java] == null
        }
    }

    private fun resources() {
        if (sphere != null) return
        sphere = BalloonGeometry.body()
        knot = BalloonGeometry.knot()
        string = BalloonGeometry.cord()
        shard = MeshResource.createBox(Vector3(0.025f, 0.035f, 0.003f), 0f).also { it.toGlobal() }
        colors.forEach { color -> materials.add(PhysicallyBasedMaterial.create().apply {
            setBaseColor(color)
            setMetallic(0f); setRoughness(0.16f); toGlobal()
        }) }
        white = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1f, 1f, 0.94f, 1f)); setMetallic(0f); setRoughness(0.35f); toGlobal()
        }
        popSound = AudioResource.load("balloon-pop", "asset://audio/balloon-pop.wav").also { it.toGlobal() }
    }

    /** Check the complete floating envelope, including corners and initial-overlap contacts. */
    internal fun placementClear(center: Vector3): Boolean {
        val owner = GameplayManager.planeRoot
        val scene = owner.scene ?: return false
        if (!MeshScanManager.snapshotReady || !GameState.roomReady) return false
        val extent = Vector3(0.19f, 0.49f, 0.19f)
        for (x in listOf(-1f, 0f, 1f)) for (z in listOf(-1f, 0f, 1f)) {
            if (!MeshScanManager.contains(center + Vector3(x * extent.x, -extent.y, z * extent.z), owner)) return false
        }
        val shape = clearance ?: ShapeResource.createBox(extent * 2f).also { clearance = it }
        return scene.convexCast(shape, center + Vector3(0f, 0.025f, 0f), Quat.identity(),
            Vector3(0f, -1f, 0f), 0.05f, CollisionCastHitMode.ALL,
            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), owner).results.none { MeshScanManager.isRoomMesh(it.entity) }
    }

    fun prepare(force: Boolean = false): Boolean {
        if (!enabled() || !GameState.roomReady || GameState.planeGrabbed) return false
        val plane = GameplayManager.getCurrentPlane() ?: return false
        if (plane.components[PaperPlaneComponent::class.java]?.isBeingHeld != true) return false
        // The complete room read must stay fixed before publishing targets, not only
        // after the first pinch. Ordinary mesh deltas otherwise clear them every frame.
        if (!MeshScanManager.freeze()) return false
        if (balloons.isNotEmpty() && !force) return true
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastAttempt < 1200L) return false
        lastAttempt = now
        clearTargets()
        val tx = plane.components[TransformComponent::class.java] ?: return false
        val owner = GameplayManager.planeRoot
        val forward = tx.quaternion.rotateVector(Vector3(0f, 0f, -1f))
        val flat = Vector3(forward.x, 0f, forward.z)
        val ahead = if (flat.length() > 0.01f) flat / flat.length() else Vector3(0f, 0f, -1f)
        val side = Vector3(-ahead.z, 0f, ahead.x)
        val viewer = GameplayManager.cameraAnchor?.let { owner.convertPositionFrom(Vector3.ZERO, it) } ?: tx.position
        var candidates = 0
        LandingChallenge.prepare()
        val release=tx.position+Vector3(0f,0.18f,0f)
        val route=LandingChallenge.airPosition?.let {goal ->
            RoomFlightPath.releaseOptions(tx.position,goal).map {start ->
                RoomFlightPath.route(start,goal).filter(::placementClear)
            }.firstOrNull {it.size>=3}
        }.orEmpty()
        if(route.size>=3 && route.zipWithNext().all {RoomFlightPath.clear(it.first,it.second)}) {
            routePoints=route
            route.forEachIndexed {i,point ->add(point,i%colors.size,true)}
            val arrow=arrowMesh ?: MeshResource.createCone(0.017f,0.08f).also {it.toGlobal();arrowMesh=it}
            route.zipWithNext().forEachIndexed {i,(start,end) ->
                val direction=(end-start)/(end-start).length()
                val axis=Vector3.cross(Vector3.UP,direction)
                val rotation=if(axis.length()>0.001f)Quat(axis/axis.length(),kotlin.math.acos(direction.y.coerceIn(-1f,1f))) else Quat.identity()
                arrows.add(ModelEntity(arrow,checkNotNull(white)).apply {
                    setName("RouteArrow_$i");root.addChild(this)
                    components[TransformComponent::class.java]?.apply {position=(start+end)*0.5f;quaternion=rotation}
                })
            }
            GameState.routeTargetCount=route.size
        }
        // Interleave near and far targets; do not pack all24 around the player's hands.
        for (bearing in listOf(0f, -0.42f, 0.42f, -0.85f, 0.85f, -1.25f, 1.25f,
                -1.8f, 1.8f, -2.4f, 2.4f, Math.PI.toFloat())) {
            for (distance in listOf(0.7f, 1.05f, 1.45f, 1.9f, 2.5f, 3.2f, 4f)) {
                for (rise in listOf(0.10f, 0.35f, 0.55f, -0.12f)) {
                    val center = tx.position + (ahead * cos(bearing) + side * sin(bearing)) * distance + Vector3(0f, rise, 0f)
                    candidates++
                    if ((center - viewer).length() < 0.75f || balloons.any { (center - it.origin).length() < 0.48f } ||
                        !placementClear(center)) continue
                    if(!RoomFlightPath.releaseOptions(tx.position,center).any {RoomFlightPath.clear(it,center,0.03f)})continue
                    val ray = center - viewer
                    val blocking = owner.scene?.rayCast(viewer, ray / ray.length(), ray.length(),
                        CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), owner)
                        ?.results?.any { MeshScanManager.isRoomMesh(it.entity) } != false
                    if (blocking) continue
                    add(center, (balloons.size + generation) % colors.size)
                    if (balloons.size == MAX_BALLOONS) break
                }
                if (balloons.size == MAX_BALLOONS) break
            }
            if (balloons.size == MAX_BALLOONS) break
        }
        searchSummary = "checked=$candidates placed=${balloons.size} route=${routePoints.size}; measured coverage and furniture clearance"
        updateDescription()
        return balloons.isNotEmpty()
    }

    private fun add(center: Vector3, color: Int, routeTarget: Boolean=false) {
        resources()
        val entity = Entity().apply { setName("FloatingBalloon_${balloons.size}"); root.addChild(this) }
        ModelEntity(checkNotNull(sphere), materials[color]).apply {
            setName("ColoredBalloon"); entity.addChild(this)
        }
        ModelEntity(checkNotNull(knot), materials[color]).apply {
            setName("BalloonKnot"); entity.addChild(this)
        }
        ModelEntity(checkNotNull(string), checkNotNull(white)).apply {
            setName("BalloonString"); entity.addChild(this)
        }
        val balloon = Balloon(entity, center, color, balloons.size * 1.7f,routeTarget)
        balloons.add(balloon)
        entity.components[TransformComponent::class.java]?.position = position(balloon)
    }

    private fun position(balloon: Balloon): Vector3 = balloon.origin +
        Vector3(0f, sin(time * 1.2f + balloon.phase) * BalloonContact.FLOAT_AMPLITUDE, 0f)

    /** Caller supplies only the actually traversed path, clipped before the first real mesh hit. */
    fun sweep(plane: Entity, noseStart: Vector3, noseEnd: Vector3) {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (!enabled() || plane !== GameplayManager.getCurrentPlane() || comp.isBeingHeld || comp.hasHitMesh ||
            !GameState.roomReady || (noseEnd - noseStart).length() < 0.000001f) return
        balloons.filter { !it.popped }.mapNotNull { balloon ->
            BalloonContact.fraction(noseStart, noseEnd, position(balloon))?.let { it to balloon }
        }.sortedBy { it.first }.forEach { (_, balloon) -> pop(balloon, comp) }
    }

    private fun pop(balloon: Balloon, plane: PaperPlaneComponent) {
        if (balloon.popped) return
        balloon.popped = true
        plane.balloonHitAge = 0f
        val center = position(balloon)
        setVisible(balloon, false)
        val increment = GameState.recordBalloonPop()
        if(balloon.routeTarget)GameState.currentRoutePops++
        BankShotChallenge.onTarget(false)
        GameState.status = "🎈 扎破 ${GameState.currentBalloonsPopped} 个 · +$increment 分"
        if (pops.size >= 6) removePop(pops.first())
        val entity = Entity().apply {
            setName("BalloonPop_${GameState.currentBalloonsPopped}"); root.addChild(this)
            components[TransformComponent::class.java]?.position = center
        }
        val directions = List(16) { i ->
            val angle = i * 2f * Math.PI.toFloat() / 16f
            Vector3(cos(angle) * 0.55f, sin(angle) * 0.50f + 0.18f, sin(angle * 2f) * 0.35f)
        }
        val pieces = List(directions.size) { i ->
            ModelEntity(checkNotNull(shard), materials[(balloon.color + i % 3) % colors.size]).apply {
                setName("BalloonConfetti_$i"); entity.addChild(this)
            }
        }
        val distance = GameplayManager.cameraAnchor?.let { (center - root.convertPositionFrom(Vector3.ZERO, it)).length() } ?: 1f
        // A balloon pop uses colored paper fragments, not the filled contact flash
        // intended for furniture. Keep the ring and flight path visible behind it.
        entity.components.set(ObjectAudioComponent(volume = 0.95f / (1f + distance * 0.05f),
            distanceAttenuationMode = DistanceAttenuationMode.FIXED, reverbVolume = 0.12f))
        val player = popSound?.let { entity.playAudio(it) }
        lastPopAudioValid = player?.valid == true
        lastPopAudioPosition = center
        pops.add(Pop(entity, pieces, directions, player))
        updateDescription()
    }

    fun update(dt: Float) {
        val elapsed = dt.coerceIn(0f, 0.05f)
        time += elapsed
        // Plane-local readiness can briefly change while moving through a coverage gap.
        // Only invalidating the actual room snapshot removes its world-space targets.
        if (!enabled() || !MeshScanManager.snapshotReady || !GameState.roomCalibrationConfirmed) {
            if (balloons.isNotEmpty()) clearTargets()
        } else {
            if (balloons.isEmpty()) prepare()
            balloons.filter { !it.popped }.forEach { balloon ->
                balloon.entity.components[TransformComponent::class.java]?.position = position(balloon)
            }
        }
        pops.toList().forEach { pop ->
            pop.age += elapsed
            pop.pieces.forEachIndexed { i, piece -> piece.components[TransformComponent::class.java]?.apply {
                position = pop.directions[i] * pop.age + Vector3(0f, -0.55f * pop.age * pop.age, 0f)
                quaternion = Quat(Vector3.UP, pop.age * (4f + i % 4))
                val shrink = (1f - ((pop.age - 0.35f) / 0.40f).coerceIn(0f, 1f))
                scaleVector = Vector3(shrink, shrink, shrink)
            } }
            if (pop.age >= 0.75f) removePop(pop)
        }
    }

    fun newRound() {
        // Keep the same room layout and live entities between throws. Refill popped
        // targets in place instead of destroying and rebuilding the whole scene.
        balloons.filter { it.popped }.forEach { it.popped = false; setVisible(it, true) }
        lastAttempt=0L;generation++
        GameState.currentRoutePops=0;GameState.routeTargetCount=routePoints.size
        updateDescription()
        BankShotChallenge.newRound()
    }
    private fun setVisible(balloon: Balloon, visible: Boolean) {
        balloon.entity.getChildren().forEach { it.components[ModelComponent::class.java]?.isVisible = visible }
    }
    fun clearTargets() {
        balloons.forEach { it.entity.destroy() }
        balloons.clear()
        arrows.forEach {it.destroy()};arrows.clear()
        routePoints=emptyList()
        updateDescription()
    }
    private fun updateDescription() {
        GameState.availableBalloons = count()
        root.components[AccessibilityComponent::class.java]?.value =
            "${count()} 个彩色气球，${routePoints.size} 颗串线指向金环；本轮 ${GameState.currentBalloonsPopped} 个，${GameState.currentBalloonScore} 分"
    }
    private fun removePop(pop: Pop) {
        pops.remove(pop); pop.player?.close(); pop.entity.destroy()
    }
    fun reset() {
        clearTargets(); pops.toList().forEach(::removePop)
        listOf(sphere, knot, string, shard).forEach { it?.close() }
        sphere = null; knot = null; string = null; shard = null
        materials.forEach { it.close() }; materials.clear(); white?.close(); white = null
        clearance?.close(); clearance = null; popSound?.close(); popSound = null
        arrowMesh?.close();arrowMesh=null
        lastAttempt = 0L; time = 0f; enabledInSelfTest = false
    }
}

class BalloonChallengeSystem : System() {
    override fun update(context: SceneUpdateContext) { BalloonChallenge.update(context.deltaTime) }
}
