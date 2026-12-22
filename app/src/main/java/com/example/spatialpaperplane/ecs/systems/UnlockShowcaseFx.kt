package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.sin
import kotlin.math.cos

/** One genuine unlock reveals the actual new airframe; it can never fly or score. */
internal object UnlockShowcaseFx {
    val root = Entity().apply { setName("AircraftUnlockShowcase") }
    private var model: Entity? = null
    private var sparkRoot: Entity? = null
    private var sparkMesh: MeshResource? = null
    private var sparkMaterial: PhysicallyBasedMaterial? = null
    private var sound: AudioResource? = null
    private var player: AudioPlayerController? = null
    private var seenRevision = 0
    private var age = 0f
    private var heading = Quat.identity()
    var shownType: PlaneType? = null
        private set
    var shows = 0
        private set
    var lastAudioValid = false
        private set

    fun initialize() {
        GameplayManager.planeRoot.addChild(root)
        seenRevision = GameState.unlockRevision
    }

    fun prepareResources() {
        if (sound == null) sound = AudioResource.load("aircraft-unlock","asset://audio/unlock.wav").also { it.toGlobal() }
        if (sparkMesh == null) sparkMesh = MeshResource.createWithMeshModel(
            MeshModel(listOf(Vector3(-1f,0f,0f),Vector3(1f,0f,0f),Vector3(0f,1f,0f)),listOf(0,1,2)),
            BoundingBox(Vector3.ZERO,Vector3(1f,1f,0.01f)),"UnlockGoldSpark").also { it.toGlobal() }
        if (sparkMaterial == null) sparkMaterial = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1f,0.78f,0.24f,1f)); setEmissiveColor(Color4(0.7f,0.36f,0.04f,1f))
            setMetallic(0f); setRoughness(1f); setCullingMode(MaterialCullingMode.NONE); toGlobal()
        }
    }

    fun showIfNew() {
        if (GameState.unlockRevision == seenRevision) return
        seenRevision = GameState.unlockRevision
        val type = GameState.lastUnlockedPlane ?: return
        val camera = GameplayManager.cameraAnchor ?: return
        clear()
        prepareResources()
        val owner = GameplayManager.planeRoot
        heading = owner.convertRotationFrom(Quat.identity(),camera)
        root.components[TransformComponent::class.java]?.apply {
            position = owner.convertPositionFrom(Vector3(0f,-0.08f,-0.85f),camera)
            quaternion = heading
        }
        model = Entity().apply {
            setName("Unlocked_${type.name}"); root.addChild(this)
            GeneratedPlaneModels.attachTo(this,type)
        }
        sparkRoot = Entity().apply {
            setName("UnlockGoldSparks"); root.addChild(this)
            repeat(18) { i -> addChild(ModelEntity(checkNotNull(sparkMesh),checkNotNull(sparkMaterial)).apply {
                setName("UnlockSpark_$i")
            }) }
        }
        root.components.set(ObjectAudioComponent(volume=0.65f,distanceAttenuationMode=DistanceAttenuationMode.FIXED))
        player = root.playAudio(checkNotNull(sound))
        lastAudioValid = player?.valid == true
        shownType = type; shows++; age = 0f
        GameState.unlockShowcaseActive = true
        root.components[AccessibilityComponent::class.java]?.value = "已解锁${type.displayName}，正在展开旋转展示"
        update(0f)
    }

    fun update(dt: Float) {
        val airframe = model ?: return
        if (GameState.planeGrabbed || !GameState.roomReady) { clear(); return }
        age += dt.coerceIn(0f,0.05f)
        if (age >= 3.2f) { clear(); return }
        val reveal = (age/0.65f).coerceIn(0f,1f)
        val ease = reveal*reveal*(3f-2f*reveal)
        val leave = ((age-2.8f)/0.4f).coerceIn(0f,1f)
        airframe.components[TransformComponent::class.java]?.apply {
            position = Vector3(0f,-0.10f*(1f-ease)+sin(age*2f)*0.012f,0f)
            quaternion = Quat(Vector3.UP,((age-0.5f)/2.25f).coerceIn(0f,1f)*2f*Math.PI.toFloat()) *
                Quat(Vector3(1f,0f,0f),-0.16f)
            val scale = 0.60f*(0.25f+0.75f*ease)*(1f-leave)
            scaleVector = Vector3(scale,scale,scale)
        }
        airframe.getChildren().forEach { wing ->
            val sign = when(wing.getName()) { "PaperWingLeft" -> -1f; "PaperWingRight" -> 1f; else -> return@forEach }
            wing.components[TransformComponent::class.java]?.quaternion = Quat(Vector3(0f,0f,1f),sign*1.22f*(1f-ease))
        }
        sparkRoot?.getChildren()?.forEachIndexed { i,spark ->
            val a = i*2f*Math.PI.toFloat()/18f+age*0.5f
            val pulse = (1f-age/1.1f).coerceIn(0f,1f)
            spark.components[TransformComponent::class.java]?.apply {
                position = Vector3(cos(a)*(0.12f+age*0.14f),sin(a)*(0.07f+age*0.09f),0.04f)
                quaternion = Quat(Vector3(0f,0f,1f),a)
                scaleVector = Vector3(0.012f*pulse,0.022f*pulse,0.012f*pulse)
            }
        }
        if (age >= 1.25f) { player?.close(); player = null }
    }

    fun activeModel(): Entity? = model
    fun purelyVisual(): Boolean {
        fun pure(entity: Entity): Boolean = entity.components[CollisionComponent::class.java] == null &&
            entity.components[RigidBodyComponent::class.java] == null &&
            entity.components[com.example.spatialpaperplane.ecs.components.PaperPlaneComponent::class.java] == null &&
            entity.getChildren().all(::pure)
        return pure(root)
    }
    fun clear() {
        model?.destroy(); model = null; sparkRoot?.destroy(); sparkRoot = null
        player?.close(); player = null; GameState.unlockShowcaseActive = false
        root.components[AccessibilityComponent::class.java]?.value = "新飞机解锁后展示"
    }
    fun reset() {
        clear(); seenRevision = GameState.unlockRevision
        sound?.close(); sound = null; sparkMesh?.close(); sparkMesh = null
        sparkMaterial?.close(); sparkMaterial = null
    }
}
