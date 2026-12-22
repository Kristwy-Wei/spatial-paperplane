package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import kotlin.math.cos
import kotlin.math.sin

/** Contact-bound flash and expanding ring. These visuals never participate in physics. */
internal object CollisionFlash {
    private data class Flash(val parent: Entity, val star: Entity, val ring: Entity,
        val starMaterial: PhysicallyBasedMaterial, val ringMaterial: PhysicallyBasedMaterial,
        val radius: Float, val combo: Int, val fragments: List<Entity>,
        val directions: List<Vector3>, var age: Float = 0f)
    private val flashes = LinkedHashMap<Entity, Flash>()
    private var starMesh: MeshResource? = null
    private var ringMesh: MeshResource? = null
    private var fragmentMesh: MeshResource? = null

    fun count(): Int = flashes.size
    fun fragmentCount(): Int = flashes.values.sumOf { it.fragments.size }
    fun purelyVisual(): Boolean = flashes.values.all { f ->
        (listOf(f.star, f.ring) + f.fragments).all { it.components[CollisionComponent::class.java] == null }
    }

    private fun mesh(ring: Boolean): MeshResource {
        val cached = if (ring) ringMesh else starMesh
        if (cached != null) return cached
        val vertices = ArrayList<Vector3>()
        val indices = ArrayList<Int>()
        val segments = if (ring) 48 else 24
        repeat(segments) { i ->
            val a = i * 2f * Math.PI.toFloat() / segments
            val b = (i + 1) * 2f * Math.PI.toFloat() / segments
            val offset = vertices.size
            if (ring) {
                vertices.addAll(listOf(Vector3(cos(a), sin(a), 0f), Vector3(cos(b), sin(b), 0f),
                    Vector3(cos(a) * 0.84f, sin(a) * 0.84f, 0f), Vector3(cos(b) * 0.84f, sin(b) * 0.84f, 0f)))
                indices.addAll(listOf(offset, offset + 2, offset + 1, offset + 1, offset + 2, offset + 3))
            } else {
                val ra = if (i % 2 == 0) 1f else 0.42f
                val rb = if (i % 2 == 0) 0.42f else 1f
                vertices.addAll(listOf(Vector3.ZERO, Vector3(cos(a) * ra, sin(a) * ra, 0f),
                    Vector3(cos(b) * rb, sin(b) * rb, 0f)))
                indices.addAll(listOf(offset, offset + 1, offset + 2))
            }
        }
        return MeshResource.createWithMeshModel(MeshModel(vertices, indices),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 0.01f)), if (ring) "ImpactRing" else "ImpactStar").also {
            it.toGlobal()
            if (ring) ringMesh = it else starMesh = it
        }
    }

    private fun material(): PhysicallyBasedMaterial = PhysicallyBasedMaterial.create().apply {
        setBlendingMode(BlendingMode.TRANSPARENT)
        setCullingMode(MaterialCullingMode.NONE)
        setMetallic(0f)
        setRoughness(1f)
    }

    fun spawn(parent: Entity, combo: Int, distance: Float) {
        remove(parent)
        if (flashes.size >= 6) remove(flashes.keys.first())
        val starMaterial = material()
        val ringMaterial = material()
        val star = ModelEntity(mesh(false), starMaterial).apply { setName("ImpactFlash"); parent.addChild(this) }
        val ring = ModelEntity(mesh(true), ringMaterial).apply { setName("ImpactShockRing"); parent.addChild(this) }
        val shard = fragmentMesh ?: MeshResource.createBox(Vector3(1f, 0.4f, 0.12f), 0f).also {
            it.toGlobal(); fragmentMesh = it
        }
        val count = 24 + combo.coerceIn(1, 5) * 8
        val fragments = List(count) { index ->
            ModelEntity(shard, ringMaterial).apply { setName("ImpactFragment_$index"); parent.addChild(this) }
        }
        val directions = List(count) { index ->
            val angle = index * 2f * Math.PI.toFloat() / count
            Vector3(cos(angle), sin(angle), 0.25f + 0.15f * sin(angle * 3f))
        }
        flashes[parent] = Flash(parent, star, ring, starMaterial, ringMaterial,
            ImpactFeedback.radius(distance, combo), combo, fragments, directions)
        paint(flashes.getValue(parent))
    }

    private fun paint(f: Flash) {
        val t = (f.age / 0.65f).coerceIn(0f, 1f)
        val starAlpha = (1f - (f.age - 0.10f).coerceAtLeast(0f) / 0.30f).coerceIn(0f, 1f)
        val starRadius = f.radius * (0.38f + 0.32f * (f.age / 0.10f).coerceIn(0f, 1f))
        val radius = f.radius * (0.3f + 0.7f * (1f - (1f - t) * (1f - t) * (1f - t)))
        f.fragments.forEachIndexed { index, fragment ->
            fragment.components[TransformComponent::class.java]?.apply {
                position = f.directions[index] * (f.radius * (0.2f + t * 1.3f))
                quaternion = Quat(Vector3(0f, 0f, 1f), f.age * (3f + index % 5))
                val size = f.radius * 0.15f * (1f - t)
                scaleVector = Vector3(size, size, size)
            }
        }
        f.star.components[TransformComponent::class.java]?.scaleVector = Vector3(starRadius, starRadius, starRadius)
        f.ring.components[TransformComponent::class.java]?.scaleVector = Vector3(radius, radius, radius)
        f.starMaterial.setBaseColor(ImpactFeedback.color(f.combo, starAlpha))
        f.starMaterial.setEmissiveColor(ImpactFeedback.color(f.combo, starAlpha))
        f.ringMaterial.setBaseColor(ImpactFeedback.color(f.combo, (1f - t) * 0.8f))
        f.ringMaterial.setEmissiveColor(ImpactFeedback.color(f.combo, 1f - t))
    }

    fun update(dt: Float) {
        flashes.values.forEach { it.age += dt.coerceIn(0f, 0.05f); paint(it) }
    }

    fun remove(parent: Entity) {
        flashes.remove(parent)?.let {
            it.star.destroy(); it.ring.destroy(); it.fragments.forEach(Entity::destroy)
            it.starMaterial.close(); it.ringMaterial.close()
        }
    }

    fun reset() {
        flashes.keys.toList().forEach(::remove)
        starMesh?.close(); starMesh = null
        ringMesh?.close(); ringMesh = null
        fragmentMesh?.close(); fragmentMesh = null
    }
}

class CollisionFlashSystem : System() {
    override fun update(context: SceneUpdateContext) { CollisionFlash.update(context.deltaTime) }
}
