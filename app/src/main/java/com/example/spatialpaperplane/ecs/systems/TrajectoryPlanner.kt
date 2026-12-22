package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt

/** Read-only three-second glide prediction using the live flight's force/contact rules. */
internal object TrajectoryPlanner {
    data class Point(val position: Vector3, val bounces: Int)
    data class Plan(val points: List<Point>, val distance: Float, val bounces: Int,
        val balloons: Int, val ring: Boolean, val end: String)
    private val shapes=HashMap<PlaneType,ShapeResource>()

    fun predict(start: Vector3, rotation: Quat, launch: Vector3, type: PlaneType, glideBonus: Float): Plan {
        val owner=GameplayManager.planeRoot
        val scene=owner.scene ?: return Plan(emptyList(),0f,0,0,false,"房间未就绪")
        if(!MeshScanManager.snapshotReady || !MeshScanManager.contains(start,owner))
            return Plan(emptyList(),0f,0,0,false,"扫描边界")
        var position=start;var pose=rotation;var velocity=launch
        var segmentPosition=start;var segmentNose=NoseContact.position(start,rotation,type)
        var bounces=0;var distance=0f;var segmentDistance=0f;var ring=false;var reboundAge=1f
        var lastNormal=Vector3.ZERO
        val noseForward=rotation.rotateVector(Vector3(0f,0f,-1f))
        val horizontal=Vector3(launch.x,0f,launch.z)
        val heading=if(horizontal.length()>0.2f)horizontal else Vector3(noseForward.x,0f,noseForward.z)
        val forward=if(heading.length()>0.001f)heading/heading.length() else Vector3(0f,0f,-1f)
        val points=arrayListOf(Point(segmentNose,0))
        val balloons=BalloonChallenge.centers();val popped=HashSet<Int>()
        val shape=shapes.getOrPut(type) {ShapeResource.createBox(NoseContact.size(type))}
        fun targets(a: Vector3,b: Vector3) {
            balloons.forEachIndexed {i,center -> if(BalloonContact.fraction(a,b,center)!=null)popped.add(i)}
            LandingChallenge.airPosition?.let {center ->
                if(AirRingContact.crosses(a,b,center,LandingChallenge.airNormal,0.38f))ring=true
            }
        }
        fun result(end: String)=Plan(points.toList(),distance,bounces,popped.size,ring,end)
        val dt=1f/90f
        repeat(270) {step ->
            val motion=dt*if(bounces>0)BouncePresentation.motionScale(reboundAge) else 1f
            reboundAge+=dt
            val previous=velocity
            velocity=GlideMotion.velocity(previous,type,glideBonus,motion,forward)
            val delta=(previous+velocity)*(0.5f*motion)
            val next=position+delta
            val outside=!MeshScanManager.contains(next,owner)
            val traveled=sqrt(delta.x*delta.x+delta.z*delta.z)
            distance+=traveled;segmentDistance+=traveled
            position=next;pose=GlideMotion.orientation(pose,velocity,dt)
            // Integrate at90Hz, sweep each short curved segment at10Hz. This is
            // a reference preview, not a replacement for live per-substep contacts.
            if(step%9!=8 && !outside)return@repeat
            val nose=NoseContact.position(position,pose,type)
            val path=nose-segmentNose;val length=path.length()
            if(length<0.00001f)return@repeat
            val hits=runCatching {scene.convexCast(shape,segmentNose,pose,path/length,length,
                CollisionCastHitMode.ALL,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),owner)}.getOrNull()
                ?: return result("碰撞数据暂不可用")
            val hit=hits.results.filter {MeshScanManager.isRoomMesh(it.entity) &&
                !(bounces>0 && reboundAge<BouncePresentation.DURATION && it.distance<=0.015f &&
                    Vector3.dot(it.normal,lastNormal)>0.8f)}.minByOrNull {it.distance}
            if(hit!=null) {
                val fraction=((hit.distance-0.005f).coerceIn(0f,length)/length)
                val contact=segmentNose+path*fraction
                position=segmentPosition+(position-segmentPosition)*fraction
                if(!MeshScanManager.contains(position,owner))return result("扫描边界")
                distance-=segmentDistance*(1f-fraction)
                targets(segmentNose,contact)
                points.add(Point(contact,bounces))
                val reflected=BounceMotion.reflect(velocity,hit.normal,bounces,0.5f) ?: return result("落地")
                bounces++;velocity=reflected.velocity;lastNormal=reflected.normal;reboundAge=0f
                val separated=position+reflected.normal*0.012f
                if(!MeshScanManager.contains(separated,owner))return result("扫描边界")
                position=separated
            } else {
                if(outside) {distance-=traveled;return result("扫描边界")}
                targets(segmentNose,nose);points.add(Point(nose,bounces))
            }
            segmentPosition=position;segmentNose=NoseContact.position(position,pose,type)
            segmentDistance=0f
        }
        return result("前3秒")
    }
    fun reset() {shapes.values.forEach {it.close()};shapes.clear()}
}
