package com.example.spatialpaperplane.ecs.systems

import android.os.SystemClock
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint

/** A cue for an approaching tracked hand; never an automatic catch or flight force. */
internal object CatchCueFx {
    private val root=Entity().apply {setName("NearHandCatchCue")}
    private var marker: Entity?=null
    private var mesh: MeshResource?=null
    private var material: PhysicallyBasedMaterial?=null
    private var sound: AudioResource?=null
    private var player: AudioPlayerController?=null
    private var audioAge=0f
    private var lastSound=0L
    internal var enabledInSelfTest=false
    var lastAudioValid=false
        private set
    var activationRevision=0
        private set
    fun initialize() {GameplayManager.planeRoot.addChild(root)}
    fun prepareResources() {
        if(mesh==null)mesh=InteractionMarkerMesh.create("CatchReadyHalo")
        if(material==null)material=PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.65f,1f,0.82f,0.85f));setEmissiveColor(Color4(0.18f,0.55f,0.35f,0.85f))
            setMetallic(0f);setRoughness(0.8f);setCullingMode(MaterialCullingMode.NONE)
            setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
        }
        if(sound==null)sound=AudioResource.load("catch-ready","asset://audio/catch-ready.wav").also {it.toGlobal()}
    }
    fun count(): Int=if(marker!=null)1 else 0
    fun purelyVisual(): Boolean=marker?.components?.get(CollisionComponent::class.java)==null
    fun approaching(position: Vector3,velocity: Vector3,hand: Vector3): Boolean {
        val delta=hand-position;val distance=delta.length()
        val speed2=Vector3.dot(velocity,velocity)
        if(distance !in 0.07f..0.65f || speed2<0.04f || Vector3.dot(velocity,delta)<=0.04f)return false
        val closest=delta-velocity*(Vector3.dot(velocity,delta)/speed2)
        return closest.length()<=0.14f
    }
    fun update(dt: Float) {
        audioAge+=dt.coerceIn(0f,0.05f)
        if(audioAge>=0.45f) {player?.close();player=null}
        val plane=GameplayManager.getCurrentPlane()
        val tx=plane?.components?.get(TransformComponent::class.java)
        val comp=plane?.components?.get(PaperPlaneComponent::class.java)
        val frame=HandState.snapshot();val age=SystemClock.elapsedRealtimeNanos()-frame.timeNs
        val eligible=tx!=null && comp!=null && !comp.isBeingHeld && !comp.hasHitMesh && GameState.roomReady &&
            (!HandState.testInput || enabledInSelfTest) && age in 0L..150_000_000L && listOfNotNull(frame.right,frame.left).any {hand ->
                if(HandState.pinchValue(hand)==null)return@any false
                val tip=(hand.joint(HandJoint.Index.THUMB_TIP).position+hand.joint(HandJoint.Index.INDEX_TIP).position)*0.5f
                approaching(tx.position,comp.velocity,GameplayManager.planeRoot.convertPositionFrom(tip,null))
            }
        GameState.catchCueActive=eligible
        if(!eligible) {marker?.destroy();marker=null;return}
        val position=checkNotNull(tx).position
        root.components[TransformComponent::class.java]?.apply {
            this.position=position
            GameplayManager.cameraAnchor?.let {camera ->
                val normal=GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)-position
                if(normal.length()>0.01f)quaternion=InteractionMarkerMesh.facing(normal/normal.length())
            }
        }
        if(marker==null) {
            prepareResources()
            val ring=mesh ?: InteractionMarkerMesh.create("CatchReadyHalo").also {mesh=it}
            val color=material ?: PhysicallyBasedMaterial.create().apply {
                setBaseColor(Color4(0.65f,1f,0.82f,0.85f));setEmissiveColor(Color4(0.18f,0.55f,0.35f,0.85f))
                setMetallic(0f);setRoughness(0.8f);setCullingMode(MaterialCullingMode.NONE)
                setBlendingMode(BlendingMode.TRANSPARENT);toGlobal()
            }.also {material=it}
            marker=ModelEntity(ring,color).apply {root.addChild(this);setName("ActivePinchCatchCue")
                components[TransformComponent::class.java]?.scaleVector=Vector3(0.15f,0.15f,0.15f)}
            activationRevision++
            val now=SystemClock.elapsedRealtime()
            if(now-lastSound>1200L) {
                lastSound=now
                val audio=sound ?: AudioResource.load("catch-ready","asset://audio/catch-ready.wav").also {it.toGlobal();sound=it}
                root.components.set(ObjectAudioComponent(volume=0.5f,distanceAttenuationMode=DistanceAttenuationMode.FIXED))
                player?.close();player=root.playAudio(audio);lastAudioValid=player?.valid==true;audioAge=0f
            }
        }
    }
    fun reset() {
        marker?.destroy();marker=null;player?.close();player=null
        mesh?.close();mesh=null;material?.close();material=null;sound?.close();sound=null
        GameState.catchCueActive=false;enabledInSelfTest=false
    }
}
