package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Contact-bound flash and expanding ring. These visuals never participate in physics. */
internal object CollisionFlash {
    private data class Flash(val parent: Entity, val star: Entity, val ring: Entity,
        val starMaterial: PhysicallyBasedMaterial, val ringMaterial: PhysicallyBasedMaterial, var age: Float = 0f)
    private val flashes = HashMap<Entity, Flash>()
    private var starMesh: MeshResource? = null
    private var ringMesh: MeshResource? = null

    fun count(): Int = flashes.size
    fun purelyVisual(): Boolean = flashes.values.all { f ->
        listOf(f.star, f.ring).all { it.components[CollisionComponent::class.java] == null }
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

    fun spawn(parent: Entity) {
        val starMaterial = material()
        val ringMaterial = material()
        val star = ModelEntity(mesh(false), starMaterial).apply { setName("ImpactFlash"); parent.addChild(this) }
        val ring = ModelEntity(mesh(true), ringMaterial).apply { setName("ImpactShockRing"); parent.addChild(this) }
        flashes[parent] = Flash(parent, star, ring, starMaterial, ringMaterial)
        paint(flashes.getValue(parent))
    }

    private fun paint(f: Flash) {
        val t = (f.age / 0.6f).coerceIn(0f, 1f)
        val starAlpha = (1f - (f.age - 0.06f).coerceAtLeast(0f) / 0.20f).coerceIn(0f, 1f)
        val starRadius = 0.08f + 0.18f * (f.age / 0.10f).coerceIn(0f, 1f)
        val radius = 0.05f + 0.42f * (1f - (1f - t) * (1f - t) * (1f - t))
        f.star.components[TransformComponent::class.java]?.scaleVector = Vector3(starRadius, starRadius, starRadius)
        f.ring.components[TransformComponent::class.java]?.scaleVector = Vector3(radius, radius, radius)
        f.starMaterial.setBaseColor(Color4(1f, 0.98f, 0.52f, starAlpha))
        f.starMaterial.setEmissiveColor(Color4(starAlpha, starAlpha * 0.8f, starAlpha * 0.2f, 1f))
        f.ringMaterial.setBaseColor(Color4(1f, 0.42f, 0.03f, 1f - t))
        f.ringMaterial.setEmissiveColor(Color4(1f - t, (1f - t) * 0.28f, (1f - t) * 0.04f, 1f))
    }

    fun update(dt: Float) {
        flashes.values.forEach { it.age += dt.coerceIn(0f, 0.05f); paint(it) }
    }

    fun remove(parent: Entity) {
        flashes.remove(parent)?.let {
            it.star.destroy(); it.ring.destroy()
            it.starMaterial.close(); it.ringMaterial.close()
        }
    }

    fun reset() {
        flashes.keys.toList().forEach(::remove)
        starMesh?.close(); starMesh = null
        ringMesh?.close(); ringMesh = null
    }
}

class CollisionFlashSystem : System() {
    override fun update(context: SceneUpdateContext) { CollisionFlash.update(context.deltaTime) }
}
