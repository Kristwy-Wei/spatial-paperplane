package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/** Thin world-space segments from actual motion; no default white particle sprites. */
internal object FlightPathFx {
    private val root=Entity().apply {setName("MeasuredFlightTrail")}
    private data class Segment(val entity: Entity,val length: Float,var age: Float=0f)
    private val segments=ArrayList<Segment>()
    private var mesh: MeshResource?=null
    private var material: PhysicallyBasedMaterial?=null
    private var plane: Entity?=null
    private var previous: Vector3?=null
    private var elapsed=0f
    fun initialize() {GameplayManager.planeRoot.addChild(root)}
    fun update(dt: Float) {
        val delta=dt.coerceIn(0f,0.05f)
        segments.toList().forEach {segment ->
            segment.age+=delta
            segment.entity.components[TransformComponent::class.java]?.scaleVector=Vector3(1f-segment.age,1f-segment.age,segment.length)
            if(segment.age>=0.65f) {segment.entity.destroy();segments.remove(segment)}
        }
        val current=GameplayManager.getCurrentPlane()
        if(current!==plane) {segments.forEach {it.entity.destroy()};segments.clear();previous=null;plane=current}
        val comp=current?.components?.get(PaperPlaneComponent::class.java)
        val tx=current?.components?.get(TransformComponent::class.java)
        if(comp==null || tx==null || comp.isBeingHeld || comp.hasHitMesh) {previous=null;return}
        elapsed+=delta
        if(elapsed<0.045f)return
        elapsed=0f
        val position=tx.position+tx.quaternion.rotateVector(Vector3(0f,0f,0.12f))
        val start=previous;previous=position
        if(start==null || (position-start).length()<0.012f || (position-start).length()>0.45f)return
        val line=mesh ?: MeshResource.createBox(Vector3(0.004f,0.004f,1f),0f).also {it.toGlobal();mesh=it}
        val color=material ?: PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.25f,0.95f,0.65f,0.45f));setMetallic(0f);setRoughness(1f)
            setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
        }.also {material=it}
        if(segments.size>=16) {segments.removeAt(0).entity.destroy()}
        val direction=position-start;val length=direction.length()
        val entity=ModelEntity(line,color).apply {setName("FlightPathSegment");root.addChild(this)
            components[TransformComponent::class.java]?.apply {
                this.position=(start+position)*0.5f
                quaternion=InteractionMarkerMesh.facing(direction/length)
                scaleVector=Vector3(1f,1f,length)
            }}
        segments.add(Segment(entity,length))
    }
    fun reset() {segments.forEach {it.entity.destroy()};segments.clear();previous=null;plane=null;elapsed=0f
        mesh?.close();mesh=null;material?.close();material=null}
}
