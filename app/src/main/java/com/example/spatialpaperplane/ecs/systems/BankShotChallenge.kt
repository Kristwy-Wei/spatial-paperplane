package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** A marked, actually measured wall/edge with a clear reflected path toward the goal. */
object BankShotChallenge {
    val root=Entity().apply {setName("MeasuredBankShotChallenge")}
    data class Target(val position: Vector3,val normal: Vector3,val meshId: Long,val incoming: Vector3,val exit: Vector3)
    var target: Target?=null
        private set
    var armed=false
        private set
    internal var enabledInSelfTest=false
    private var marker: Entity?=null
    private var mesh: MeshResource?=null
    private var material: PhysicallyBasedMaterial?=null
    private var attempt=0f
    private var searched=false
    fun initialize() {GameplayManager.planeRoot.addChild(root)}
    internal fun reflected(direction: Vector3,normal: Vector3)=direction-normal*(2f*Vector3.dot(direction,normal))

    fun prepare(force: Boolean=false): Boolean {
        if((HandState.testInput && !enabledInSelfTest)||!GameState.roomReady||GameState.planeGrabbed)return false
        if(target!=null && !force)return true
        val owner=GameplayManager.planeRoot;val scene=owner.scene ?: return false
        val plane=GameplayManager.getCurrentPlane() ?: return false
        val from=plane.components[TransformComponent::class.java]?.position?.plus(Vector3(0f,0.18f,0f)) ?: return false
        val goals=BalloonChallenge.centers()+listOfNotNull(LandingChallenge.airPosition)
        val goal=goals.lastOrNull() ?: return false
        val flat=Vector3(goal.x-from.x,0f,goal.z-from.z)
        if(flat.length()<0.2f)return false
        searched=true
        val ahead=flat/flat.length();val side=Vector3(-ahead.z,0f,ahead.x)
        for(angle in listOf(-0.55f,0.55f,-0.95f,0.95f,-1.35f,1.35f,-1.8f,1.8f,-2.3f,2.3f,0f,Math.PI.toFloat())) {
            val incoming=ahead*cos(angle)+side*sin(angle)
            val hit=scene.rayCast(from,incoming,4.8f,CollisionCastHitMode.NEAREST,
                CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),owner).results.firstOrNull() ?: continue
            if(!MeshScanManager.isRoomMesh(hit.entity)||hit.distance<0.35f||hit.normal.length()<0.01f||kotlin.math.abs(hit.normal.y)>0.5f)continue
            val normal=hit.normal/hit.normal.length()
            for(exit in goals) {
            val outgoing=exit-hit.position
            if(outgoing.length()<0.4f||Vector3.dot(outgoing,normal)<0.08f||
                Vector3.dot(reflected(incoming,normal),outgoing/outgoing.length())<0.45f)continue
            if(!RoomFlightPath.clear(from,hit.position-incoming*0.18f,0.04f)||
                !RoomFlightPath.clear(hit.position+normal*0.14f,exit,0.04f))continue
            target=Target(hit.position,normal,hit.entity.id,incoming,exit)
            showMarker(hit.position,normal)
            description("标记真实家具表面，反弹后扎气球奖励6金币，反弹后穿环奖励10金币")
            return true
            }
        }
        description("当前房间没有清晰的反弹进场路线")
        return false
    }
    private fun showMarker(position: Vector3,normal: Vector3) {
        marker?.destroy()
        val ring=mesh ?: InteractionMarkerMesh.create("BankShotMarker").also {mesh=it}
        val color=material ?: PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1f,0.76f,0.22f,0.85f));setEmissiveColor(Color4(0.35f,0.20f,0.03f,0.85f))
            setMetallic(0f);setRoughness(0.8f);setCullingMode(MaterialCullingMode.NONE)
            setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
        }.also {material=it}
        root.components[TransformComponent::class.java]?.apply {this.position=position+normal*0.02f;quaternion=InteractionMarkerMesh.facing(normal)}
        marker=ModelEntity(ring,color).apply {
            setName("ActualFurnitureBankMarker");root.addChild(this)
            components[TransformComponent::class.java]?.scaleVector=Vector3(0.15f,0.15f,0.15f)
        }
    }
    fun observeBounce(position: Vector3,normal: Vector3,meshId: Long?) {
        val selected=target ?: return
        val distance=(position-selected.position).length()
        val alignment=Vector3.dot(normal,selected.normal)
        if((HandState.testInput && !enabledInSelfTest)||meshId==null||
            (meshId!=selected.meshId && (distance>0.10f || alignment<0.9f))||
            (position-selected.position).length()>0.28f||Vector3.dot(normal,selected.normal)<0.75f)return
        armed=true
        description("已命中标记家具，继续扎气球或穿过金环")
    }
    fun onTarget(gold: Boolean) {
        if(!armed || (HandState.testInput && !enabledInSelfTest))return
        val bonus=if(gold)10 else 6
        if(bonus<=GameState.bankShotBonus)return
        GameState.bankShotBonus=bonus;GameState.bankShotRevision++
        description("反弹挑战成功，本轮结算额外${bonus}金币")
    }
    fun beginFlight() {armed=false;GameState.bankShotBonus=0}
    fun newRound() {target=null;armed=false;GameState.bankShotBonus=0;marker?.destroy();marker=null;attempt=0f;searched=false}
    fun update(dt: Float) {
        if(!GameState.roomReady)return
        attempt+=dt.coerceIn(0f,0.05f)
        val idle=GameplayManager.getCurrentPlane()?.components?.get(com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java)?.isBeingHeld==true
        if(idle && !GameState.planeGrabbed && target==null && !searched && attempt>=1.5f) {attempt=0f;prepare()}
    }
    private fun description(value: String) {root.components[AccessibilityComponent::class.java]?.value=value}
    fun reset() {newRound();mesh?.close();mesh=null;material?.close();material=null;enabledInSelfTest=false}
}

internal object InteractionMarkerMesh {
    fun create(name: String): MeshResource {
        val positions=ArrayList<Vector3>();val indices=ArrayList<Int>()
        repeat(40) {i ->
            val a=i*2f*Math.PI.toFloat()/40;val b=(i+1)*2f*Math.PI.toFloat()/40;val base=positions.size
            positions.addAll(listOf(Vector3(cos(a),sin(a),0f),Vector3(cos(b),sin(b),0f),
                Vector3(cos(a)*0.88f,sin(a)*0.88f,0f),Vector3(cos(b)*0.88f,sin(b)*0.88f,0f)))
            indices.addAll(listOf(base,base+2,base+1,base+1,base+2,base+3))
        }
        return MeshResource.createWithMeshModel(MeshModel(positions,indices),BoundingBox(Vector3.ZERO,Vector3(1f,1f,0.01f)),name)
            .also {it.toGlobal()}
    }
    fun facing(normal: Vector3): Quat {
        val axis=Vector3.cross(Vector3(0f,0f,1f),normal)
        return if(axis.length()>0.0001f)Quat(axis/axis.length(),acos(normal.z.coerceIn(-1f,1f)))
            else if(normal.z<0f)Quat(Vector3.UP,Math.PI.toFloat()) else Quat.identity()
    }
}
