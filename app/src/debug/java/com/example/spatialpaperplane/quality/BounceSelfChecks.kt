package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.example.spatialpaperplane.ecs.systems.BounceMotion
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.ecs.systems.LandingChallenge
import com.example.spatialpaperplane.ecs.systems.NoseContact
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2

/** 21 checks: reflection, rewards, and a real-room swept nose contact with slow motion. */
internal object BounceSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit) {
        val velocity = Vector3(4f, 0.2f, 1f)
        val normal = Vector3(-1f, 0f, 0f)
        val reflected = BounceMotion.reflect(velocity, normal, 0, 0.5f)
        record("wall-bounce-follows-contact-normal", reflected != null && reflected.velocity.x < 0f &&
            reflected.velocity.z > 0f, reflected.toString())
        val glancing = BounceMotion.reflect(Vector3(1f, 0f, 4f), normal, 0, 0.5f)
        record("glancing-bounce-retains-tangent", glancing != null && glancing.velocity.z > 3f &&
            glancing.velocity.x < 0f, glancing.toString())
        record("floor-and-tabletop-settle", listOf(0, 1).all {
            BounceMotion.reflect(Vector3(3f, -2f, 0f), Vector3.UP, it, 0.5f) == null
        }, "Horizontal contacts settle before the bounce limit")
        record("ceiling-reflects-back-into-room", BounceMotion.reflect(Vector3(1f, 2f, 0f), -Vector3.UP, 0, 0.5f)?.velocity?.y?.let { it < 0f } == true,
            "Measured ceiling contact reflects downward; floors still settle")
        record("three-and-six-bounces-remain-eligible", listOf(1, 2, 3, 6).all { BounceMotion.reflect(velocity, normal, it, 0.5f) != null }, "Count alone never ends an energetic flight")
        record("random-bounces-do-not-add-energy", (0..100).all { i ->
            val response = BounceMotion.reflect(velocity, normal, 0, i / 100f)
            response != null && response.velocity.length() < velocity.length() &&
                Vector3.dot(response.velocity, normal) > 0f
        }, "101 variation samples retain outward velocity and lose kinetic energy")
        val low = checkNotNull(BounceMotion.reflect(velocity, normal, 0, 0f))
        val high = checkNotNull(BounceMotion.reflect(velocity, normal, 0, 1f))
        record("bounce-randomness-is-bounded", (low.velocity - high.velocity).length() in 0.1f..1f,
            "low=${low.velocity} high=${high.velocity}")
        record("invalid-normal-cannot-bounce", BounceMotion.reflect(velocity, Vector3.ZERO, 0, 0.5f) == null,
            "Missing contact normals cannot create a reflection")
        record("slow-contact-settles", BounceMotion.reflect(Vector3(0.3f, 0f, 0f), normal, 0, 0.5f) == null,
            "Low-speed paper settles")
        record("separating-contact-does-not-reflect-again",
            BounceMotion.reflect(Vector3(-3f, 0f, 0f), normal, 1, 0.5f) == null,
            "A separating repeat contact cannot reverse the aircraft into the wall")
        GameState.challengeIndex = FlightGoals.count
        val landing = GameState.recordFlight(0.5f, 3, true, 0)
        val one = GameState.recordFlight(0.5f, 3, true, 1)
        record("one-bounce-landing-adds-combo-and-target-trick", one == landing + 6 && GameState.lastTrickBonus == 4,
            "landing=$landing one=$one")
        val two = GameState.recordFlight(0.5f, 3, true, 2)
        record("two-bounce-landing-adds-thirteen-coins", two == landing + 13 && GameState.lastTrickBonus == 8,
            "landing=$landing two=$two")
        GameState.recordFlight(0.5f, 3, false, 2)
        record("bounce-without-target-has-no-trick-reward", GameState.lastTrickBonus == 0 &&
            GameState.lastBounceCount == 2 && GameState.lastBounceBonus == 5, "Every flight keeps its combo reward; target trick requires landing")

