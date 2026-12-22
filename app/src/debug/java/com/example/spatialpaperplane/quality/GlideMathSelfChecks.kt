package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.*
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*
import org.json.JSONObject

internal object GlideMathSelfChecks {
    fun run(record: (String, Boolean, Any) -> Unit) {
        fun glide(type: PlaneType, hz: Int): Pair<Vector3, Vector3> {
            var velocity = Vector3(0f,1f,-4.5f)
            var position = Vector3.ZERO
            repeat(hz * 2) {
                val previous = velocity
                velocity = GlideMotion.velocity(previous, type, 1f, 1f / hz)
                position += (previous + velocity) * (0.5f / hz)
            }
            return position to velocity
        }
        val classic60 = glide(PlaneType.CLASSIC,60)
        val classic90 = glide(PlaneType.CLASSIC,90)
        val glider90 = glide(PlaneType.GLIDER,90)
        record("glide-stable-at-60-and-90-hz", (classic60.first - classic90.first).length() < 0.04f,
            "60=${classic60.first} 90=${classic90.first}")
        val slow = GlideMotion.velocity(Vector3(0f,0f,-0.75f),PlaneType.CLASSIC,1f,1f/90f)
        val fast = GlideMotion.velocity(Vector3(0f,0f,-5f),PlaneType.CLASSIC,1f,1f/90f)
        record("low-speed-loses-lift-naturally", slow.y < -0.05f && fast.y > slow.y + 0.04f,
            "slow=$slow fast=$fast; gravity is active, lift depends on airflow")
        fun landedRange(type: PlaneType): Float {
            var velocity = Vector3(0f,1f,-4.5f)
            var position = Vector3(0f,1.5f,0f)
            repeat((GameConfig.PLANE_LIFETIME * 90).toInt()) {
                val before = velocity
                velocity = GlideMotion.velocity(before,type,1f,1f/90f)
                position += (before+velocity) * (0.5f/90f)
                if (position.y <= 0f) return -position.z
            }
            error("Aircraft did not land within the flight lifetime")
        }
        val classicRange = landedRange(PlaneType.CLASSIC)
        val gliderRange = landedRange(PlaneType.GLIDER)
        record("glider-keeps-more-height-and-ground-range", gliderRange > classicRange * 1.1f && glider90.first.y > classic90.first.y,
            "same release height/velocity, full range: classic=$classicRange glider=$gliderRange; two-second height classic=${classic90.first.y} glider=${glider90.first.y}")
        fun airtime(speed: Float): Float {
            var velocity = Vector3(0f, speed * 0.18f, -speed * 0.984f)
            var position = Vector3(0f, 1.5f, 0f)
            repeat((GameConfig.PLANE_LIFETIME * 90).toInt()) { step ->
                val previous = velocity
                velocity = GlideMotion.velocity(previous, PlaneType.CLASSIC, 1f, 1f / 90f)
                position += (previous + velocity) * (0.5f / 90f)
                if (position.y <= 0f) return (step + 1) / 90f
            }
            return GameConfig.PLANE_LIFETIME
        }
        val gentleTime = airtime(1.2f)
        val strongTime = airtime(3f)
        record("gentle-and-strong-releases-have-readable-natural-airtime",
            gentleTime in 4.2f..9f && strongTime > gentleTime + 0.7f,
            "Mathematical free flight from1.5m, no room geometry fabricated: gentle=$gentleTime strong=$strongTime")
        val beat = listOf(0f, 0.10f, 0.30f, BalloonHitPresentation.DURATION, 1f).map(BalloonHitPresentation::motionScale)
        record("real-pop-beat-restores-normal-simulation-without-impulse",
            beat.first() == 0.45f && beat.last() == 1f && beat.zipWithNext().all { it.first <= it.second } &&
                beat.all { it in 0.45f..1f }, beat)
        val drop = GlideMotion.velocity(Vector3.ZERO, PlaneType.CLASSIC, 1f, 1f / 90f)
        record("stationary-release-retains-gravity-without-a-launch", drop.y < 0f && drop.length() <= 9.81f / 90f + 0.0001f &&
            ThrowMotion.launchVelocity(Vector3.ZERO, PlaneType.CLASSIC, 1f).length() == 0f,
            "No measured launch; gravity may redirect downward airflow without adding energy: $drop")
        val turned = GlideMotion.orientation(Quat.identity(), Vector3(4f,-1f,0f),1f/90f)
        val directionChange = (turned.rotateVector(Vector3(0f,0f,-1f)) - Vector3(0f,0f,-1f)).length()
        record("flight-heading-eases-without-snap", directionChange in 0.01f..0.15f,
            "first-frame direction change=$directionChange")
        fun samples(speed: Float, hz: Int, noise: Boolean = false): List<ThrowMotion.Sample> =
            (0..(hz / 10).coerceAtLeast(3)).map { i ->
                val time = i / hz.toFloat()
                ThrowMotion.Sample(Vector3(2f + speed * time + (if (noise && i % 2 == 0) 0.001f else 0f),1f,-3f),
                    1_000_000_000L + (time * 1_000_000_000L).toLong())
            }
        val releaseSpeeds = listOf(1.5f,3f,5.5f).map {
            ThrowMotion.launchVelocity(Vector3(0f,0.2f,-it),PlaneType.CLASSIC,1f).length()
        }
        record("release-speed-proportional-without-base-thrust", releaseSpeeds[1] > releaseSpeeds[0] * 1.8f &&
            releaseSpeeds[2] > releaseSpeeds[1] * 1.7f &&
            ThrowMotion.launchVelocity(Vector3.ZERO,PlaneType.JET,1.5f).length() == 0f, releaseSpeeds)
        val direction = Vector3(2f,1f,-3f)
        val launch = ThrowMotion.launchVelocity(direction,PlaneType.GLIDER,1.3f)
        record("release-direction-and-angle-preserved", (launch / launch.length() - direction / direction.length()).length() < 0.001f,
            "hand=$direction launch=$launch")
        val noisy = ThrowMotion.estimateVelocity(samples(3f,90,true))
        record("release-velocity-regression-tolerates-small-jitter", (noisy - Vector3(3f,0f,0f)).length() < 0.1f,noisy)
        val at30 = ThrowMotion.estimateVelocity(samples(3f,30))
        val at90 = ThrowMotion.estimateVelocity(samples(3f,90))
        record("release-velocity-independent-of-tracking-cadence", (at30-at90).length() < 0.01f, "30=$at30 90=$at90")
        val lowRate = ThrowMotion.estimateVelocity(listOf(ThrowMotion.Sample(Vector3.ZERO,1_000_000_000L),
            ThrowMotion.Sample(Vector3(0f,0f,-0.15f),1_050_000_000L)))
        record("two-valid-low-rate-frames-retain-throw-velocity", (lowRate-Vector3(0f,0f,-3f)).length() < 0.001f,
            "Two frames 50 ms apart: $lowRate")
        record("insufficient-release-history-has-no-impulse", ThrowMotion.estimateVelocity(emptyList()).length() == 0f &&
            ThrowMotion.estimateVelocity(samples(3f,90).take(2)).length() == 0f, "No invented launch when tracking history is insufficient")
        fun range(speed: Float, glideBonus: Float = 1f): Float {
            var velocity = Vector3(0f,speed * 0.18f,-speed * 0.984f)
            var position = Vector3(0f,1.5f,0f)
            repeat(720) {
                val before = velocity
                velocity = GlideMotion.velocity(before,PlaneType.CLASSIC,glideBonus,1f/90f)
                position += (before+velocity) * (0.5f/90f)
                if (position.y <= 0f) return -position.z
            }
            return -position.z
        }
        val ranges = listOf(1.5f,3f,5.5f).map(::range)
        record("three-strengths-produce-distinct-natural-ranges", ranges[0] > 3f &&
            ranges[1] > ranges[0] * 1.25f && ranges[2] > ranges[1] * 1.2f,
            "Same height/angle, mathematical free flight to ground (no rendered fake room): $ranges")
        record("glide-upgrade-improves-natural-range", range(3f,1.6f) > range(3f) * 1.1f,
            "base=${range(3f)} upgrade=${range(3f,1.6f)}")
        var energyPosition = Vector3(0f,1.5f,0f)
        var energyVelocity = Vector3(0f,1f,-5f)
        val initialEnergy = 0.5f * energyVelocity.length() * energyVelocity.length() + 9.81f * energyPosition.y
        var peakEnergy = initialEnergy
        repeat(180) {
            val before = energyVelocity
            energyVelocity = GlideMotion.velocity(before,PlaneType.CLASSIC,1f,1f/90f)
            energyPosition += (before+energyVelocity) * (0.5f/90f)
            peakEnergy = maxOf(peakEnergy,0.5f*energyVelocity.length()*energyVelocity.length()+9.81f*energyPosition.y)
        }
        val finalEnergy = 0.5f*energyVelocity.length()*energyVelocity.length()+9.81f*energyPosition.y
        record("lift-does-not-create-flight-energy", peakEnergy <= initialEnergy + 0.01f && finalEnergy < initialEnergy,
            "initial=$initialEnergy peak=$peakEnergy final=$finalEnergy")
    }
}
