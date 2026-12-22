package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.ceil

/** Measured geometric flight corridors; this does not alter launch or glide physics. */
internal object RoomFlightPath {
    fun releaseOptions(origin: Vector3,goal: Vector3): List<Vector3> {
        val flat=Vector3(goal.x-origin.x,0f,goal.z-origin.z)
        val ahead=if(flat.length()>0.01f)flat/flat.length() else Vector3(0f,0f,-1f)
        val side=Vector3(-ahead.z,0f,ahead.x)
        return listOf(origin+Vector3(0f,0.18f,0f),origin+Vector3(0f,0.35f,0f),
            origin+side*0.22f+Vector3(0f,0.18f,0f),origin-side*0.22f+Vector3(0f,0.18f,0f))
    }
    fun clear(start: Vector3,end: Vector3,radius: Float=0.08f): Boolean {
        val owner=GameplayManager.planeRoot
        val scene=owner.scene ?: return false
        val delta=end-start;val distance=delta.length()
        if(distance<0.001f)return MeshScanManager.contains(start,owner)
        val samples=ceil(distance/0.08f).toInt().coerceAtLeast(1)
        if(!(0..samples).all {MeshScanManager.contains(start+delta*(it.toFloat()/samples),owner)})return false
        val shape=ShapeResource.createBox(Vector3(radius*2,radius*2,radius*2))
        return try {scene.convexCast(shape,start,Quat.identity(),delta/distance,distance,
            CollisionCastHitMode.ALL,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),owner).results.none {
                MeshScanManager.isRoomMesh(it.entity)
            }} finally {shape.close()}
    }

    fun route(start: Vector3,end: Vector3): List<Vector3> {
        val delta=end-start;val length=delta.length()
        if(length<1.4f || !clear(start,end))return emptyList()
        val count=(((length-0.95f)/0.36f).toInt()+1).coerceIn(3,7)
        return List(count) {i ->
            val distance=0.55f+(length-0.95f)*i/(count-1)
            start+delta*(distance/length)
        }
    }
}
