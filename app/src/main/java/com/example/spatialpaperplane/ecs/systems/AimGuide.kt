package com.example.spatialpaperplane.ecs.systems

import android.os.SystemClock
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/** Curved glide/rebound preview while held; never launches or steers the actual plane. */
internal object AimGuide {
    val root=Entity().apply {setName("HeldTrajectoryPreview")}
    private val marks=ArrayList<Entity>()
    private val materials=ArrayList<PhysicallyBasedMaterial>()
    private var mesh: MeshResource?=null
    private var plan: TrajectoryPlanner.Plan?=null
    private var handVelocity: Vector3?=null
    private var handTime=0L
    private var lastUpdate=0L
    private var referenceSpeed=2.8f
    internal var enabledInSelfTest=false
    internal fun current()=plan
    internal fun count()=marks.count {it.components[ModelComponent::class.java]?.isVisible==true}
    fun initialize() {GameplayManager.planeRoot.addChild(root)}
    fun purelyVisual()=marks.all {it.components[CollisionComponent::class.java]==null}
    fun publishHandVelocity(velocity: Vector3,time: Long) {handVelocity=velocity;handTime=time}
    fun rememberRealThrow(speed: Float) {if(speed>=0.4f)referenceSpeed=speed.coerceIn(0.4f,12f)}

    internal var inputWasMeasured=false
        private set
    internal var inputSpeed=0f
        private set
    fun update(force: Boolean=false) {
        val plane=GameplayManager.getCurrentPlane()
        val comp=plane?.components?.get(PaperPlaneComponent::class.java)
        val tx=plane?.components?.get(TransformComponent::class.java)
        val now=SystemClock.elapsedRealtimeNanos();val frame=HandState.snapshot()
        val tracked=(frame.right!=null || frame.left!=null) && now-frame.timeNs in 0L..200_000_000L
        if(!GameState.planeGrabbed || !GameState.roomReady || comp?.isBeingHeld!=true || tx==null ||
            (HandState.testInput && !enabledInSelfTest) || (!tracked && !enabledInSelfTest)) {clear();return}
        if(!force && now-lastUpdate<150_000_000L)return
        lastUpdate=now
        val live=handVelocity?.takeIf {now-handTime in 0L..150_000_000L && it.length()>=0.6f}
        val launch=live ?: tx.quaternion.rotateVector(Vector3(0f,0f,-1f))*referenceSpeed
        inputWasMeasured=live!=null;inputSpeed=launch.length()
        val prediction=TrajectoryPlanner.predict(tx.position,tx.quaternion,launch,comp.planeType,GameState.glideBonus())
        plan=prediction
        if(prediction.points.size<2) {hide();GameState.aimHint="参考路线 · ${prediction.end}";return}
        if(marks.isEmpty()) {
            val line=mesh ?: MeshResource.createBox(Vector3(0.005f,0.005f,1f),0f).also {it.toGlobal();mesh=it}
            listOf(Color4(0.25f,1f,0.72f,0.6f),Color4(1f,0.77f,0.18f,0.6f),Color4(0.78f,0.48f,1f,0.6f)).forEach {color ->
                materials.add(PhysicallyBasedMaterial.create().apply {
                    setBaseColor(color);setEmissiveColor(Color4(0.05f,0.12f,0.08f,1f))
                    setMetallic(0f);setRoughness(1f);setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
                })
            }
            repeat(40) {i ->marks.add(ModelEntity(line,materials[0]).apply {setName("PlannedGlideSegment_$i");root.addChild(this)})}
        }
        val segments=prediction.points.zipWithNext()
        marks.forEachIndexed {i,mark ->
            val model=mark.components[ModelComponent::class.java] ?: return@forEachIndexed
            val segment=segments.getOrNull(i);model.isVisible=segment!=null
            if(segment!=null) {
                val delta=segment.second.position-segment.first.position;val length=delta.length()
                model.isVisible=length>0.001f
                if(length>0.001f)mark.components[TransformComponent::class.java]?.apply {
                    position=(segment.first.position+segment.second.position)*0.5f
                    quaternion=InteractionMarkerMesh.facing(delta/length)
                    scaleVector=Vector3(1f,1f,length*0.82f)
                }
                model.materials[0]=materials[segment.second.bounces.coerceAtMost(2)]
            }
        }
        val mode=if(live==null)"参考" else "实测"
        GameState.aimHint="$mode %.1f米 · ${prediction.bounces}反弹".format(prediction.distance)
        root.components[AccessibilityComponent::class.java]?.value=
            "${mode}前3秒滑翔路线，预计${prediction.bounces}次真实家具反弹、${prediction.balloons}个气球；松手后按真实力度飞行"
    }
    private fun hide() {marks.forEach {it.components[ModelComponent::class.java]?.isVisible=false}}
    private fun clear() {hide();plan=null;lastUpdate=0L;handVelocity=null;handTime=0L;GameState.aimHint=""
        root.components[AccessibilityComponent::class.java]?.value="捏住后预览滑翔与真实家具反弹路线"}
    fun reset() {clear();marks.forEach {it.destroy()};marks.clear();materials.forEach {it.close()};materials.clear()
        mesh?.close();mesh=null;TrajectoryPlanner.reset();enabledInSelfTest=false}
}
