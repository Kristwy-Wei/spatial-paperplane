package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/** Gravity, dissipative drag and lift perpendicular to airflow. No steering after release. */
internal object GlideMotion {
    private fun acceleration(v: Vector3, type: PlaneType, glideBonus: Float): Vector3 {
        val speed = v.length()
        val horizontal = sqrt(v.x * v.x + v.z * v.z)
        val gravity = Vector3(0f,-9.81f,0f)
        if (speed < 0.001f) return gravity
        val drag = v * (-type.drag * 0.045f * speed)
        if (horizontal < 0.001f) return gravity + drag
        val liftDirection = Vector3(-v.x * v.y / (horizontal * speed), horizontal / speed,
            -v.z * v.y / (horizontal * speed))
        val lift = (0.26f + type.glideLift * 0.3f) * glideBonus * horizontal * horizontal
        return gravity + drag + liftDirection * lift
    }

    fun velocity(v: Vector3, type: PlaneType, glideBonus: Float, dt: Float): Vector3 {
        val midpoint = v + acceleration(v, type, glideBonus) * (dt * 0.5f)
        return v + acceleration(midpoint, type, glideBonus) * dt
    }

    fun orientation(current: Quat, velocity: Vector3, dt: Float): Quat {
        val horizontal = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
        if (horizontal < 0.01f) return current
        val heading = Quat(Vector3.UP, atan2(-velocity.x, -velocity.z))
        val pitch = Quat(Vector3(1f, 0f, 0f), atan2(velocity.y, horizontal).coerceIn(-0.85f, 0.85f))
        return Quat.slerp(current, heading * pitch, (1f - exp(-5f * dt)).coerceIn(0f, 1f))
    }
}
