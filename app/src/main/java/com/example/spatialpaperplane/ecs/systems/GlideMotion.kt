package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/** Gravity, dissipative drag and lift perpendicular to airflow. No steering after release. */
internal object GlideMotion {
    private fun acceleration(v: Vector3, type: PlaneType, glideBonus: Float, forward: Vector3): Vector3 {
        val speed = v.length()
        val horizontal = sqrt(v.x * v.x + v.z * v.z)
        val gravity = Vector3(0f,-9.81f,0f)
        if (speed < 0.001f) return gravity
        // A paper wing resists broadside falling more than forward motion. Both drag
        // components dissipate energy; lift only redirects the existing airflow.
        val dragEfficiency = 1f / (1f + (glideBonus - 1f).coerceAtLeast(0f) * 0.5f)
        val drag = Vector3(-v.x * type.drag * 0.03f * speed * dragEfficiency,
            -v.y * (4.2f + type.glideLift * 2f) * kotlin.math.abs(v.y),
            -v.z * type.drag * 0.03f * speed * dragEfficiency)
        val liftDirection = if (horizontal < 0.03f) {
            if (v.y >= 0f) return gravity + drag
            // After a vertical stall, the level paper's nose catches the downward airflow.
            // Project perpendicular to velocity so there is no motor or fixed launch impulse.
            val projected = forward - v * (Vector3.dot(forward, v) / (speed * speed))
            if (projected.length() < 0.001f) return gravity + drag
            projected / projected.length()
        } else Vector3(-v.x * v.y / (horizontal * speed), horizontal / speed,
            -v.z * v.y / (horizontal * speed))
        val support = (0.915f + type.glideLift * 0.11f + 0.03f * (glideBonus - 1f)).coerceAtMost(0.993f)
        val lift = ((4.45f + type.glideLift * 2.64f) * glideBonus * speed * speed).coerceAtMost(9.81f * support)
        return gravity + drag + liftDirection * lift
    }

    fun velocity(v: Vector3, type: PlaneType, glideBonus: Float, dt: Float,
        forward: Vector3 = Vector3(0f, 0f, -1f)): Vector3 {
        val midpoint = v + acceleration(v, type, glideBonus, forward) * (dt * 0.5f)
        return v + acceleration(midpoint, type, glideBonus, forward) * dt
    }

    fun orientation(current: Quat, velocity: Vector3, dt: Float): Quat {
        val horizontal = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
        if (horizontal < 0.01f) return current
        val heading = Quat(Vector3.UP, atan2(-velocity.x, -velocity.z))
        val pitch = Quat(Vector3(1f, 0f, 0f), atan2(velocity.y, horizontal).coerceIn(-0.85f, 0.85f))
        return Quat.slerp(current, heading * pitch, (1f - exp(-5f * dt)).coerceIn(0f, 1f))
    }
}