        GameplayManager.spawnPlane(forceRespawn = true)
        val plane = checkNotNull(GameplayManager.getCurrentPlane())
        val tx = checkNotNull(plane.components[TransformComponent::class.java])
        val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val root = GameplayManager.planeRoot
        val shape = ShapeResource.createBox(NoseContact.size(comp.planeType))
        val fixture = try {
            val bases = listOfNotNull(tx.position, LandingChallenge.target?.position?.plus(Vector3(0f, 1f, 0f)))
            bases.flatMap { base -> listOf(-0.15f, 0.10f, 0.35f, 0.55f, 0.75f).flatMap { elevation ->
                (0 until 16).mapNotNull { i ->
                    val angle = i * Math.PI.toFloat() / 8f
                    val dir = Vector3(cos(angle), 0f, sin(angle))
                    val heading = Quat(Vector3.UP, atan2(-dir.x, -dir.z))
                    val start = base + Vector3(0f, elevation, 0f)
                    if (!MeshScanManager.contains(start, root)) return@mapNotNull null
                    val hit = root.scene!!.convexCast(shape, NoseContact.position(start,heading,comp.planeType), heading, dir, 1.6f,
                        CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), root)
                        .results.firstOrNull() ?: return@mapNotNull null
                    if (!MeshScanManager.isRoomMesh(hit.entity) || hit.distance !in 0.35f..1.5f ||
                        abs(hit.normal.y) >= 0.65f || Vector3.dot(dir, hit.normal) > -0.2f) return@mapNotNull null
                    // A nearby wall is not sufficient: the fixture must approach it through
                    // real covered geometry rather than stop at a room gap before contact.
                    if (!(0..20).all { step -> MeshScanManager.contains(
                            start + dir * ((hit.distance + 0.05f) * step / 20f), root)
                        }) return@mapNotNull null
                    Triple(start, dir, hit)
                }
            } }.minByOrNull { it.third.distance }
        } finally { shape.close() }
        if (fixture == null) {
            for (name in listOf("real-ecs-wall-reflects", "real-bounce-continues-without-settlement",
                "real-bounce-has-spatial-effect", "bounce-flight-settles-once"))
                record(name, false, "No measured wall/furniture edge with a clear covered approach")
            record("real-ecs-third-bounce", false, "No native third-contact fixture")
            record("real-third-bounce-has-growing-reward", false, "No native third-contact fixture")
            record("real-bounce-starts-readable-slow-motion", false, "No native rebound cue fixture")
            record("real-rebound-first-100ms-is-slower", false, "No native rebound cue fixture")
            return
        }
        tx.position = fixture.first
        tx.quaternion = Quat(Vector3.UP, atan2(-fixture.second.x, -fixture.second.z))
        comp.isBeingHeld = false
        comp.velocity = fixture.second * 4.5f
        GameState.lastLaunchSpeed = 4.5f
        val before = GameState.coins
        GameplayManager.onPlaneReleased(plane)
        withTimeoutOrNull(1800) { while (comp.bounceCount == 0 && !comp.hasHitMesh) delay(5) }
        record("real-ecs-wall-reflects", comp.bounceCount > 0,
            "mesh=${fixture.third.entity.getName()} normal=${comp.lastBounceNormal} count=${comp.bounceCount}; " +
                "start=${fixture.first} target=${fixture.third.position} travel=${fixture.third.distance}")
        record("real-bounce-continues-without-settlement", !comp.hasHitMesh && !comp.isBeingHeld &&
            GameState.coins == before, "velocity=${comp.velocity} coins=$before->${GameState.coins}")
        record("real-bounce-has-spatial-effect", GameplayManager.activeEffectCount() > 0 &&
            GameplayManager.activeBurstParticleCount() >= 96 && GameplayManager.activeCollisionFlashCount() > 0 &&
            GameplayManager.collisionFlashesHaveNoCollider() &&
            GameplayManager.lastHitAudioValid && GameplayManager.audioIsPlaying(),
            "effects=${GameplayManager.activeEffectCount()} burstParticles=${GameplayManager.activeBurstParticleCount()} " +
                "hitAudio=${GameplayManager.lastHitAudioValid}")
        record("real-bounce-starts-readable-slow-motion", comp.bounceCount > 0 && comp.reboundAge < 0.10f,
            "Native contact resets cue timer; age=${comp.reboundAge}")
        val reboundStart = tx.position; val reboundSpeed = comp.velocity.length()
        val reboundAgeAtStart = comp.reboundAge
        delay(100)
        val reboundTravel = (tx.position - reboundStart).length()
        val advanced = comp.reboundAge - reboundAgeAtStart
        record("real-rebound-first-100ms-is-slower", advanced > 0f && reboundTravel < reboundSpeed * advanced * 0.8f,
            "Sampled native rebound time=$advanced, displacement=$reboundTravel; normal-speed reference=${reboundSpeed*advanced}; " +
                "real floor/coverage may end flight during the sample, terminal=${comp.hasHitMesh}")
        withTimeoutOrNull(16000) { while (!comp.hasHitMesh) delay(10) }
        val settled = GameState.coins
        GameplayManager.onMeshHit(plane, tx.position)
        record("bounce-flight-settles-once", comp.hasHitMesh && comp.bounceCount >= 1 &&
            GameState.coins == settled && settled > before, "end=${comp.endReason} bounces=${comp.bounceCount}")
        GameplayManager.spawnPlane(forceRespawn = true)
        val thirdPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val thirdTx = checkNotNull(thirdPlane.components[TransformComponent::class.java])
        val thirdComp = checkNotNull(thirdPlane.components[PaperPlaneComponent::class.java])
        thirdTx.position = fixture.first
        thirdTx.quaternion = Quat(Vector3.UP, atan2(-fixture.second.x, -fixture.second.z))
        thirdComp.isBeingHeld = false
        thirdComp.bounceCount = 2 // Isolated third-contact fixture, not a human three-bounce demonstration.
        thirdComp.velocity = fixture.second * 4.5f
        val thirdBefore = GameState.coins
        GameplayManager.onPlaneReleased(thirdPlane)
        withTimeoutOrNull(1800) { while (thirdComp.bounceCount == 2 && !thirdComp.hasHitMesh) delay(5) }
        record("real-ecs-third-bounce", thirdComp.bounceCount >= 3 && !thirdComp.hasHitMesh,
            "Actual native contact after a preset two-contact fixture; count=${thirdComp.bounceCount}")
        record("real-third-bounce-has-growing-reward", GameState.lastBounceBonus >= 9 && GameState.coins == thirdBefore,
            "Combo preview grows, balance remains unspent/unsettled until flight ends")
    }
}
