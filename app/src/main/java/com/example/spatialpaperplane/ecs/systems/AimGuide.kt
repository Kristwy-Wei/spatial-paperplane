package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** A sight along the held nose, not a predicted powered flight or automatic aim. */
internal object AimGuide {
    val root = Entity().apply { setName("HeldNoseAimGuide") }
    data class Sight(val start: Vector3, val end: Vector3, val hint: String)
    private var sight: Sight? = null
    private val marks = ArrayList<Entity>()
    private var bar: MeshResource? = null
    private var dot: MeshResource? = null
    private var material: PhysicallyBasedMaterial? = null
    internal var enabledInSelfTest = false
    internal fun current(): Sight? = sight
    fun count(): Int = marks.size
    fun initialize() { GameplayManager.planeRoot.addChild(root) }
    fun purelyVisual(): Boolean = marks.all { it.components[CollisionComponent::class.java] == null }

    internal fun trace(start: Vector3, direction: Vector3): Sight? {
        val owner = GameplayManager.planeRoot
        val scene = owner.scene ?: return null
        if (!MeshScanManager.snapshotReady || !MeshScanManager.contains(start, owner)) return null
        val length = direction.length()
        if (length < 0.001f) return null
        val forward = direction / length
        var reach = 2.5f
        var hint = "＋ 机头方向"
        val query = runCatching { scene.rayCast(start, forward, reach, CollisionCastHitMode.NEAREST,
            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), owner) }.getOrNull() ?: return null
        val hit = query.results.firstOrNull { MeshScanManager.isRoomMesh(it.entity) }
        if (hit != null) { reach = hit.distance.coerceIn(0f, reach); hint = "↗ 前方家具" }
        var covered = 0f
        for (i in 1..25) {
            val distance = reach * i / 25f
            if (!MeshScanManager.contains(start + forward * distance, owner)) break
            covered = distance
        }
        if (covered < reach - 0.01f) { reach = covered; hint = "＋ 扫描边界" }
        if (reach < 0.12f) return null
        var end = start + forward * reach
        BalloonChallenge.centers().mapNotNull { center ->
            BalloonContact.fraction(start, end, center)
        }.minOrNull()?.let { fraction -> reach *= fraction; end = start + forward * reach; hint = "🎈 对准气球" }
        LandingChallenge.airPosition?.let { center ->
            val normal = LandingChallenge.airNormal
            val denominator = Vector3.dot(forward, normal)
            if (kotlin.math.abs(denominator) > 0.001f) {
                val distance = Vector3.dot(center - start, normal) / denominator
                if (distance in 0.12f..reach && AirRingContact.crosses(start, end, center, normal, 0.38f)) {
                    end = start + forward * distance; hint = "◎ 对准金环"
                }
            }
        }
        return Sight(start, end, hint)
    }

    fun update() {
        val plane = GameplayManager.getCurrentPlane()
        val comp = plane?.components?.get(PaperPlaneComponent::class.java)
        val tx = plane?.components?.get(TransformComponent::class.java)
        val frame=HandState.snapshot()
        val tracked=(frame.right!=null || frame.left!=null) &&
            android.os.SystemClock.elapsedRealtimeNanos()-frame.timeNs in 0L..200_000_000L
        if (!GameState.planeGrabbed || !GameState.roomReady || comp?.isBeingHeld != true || tx == null ||
            (HandState.testInput && !enabledInSelfTest) || (!tracked && !enabledInSelfTest)) { clear(); return }
        val direction = tx.quaternion.rotateVector(Vector3(0f, 0f, -1f))
        val start = NoseContact.position(tx.position, tx.quaternion, comp.planeType) + direction * 0.025f
        sight = trace(start, direction)
        val current = sight ?: run { clear(); return }
        if (marks.isEmpty()) {
            val line = bar ?: MeshResource.createBox(Vector3(0.007f,0.065f,0.003f),0f).also { it.toGlobal(); bar=it }
            val point = dot ?: MeshResource.createBox(Vector3(0.006f,0.006f,0.012f),0f).also { it.toGlobal(); dot=it }
            val color = material ?: PhysicallyBasedMaterial.create().apply {
                setBaseColor(Color4(0.3f,1f,0.75f,0.75f));setEmissiveColor(Color4(0.06f,0.22f,0.14f,1f))
                setMetallic(0f);setRoughness(1f);setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
            }.also { material=it }
            repeat(8) { i -> marks.add(ModelEntity(if(i<2)line else point,color).apply {
                setName("AimMark_$i");root.addChild(this)
            }) }
        }
        val facing = GameplayManager.cameraAnchor?.let { camera ->
            val toward = GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)-current.end
            if(toward.length()>0.001f)InteractionMarkerMesh.facing(toward/toward.length()) else Quat.identity()
        } ?: Quat.identity()
        marks.forEachIndexed { i,mark -> mark.components[TransformComponent::class.java]?.apply {
            position = if(i<2)current.end else current.start+(current.end-current.start)*(i-1f)/7f
            quaternion = if(i==1)facing*Quat(Vector3(0f,0f,1f),Math.PI.toFloat()/2f) else facing
        } }
        GameState.aimHint=current.hint
        root.components[AccessibilityComponent::class.java]?.value=current.hint+"，仅指示手持机头方向，松手后自然飞行"
    }
    private fun clear() {
        marks.forEach {it.destroy()};marks.clear();sight=null;GameState.aimHint=""
        root.components[AccessibilityComponent::class.java]?.value="抓住飞机后显示机头方向"
    }
    fun reset() {clear();bar?.close();bar=null;dot?.close();dot=null;material?.close();material=null;enabledInSelfTest=false}
}
