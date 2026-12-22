package com.example.spatialpaperplane.ecs.entities

import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.CoinGrowth
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.RigidBodyComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionFilter
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode
import com.pico.spatial.core.ecs.simulation.CollisionInfoDetailLevel
import com.pico.spatial.core.ecs.simulation.RigidBodyMode
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorGradientMode
import com.pico.spatial.core.ecs.particle.ParticleColorType
import com.pico.spatial.core.ecs.particle.ParticleColorMode
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmissionSpace
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat

/** Generated AI Studio airframes, animated paper hinges and bounded visual upgrades. */
object PaperPlaneFactory {

    /** Half-length nose-to-tail on the +Z/-Z axis. */
    private const val HALF_LENGTH = 0.30f
    /** Full wingspan half-distance. */
    private const val HALF_SPAN = 0.35f
    /** Tail narrow width (half). */
    private const val TAIL_HALF = 0.08f
    /** Thickness of each face — paper is thin but not zero. */
    private const val THICKNESS = 0.004f

    private fun halfSpan(type: PlaneType): Float = when (type) {
        PlaneType.GLIDER -> 0.43f
        PlaneType.JET -> 0.24f
        PlaneType.FLYING_WING -> 0.40f
        PlaneType.CRUISER -> 0.32f
        else -> HALF_SPAN
    }

    fun collisionSize(type: PlaneType): Vector3 =
        Vector3(2f * halfSpan(type) + 0.02f, if (type in listOf(PlaneType.JET,PlaneType.CRUISER)) 0.20f else 0.12f, 0.64f) * (type.visualScale * 0.5f)

    private val detailMeshes = HashMap<Triple<PlaneType, Int, Int>, MeshResource>()
    private fun detailMesh(type: PlaneType, tier: Int, side: Int = 0): MeshResource? {
        // Detailed advanced airframes carry their own folds; keep floating gold triangles off them.
        if (type in listOf(PlaneType.JET,PlaneType.FLYING_WING,PlaneType.CRUISER)) return null
        val key = Triple(type, tier, side)
        detailMeshes[key]?.let { return it }
        val vertices = ArrayList<Vector3>()
        val indices = ArrayList<Int>()
        fun triangle(a: Vector3, b: Vector3, c: Vector3) {
            val n = vertices.size; vertices.addAll(listOf(a,b,c)); indices.addAll(listOf(n,n+1,n+2))
        }
        if (side != 0) {
            if (tier < 4) return null
            val span = halfSpan(type) * side
            val z = when(type) { PlaneType.GLIDER -> 0.02f; PlaneType.JET -> 0.19f; else -> 0f }
            triangle(Vector3(span,0f,z-0.03f),Vector3(span-side*0.04f,0.055f,z),Vector3(span,0f,z+0.04f))
        } else {
            if (tier >= 3) for (sign in listOf(-1f,1f)) {
                triangle(Vector3(sign*0.025f,0.012f,-0.19f),Vector3(sign*0.13f,0.012f,-0.12f),Vector3(sign*0.035f,0.012f,-0.08f))
            }
            if (tier >= 5) {
                triangle(Vector3(-0.025f,0.006f,-0.12f),Vector3(0f,0.058f,-0.04f),Vector3(0.025f,0.006f,-0.12f))
                triangle(Vector3(-0.025f,0.006f,-0.12f),Vector3(0f,0.058f,-0.04f),Vector3(0f,0.03f,0.18f))
                triangle(Vector3(0.025f,0.006f,-0.12f),Vector3(0f,0.058f,-0.04f),Vector3(0f,0.03f,0.18f))
            }
        }
        if (vertices.isEmpty()) return null
        return MeshResource.createWithMeshModel(MeshModel(vertices,indices),
            BoundingBox(Vector3(0f,0.028f,0f),Vector3(halfSpan(type)+0.01f,0.031f,0.31f)),
            "OrigamiDetails_${type.name}_${tier}_${side}").also { it.toGlobal(); detailMeshes[key]=it }
    }

    /** Animate the visual wing hinges; the measured throw and collision shape stay stable. */
    fun updateWings(plane: Entity, expanded: Boolean, dt: Float) {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        val step = dt.coerceIn(0f, 0.05f) / 0.24f
        comp.wingOpenFraction = (comp.wingOpenFraction + if (expanded) step else -step).coerceIn(0f, 1f)
        val open = comp.wingOpenFraction
        val angle = (1f - open * open * (3f - 2f * open)) * 1.22f
        plane.getChildren().forEach { wing ->
            val sign = when (wing.getName()) { "PaperWingLeft" -> -1f; "PaperWingRight" -> 1f; else -> return@forEach }
            wing.components[TransformComponent::class.java]?.quaternion = Quat(Vector3(0f, 0f, 1f), sign * angle)
        }
    }

