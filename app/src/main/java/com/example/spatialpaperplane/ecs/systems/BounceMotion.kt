package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Dissipative reflection from a measured contact; flat surfaces end the flight. */
internal object BounceMotion {
    data class Response(val velocity: Vector3, val normal: Vector3)

    fun reflect(velocity: Vector3, contactNormal: Vector3, bounceCount: Int,
        variation: Float): Response? {
        val speed = velocity.length()
        val normalLength = contactNormal.length()
        if (!speed.isFinite() || !normalLength.isFinite() || normalLength < 0.01f ||
            speed < 0.8f || bounceCount >= 2) return null
        val normal = contactNormal / normalLength
        // Floors, tabletops and ceilings settle; walls and furniture edges can reflect.
        if (abs(normal.y) >= 0.65f) return null
        val incident = Vector3.dot(velocity, normal)
        if (incident >= -0.12f) return null
        val random = variation.coerceIn(0f, 1f)
        val tangent = velocity - normal * incident
        val reflected = tangent * (0.80f + 0.08f * random) -
            normal * incident * (0.56f + 0.12f * random)
        // +/- 5 degrees around the surface normal preserves the outward component.
        val varied = Quat(normal, (random - 0.5f) * 0.1745f).rotateVector(reflected)
        if (varied.length() < 0.45f) return null
        return Response(varied, normal)
    }
}
