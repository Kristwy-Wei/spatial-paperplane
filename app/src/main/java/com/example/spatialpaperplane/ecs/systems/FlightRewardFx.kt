package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** A bounded, visual-only coin trail from the scored flight to the existing HUD. */
internal object FlightRewardFx {
    private data class Reward(val parent: Entity, val start: Vector3, val coins: List<Entity>,
        val material: PhysicallyBasedMaterial, var age: Float = 0f)
    private val rewards = ArrayList<Reward>()
    private var mesh: MeshResource? = null
    fun count(): Int = rewards.sumOf { it.coins.size }
    fun purelyVisual(): Boolean = rewards.all { r -> r.coins.all { it.components[CollisionComponent::class.java] == null } }

    private fun coinMesh(): MeshResource = mesh ?: run {
        val vertices = arrayListOf(Vector3.ZERO)
        repeat(24) { i ->
            val a = i * 2f * Math.PI.toFloat() / 24f
            vertices.add(Vector3(cos(a), sin(a), 0f))
        }
        val indices = ArrayList<Int>()
        repeat(24) { indices.addAll(listOf(0, it + 1, (it + 1) % 24 + 1)) }
        MeshResource.createWithMeshModel(MeshModel(vertices, indices),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 0.01f)), "RewardCoin").also { it.toGlobal(); mesh = it }
    }

    fun spawn(root: Entity, position: Vector3, earned: Int) {
        if (earned <= 0) return
        // A repeat settlement cannot grow unbounded visuals even during a short regression.
        if (rewards.size >= 2) remove(rewards.first())
        val parent = Entity().apply { setName("FlightCoinReward"); root.addChild(this) }
        val material = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1f, 0.76f, 0.12f, 1f))
            setEmissiveColor(Color4(0.7f, 0.38f, 0.02f, 1f))
            setMetallic(0f); setRoughness(1f); setCullingMode(MaterialCullingMode.NONE)
            setBlendingMode(BlendingMode.TRANSPARENT)
        }
        val coins = List(earned.coerceIn(3, 8)) { i ->
            ModelEntity(coinMesh(), material).apply {
                setName("RewardCoin_$i"); parent.addChild(this)
                components[TransformComponent::class.java]?.apply {
                    this.position = position
                    scaleVector = Vector3(0.026f, 0.026f, 0.026f)
                }
            }
        }
        rewards.add(Reward(parent, position, coins, material))
    }

    fun update(dt: Float) {
        val camera = GameplayManager.cameraAnchor ?: return
        rewards.toList().forEach { r ->
            r.age += dt.coerceIn(0f, 0.05f)
            val owner = r.parent.getParent() ?: return@forEach
            val target = owner.convertPositionFrom(Vector3(0.11f, 0.36f, -1.2f), camera)
            val rotation = owner.convertRotationFrom(Quat.identity(), camera)
            r.coins.forEachIndexed { i, coin ->
                val t = ((r.age - i * 0.035f) / 0.85f).coerceIn(0f, 1f)
                val collect = ((t - 0.22f) / 0.78f).coerceIn(0f, 1f)
                val ease = collect * collect * (3f - 2f * collect)
                val a = i * 2f * Math.PI.toFloat() / r.coins.size
                val spread = Vector3(cos(a) * 0.14f, 0.10f + sin(a) * 0.08f, 0f)
                val arc = Vector3(0f, sin(collect * Math.PI.toFloat()) * 0.2f, 0f)
                coin.components[TransformComponent::class.java]?.apply {
                    position = r.start * (1f - ease) + target * ease + rotation.rotateVector(spread) * (1f - ease) + arc
                    quaternion = rotation * Quat(Vector3.UP, t * 8f)
                    val cameraPosition = owner.convertPositionFrom(Vector3.ZERO, camera)
                    val radius = minOf(0.026f * (1f - collect * 0.7f), (position - cameraPosition).length() * 0.014f)
                    scaleVector = Vector3(radius, radius, radius)
                }
            }
            val alpha = (1f - ((r.age - 0.95f) / 0.22f).coerceIn(0f, 1f))
            r.material.setBaseColor(Color4(1f, 0.76f, 0.12f, alpha))
            if (r.age >= 1.25f) remove(r)
        }
    }

    private fun remove(r: Reward) {
        rewards.remove(r)
        r.parent.destroy(); r.material.close()
    }

    fun reset() {
        rewards.toList().forEach(::remove)
        mesh?.close(); mesh = null
    }
}

class FlightFeedbackSystem : System() {
    private data class Part(val entity: Entity, val position: Vector3, val scale: Vector3)
    private var visualPlane: Entity? = null
    private var parts: List<Part> = emptyList()
    private var magnification = 1f

    override fun update(context: SceneUpdateContext) {
        FlightRewardFx.update(context.deltaTime)
        UnlockShowcaseFx.update(context.deltaTime)
        AirRingFx.update(context.deltaTime)
        BankShotChallenge.update(context.deltaTime)
        CatchCueFx.update(context.deltaTime)
        AimGuide.update()
        FlightPathFx.update(context.deltaTime)
        val plane = GameplayManager.getCurrentPlane() ?: return
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        PaperPlaneFactory.updateWings(plane, !comp.hasHitMesh && (GameState.planeGrabbed || !comp.isBeingHeld), context.deltaTime)
        if(visualPlane !== plane) {
            visualPlane = plane; magnification = 1f
            parts = plane.getChildren().mapNotNull { child ->
                child.components[TransformComponent::class.java]?.let { Part(child,it.position,it.scaleVector) }
            }
        }
        val camera = GameplayManager.cameraAnchor ?: return
        val tx = plane.components[TransformComponent::class.java] ?: return
        val distance = (tx.position - GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)).length()
        val target = if(comp.isBeingHeld) 1f else AircraftVisibility.scale(distance)
        magnification = if(comp.isBeingHeld) 1f else magnification + (target - magnification) *
            (1f - kotlin.math.exp(-6f * context.deltaTime.coerceIn(0f,0.05f)))
        parts.forEach { part -> part.entity.components[TransformComponent::class.java]?.apply {
            position = part.position * magnification; scaleVector = part.scale * magnification
        } }
    }
}
