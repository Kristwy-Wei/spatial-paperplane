package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** Warm folded-paper celebration around the frame; the central flight path stays clear. */
internal object AirRingFx {
    val root = Entity().apply { setName("GoldenRingSuccessFx") }
    private data class Burst(val entity: Entity, val waves: List<Entity>, val rays: List<Entity>,
        val material: PhysicallyBasedMaterial, val waveMaterial: PhysicallyBasedMaterial,
        val player: AudioPlayerController?, var age: Float = 0f)
    private val bursts = ArrayList<Burst>()
    private var ringMesh: MeshResource? = null
    private var rayMesh: MeshResource? = null
    private var sound: AudioResource? = null
    var lastAudioValid = false
        private set
    var lastAudioPosition: Vector3? = null
        private set
    fun count(): Int = bursts.size
    fun rayCount(): Int = bursts.sumOf { it.rays.size }
    fun waveCount(): Int = bursts.sumOf { it.waves.size }
    fun purelyVisual(): Boolean = bursts.all { burst -> burst.entity.components[CollisionComponent::class.java] == null &&
        burst.entity.getChildren().all { it.components[CollisionComponent::class.java] == null } }

    fun initialize() { GameplayManager.planeRoot.addChild(root) }
    fun prepareResources() {resources()}
    private fun resources() {
        if (ringMesh != null) return
        val positions = ArrayList<Vector3>(); val indices = ArrayList<Int>()
        repeat(64) { i ->
            val a=i*2f*Math.PI.toFloat()/64f;val b=(i+1)*2f*Math.PI.toFloat()/64f;val base=positions.size
            positions.addAll(listOf(Vector3(cos(a),sin(a),0f),Vector3(cos(b),sin(b),0f),
                Vector3(cos(a)*0.985f,sin(a)*0.985f,0f),Vector3(cos(b)*0.985f,sin(b)*0.985f,0f)))
            indices.addAll(listOf(base,base+2,base+1,base+1,base+2,base+3))
        }
        ringMesh=MeshResource.createWithMeshModel(MeshModel(positions,indices),
            BoundingBox(Vector3.ZERO,Vector3(1f,1f,0.01f)),"GoldenPassageWave").also { it.toGlobal() }
        val folds=listOf(Vector3(-0.014f,0f,0f),Vector3(0f,0.028f,0.006f),Vector3(0f,-0.028f,0.006f),
            Vector3(0.014f,0f,0f))
        val faces=listOf(0,2,1,1,2,3)
        val foldNormals=listOf(Vector3(-0.39f,0f,0.92f),Vector3(0f,0f,1f),Vector3(0f,0f,1f),Vector3(0.39f,0f,0.92f))
        rayMesh=MeshResource.createWithMeshModel(MeshModel(folds,faces,normals=foldNormals),
            BoundingBox(Vector3.ZERO,Vector3(0.015f,0.03f,0.01f)),"FoldedGoldPassageConfetti").also { it.toGlobal() }
        sound=AudioResource.load("gold-ring-success","asset://audio/gold-ring.wav").also { it.toGlobal() }
    }
    private fun material()=PhysicallyBasedMaterial.create().apply {
        setMetallic(0.25f);setRoughness(0.45f);setCullingMode(MaterialCullingMode.NONE)
        setBlendingMode(BlendingMode.TRANSPARENT)
        setBaseColor(Color4(1f,0.84f,0.48f,1f));setEmissiveColor(Color4(0.20f,0.12f,0.03f,1f))
    }
    private fun facing(normal: Vector3): Quat {
        val axis=Vector3.cross(Vector3(0f,0f,1f),normal)
        return if(axis.length()>0.0001f)Quat(axis/axis.length(),acos(normal.z.coerceIn(-1f,1f)))
            else if(normal.z<0f)Quat(Vector3.UP,Math.PI.toFloat()) else Quat.identity()
    }
    fun spawn(center: Vector3,normal: Vector3) {
        resources()
        if(bursts.size>=2)remove(bursts.first())
        val entity=Entity().apply {
            setName("WarmOrigamiPassageBurst");root.addChild(this)
            components[TransformComponent::class.java]?.apply {position=center;quaternion=facing(normal)}
        }
        val material=material();val waveMaterial=material()
        val waves=List(1) { i -> ModelEntity(checkNotNull(ringMesh),waveMaterial).apply {
            setName("GoldShockwave_$i");entity.addChild(this)
            components[TransformComponent::class.java]?.scaleVector=Vector3(0.38f,0.38f,0.38f)
        } }
        val rays=List(36) { i -> ModelEntity(checkNotNull(rayMesh),material).apply {
            setName("GoldenPaperFold_$i");entity.addChild(this)
        } }
        val distance=GameplayManager.cameraAnchor?.let {(center-root.convertPositionFrom(Vector3.ZERO,it)).length()} ?: 1f
        entity.components.set(ObjectAudioComponent(volume=1f/(1f+distance*0.06f),
            distanceAttenuationMode=DistanceAttenuationMode.FIXED,reverbVolume=0.18f))
        val player=sound?.let {entity.playAudio(it)}
        lastAudioValid=player?.valid==true;lastAudioPosition=center
        bursts.add(Burst(entity,waves,rays,material,waveMaterial,player))
        update(0f)
    }
    fun update(dt: Float) {
        bursts.toList().forEach { burst ->
            burst.age+=dt.coerceIn(0f,0.05f)
            val t=(burst.age/1.05f).coerceIn(0f,1f)
            burst.waves.forEachIndexed { i,wave ->wave.components[TransformComponent::class.java]?.apply {
                val phase=((burst.age-i*0.12f)/0.8f).coerceIn(0f,1f)
                val radius=0.40f+0.15f*(1f-(1f-phase)*(1f-phase))
                scaleVector=Vector3(radius,radius,radius);position=Vector3(0f,0f,-i*0.025f)
            } }
            burst.rays.forEachIndexed { i,ray ->ray.components[TransformComponent::class.java]?.apply {
                val angle=i*2f*Math.PI.toFloat()/burst.rays.size+t*0.65f
                val radius=0.40f+0.23f*t
                position=Vector3(cos(angle)*radius,sin(angle)*radius-0.08f*t*t,-0.15f*sin(t*Math.PI.toFloat()))
                quaternion=Quat(Vector3(0f,0f,1f),angle+3f*t)*Quat(Vector3(1f,0f,0f),0.5f*sin(i+t*4f))
                val shrink=(1f-((t-0.35f)/0.65f).coerceIn(0f,1f))
                scaleVector=Vector3(shrink,shrink,shrink)
            } }
            val alpha=(1f-((t-0.12f)/0.88f).coerceIn(0f,1f))
            burst.material.setBaseColor(Color4(1f,0.84f,0.48f,alpha))
            burst.material.setEmissiveColor(Color4(0.20f,0.12f,0.03f,alpha))
            burst.waveMaterial.setBaseColor(Color4(1f,0.86f,0.53f,alpha*0.7f))
            burst.waveMaterial.setEmissiveColor(Color4(0.42f,0.24f,0.06f,alpha))
            if(t>=1f)remove(burst)
        }
    }
    private fun remove(burst: Burst) {
        bursts.remove(burst);burst.player?.close();burst.entity.destroy()
        burst.material.close();burst.waveMaterial.close()
    }
    fun reset() {
        bursts.toList().forEach(::remove)
        ringMesh?.close();ringMesh=null;rayMesh?.close();rayMesh=null;sound?.close();sound=null
    }
}