    fun create(type: PlaneType, visualTier: Int = CoinGrowth.level(GameState.lifetimeCoins)): Entity {
        val tier = visualTier.coerceIn(0,5)
        val accent = if (tier >= 5) Color4(1f,0.78f,0.18f,1f) else Color4(0.12f,0.95f,1f,1f)
        val accentMaterial = PhysicallyBasedMaterial.create().apply {
            setBaseColor(accent); setEmissiveColor(if(tier >= 5) Color4(0.7f,0.48f,0.06f,1f) else Color4(0.08f,0.6f,0.7f,1f))
            setMetallic(0.25f); setRoughness(0.45f); setCullingMode(MaterialCullingMode.NONE)
        }
        val scale = type.visualScale * 0.5f
        // Collider slightly larger than visual so hits feel fair.
        val collider = ShapeResource.createBox(collisionSize(type) / scale)

        return Entity().apply {
            setName("PaperPlane_${type.name}")
            components[TransformComponent::class.java]?.apply {
                scaleVector = Vector3(scale, scale, scale)
            }
            components.set(PaperPlaneComponent(planeType = type, visualTier = tier))
            GeneratedPlaneModels.attachTo(this, type)
            val hingeHeight = getChildren().filter { it.getName() in listOf("PaperWingLeft", "PaperWingRight") }
                .map { it.components[TransformComponent::class.java]?.position?.y ?: 0f }.average().toFloat()
            for (side in listOf(-1, 1)) {
                val wing = getChildren().single { it.getName() == if (side < 0) "PaperWingLeft" else "PaperWingRight" }
                detailMesh(type, tier, side)?.let { wing.addChild(ModelEntity(it, accentMaterial).apply { setName("WingtipFold") }) }
            }
            if (tier >= 3) detailMesh(type, tier)?.let { addChild(ModelEntity(it, accentMaterial).apply {
                setName("AdvancedOrigamiFolds")
                components[TransformComponent::class.java]?.position = Vector3(0f, hingeHeight, 0f)
            }) }
            if(tier < 3 || type in listOf(PlaneType.JET,PlaneType.FLYING_WING,PlaneType.CRUISER)) accentMaterial.close()
            updateWings(this, false, 0f)
            components.set(ObjectAudioComponent(volume = 0.7f, distanceAttenuationMode = DistanceAttenuationMode.FIXED, reverbVolume = 0.15f))
            components.set(
                RigidBodyComponent().apply {
                    rigidBodyMode = RigidBodyMode.KINEMATIC
                    isAffectedByGravity = false
                }
            )
            components.set(buildTrailParticle(type, tier))
            components.set(
                CollisionComponent(
                    collisionShape = listOf(collider),
                    physicsMaterial = PhysicsMaterialResource(),
                    collisionFilter =
                        CollisionFilter(
                            group = CollisionGroup(GameConfig.GROUP_PAPER_PLANE),
                            mask = CollisionGroup(GameConfig.GROUP_SPATIAL_MESH)
                        ),
                    collisionResponseMode = CollisionResponseMode.TRIGGER_FULL,
                    collisionInfoDetailLevel = CollisionInfoDetailLevel.DETAILED
                )
            )
        }
    }

    /**
     * Point-emitter trail particle attached to the plane origin (slightly offset
     * backward so it trails the tail). Explicit alpha/color and main-only simulation
     * prevent Loader defaults from producing opaque white discs. Starts non-emitting — GameplayManager
     * toggles it on release.
     */
    private fun buildTrailParticle(type: PlaneType, tier: Int): ParticleComponent {
        val pc = ParticleComponent()
        pc.isMainSimulationEnabled = true
        pc.isSubSimulationEnabled = false
        // Loader's default particle sprite can remain as a white disc. The
        // visible trail is drawn from real flight positions by FlightPathFx.
        pc.mainSimulation.isVisible = false
        pc.mainSimulation.material.colorMode = ParticleColorMode.MULTIPLY
        pc.maxParticleCount = 200
        pc.isLoop = true
        pc.isEmitting = false   // off while held; turned on by release
        pc.lifetime = 1.2f      // each puff lives ~1.2s
        pc.birthRate = if (type == PlaneType.JET) 28f else 22f      // 22 puffs/sec
        pc.startSize = 0.035f   // 3.5cm puffs
        pc.startSpeed = 0.05f   // slow drift backward
        pc.emitSpreadingAngle = 35f  // cone half-angle
        pc.emitterShape = ParticleEmitterShape(
            ParticleEmitterShapeType.POINT,
            Vector3(0f, 0f, +0.25f),   // emit from tail, not nose
            ParticleEmissionLocation.VOLUME,
            0f, 0f
        )
        pc.blendingMode = ParticleBlendingMode.ALPHA
        pc.isColorGradientEnabled = true
        pc.colorGradient = ParticleColorGradient(
            if(tier >= 5) Color4(1f,0.75f,0.15f,0.9f) else if(type == PlaneType.JET) Color4(0.2f,0.85f,1f,0.9f) else Color4(1f,1f,1f,0.9f),
            Color4(1f, 1f, 1f, 0.0f),   // end: transparent
            ParticleColorType.LINEAR,
            Color4(0f, 0f, 0f, 0f),
            ParticleColorGradientMode.LINEAR
        )
        return pc
    }
}
