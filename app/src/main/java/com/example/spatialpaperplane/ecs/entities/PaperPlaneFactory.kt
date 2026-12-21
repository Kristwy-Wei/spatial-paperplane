package com.example.spatialpaperplane.ecs.entities

import com.example.spatialpaperplane.data.GameConfig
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
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmissionSpace
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * Generates a procedural paper-plane silhouette mesh (top-down dart shape).
 *
 * Vertices define a classic folded paper dart:
 *         nose (0, 0, -0.30)
 *        / \
 *   leftWing  rightWing        ← widest point
 * (-0.35,0,0) (+0.35,0,0)
 *      |         |
 *   leftTail   rightTail       ← narrow tail
 *  (-0.08,0,+0.30) (+0.08,0,+0.30)
 *        \     /
 *        centerFold
 *       (0, 0, +0.15)
 *
 * Total span ≈ 70cm, length ≈ 60cm (half-length shown above).
 * A 2mm Y-offset dual-face gives it actual thickness so back-face culling
 * doesn't vanish it.
 */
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
        else -> HALF_SPAN
    }

    fun collisionSize(type: PlaneType): Vector3 =
        Vector3(2f * halfSpan(type) + 0.02f, 0.12f, 0.64f) * (type.visualScale * 0.5f)

    private fun buildPaperPlaneMesh(type: PlaneType): MeshResource {
        val span = halfSpan(type)
        // Top face (y = +THICKNESS/2), indices CW when viewed from above → normals +Y.
        // Bottom face (y = -THICKNESS/2), indices flipped → normals -Y.
        val positions = listOf(
            // Top face — 6 verts
            Vector3(0.00f,  THICKNESS / 2, -HALF_LENGTH),          // 0 nose-top
            Vector3(-span, THICKNESS / 2,  0.00f),             // 1 leftWing-top
            Vector3(+span, THICKNESS / 2,  0.00f),             // 2 rightWing-top
            Vector3(-TAIL_HALF, THICKNESS / 2, +HALF_LENGTH),       // 3 leftTail-top
            Vector3(+TAIL_HALF, THICKNESS / 2, +HALF_LENGTH),       // 4 rightTail-top
            Vector3(0.00f,  0.055f, +0.15f),                 // 5 raised paper fold
            // Bottom face — mirror verts
            Vector3(0.00f, -THICKNESS / 2, -HALF_LENGTH),           // 6 nose-bot
            Vector3(-span, -THICKNESS / 2,  0.00f),            // 7 leftWing-bot
            Vector3(+span, -THICKNESS / 2,  0.00f),            // 8 rightWing-bot
            Vector3(-TAIL_HALF, -THICKNESS / 2, +HALF_LENGTH),      // 9 leftTail-bot
            Vector3(+TAIL_HALF, -THICKNESS / 2, +HALF_LENGTH),      // 10 rightTail-bot
            Vector3(0.00f, 0.05f, +0.15f)                  // 11 centerFold-bot
        )

        // Triangle indices — top face CCW (normal up), bottom face CW (normal down).
        val indices = listOf(
            // Top face
            0, 1, 5,      // nose → leftWing → centerFold
            1, 3, 5,      // leftWing → leftTail → centerFold
            0, 5, 2,      // nose → centerFold → rightWing
            2, 5, 4,      // rightWing → centerFold → rightTail
            // Bottom face (reversed winding for opposite normal)
            6, 11, 7,     // nose-bot → centerFold-bot → leftWing-bot
            7, 11, 9,     // leftWing-bot → centerFold-bot → leftTail-bot
            6, 8, 11,     // nose-bot → rightWing-bot → centerFold-bot
            8, 10, 11     // rightWing-bot → rightTail-bot → centerFold-bot
        )

        val bbox = BoundingBox(
            center = Vector3(0f, 0.027f, 0f),
            halfExtent = Vector3(span + 0.01f, 0.03f, HALF_LENGTH + 0.01f)
        )
        val model = MeshModel(positions, indices)
        return MeshResource.createWithMeshModel(model, bbox, "PaperPlaneMesh")
    }

    /** Cached visual mesh — building via MeshModel is expensive, do it once.
     *  .toGlobal() prevents auto-release on first use so respawns reuse it safely. */
    private val meshes = HashMap<PlaneType, MeshResource>()

    fun create(type: PlaneType): Entity {
        val visualMesh = meshes.getOrPut(type) {
            buildPaperPlaneMesh(type).also { it.toGlobal() }
        }
        val material = PhysicallyBasedMaterial.create().apply {
            // Matte warm-white paper — close to real copier paper.
            setBaseColor(when (type) {
                PlaneType.CLASSIC -> Color4(0.97f, 0.95f, 0.90f, 1f)
                PlaneType.GLIDER -> Color4(0.65f, 0.96f, 0.76f, 1f)
                PlaneType.JET -> Color4(0.55f, 0.78f, 1f, 1f)
            })
            // Explicit PBR values so paper renders correctly under all lighting
            // conditions, including Mixed/passthrough where ambient lighting is weak.
            setMetallic(0.0f)
            setRoughness(0.9f)
            // Warm emissive glow ensures the plane is visible in passthrough —
            // the scene has limited real-time lighting in Mixed stage.
            setEmissiveColor(Color4(0.30f, 0.25f, 0.15f, 1.0f))
            // Thin paper plane — render both faces so you can see it from either side.
            setCullingMode(MaterialCullingMode.NONE)
        }
        val scale = type.visualScale * 0.5f
        // Collider slightly larger than visual so hits feel fair.
        val collider = ShapeResource.createBox(collisionSize(type) / scale)

        return ModelEntity(visualMesh, material).apply {
            setName("PaperPlane_${type.name}")
            components[TransformComponent::class.java]?.apply {
                scaleVector = Vector3(scale, scale, scale)
            }
            components.set(PaperPlaneComponent(planeType = type))
            components.set(ObjectAudioComponent(volume = 0.7f, distanceAttenuationMode = DistanceAttenuationMode.FIXED, reverbVolume = 0.15f))
            components.set(
                RigidBodyComponent().apply {
                    rigidBodyMode = RigidBodyMode.KINEMATIC
                    isAffectedByGravity = false
                }
            )
            components.set(buildTrailParticle())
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
     * backward so it trails the tail). Additive blend + white→transparent gradient
     * = soft smoke-puff look during flight. Starts non-emitting — GameplayManager
     * toggles it on release.
     */
    private fun buildTrailParticle(): ParticleComponent {
        val pc = ParticleComponent()
        pc.maxParticleCount = 200
        pc.isLoop = true
        pc.isEmitting = false   // off while held; turned on by release
        pc.lifetime = 1.2f      // each puff lives ~1.2s
        pc.birthRate = 22f      // 22 puffs/sec
        pc.startSize = 0.035f   // 3.5cm puffs
        pc.startSpeed = 0.05f   // slow drift backward
        pc.emitSpreadingAngle = 35f  // cone half-angle
        pc.emitterShape = ParticleEmitterShape(
            ParticleEmitterShapeType.POINT,
            Vector3(0f, 0f, +0.25f),   // emit from tail, not nose
            ParticleEmissionLocation.VOLUME,
            0f, 0f
        )
        pc.blendingMode = ParticleBlendingMode.ADDITIVE
        pc.isColorGradientEnabled = true
        pc.colorGradient = ParticleColorGradient(
            Color4(1f, 1f, 1f, 0.9f),   // start: bright white
            Color4(1f, 1f, 1f, 0.0f),   // end: transparent
            ParticleColorType.LINEAR,
            Color4(0f, 0f, 0f, 0f),
            ParticleColorGradientMode.LINEAR
        )
        return pc
    }
}
