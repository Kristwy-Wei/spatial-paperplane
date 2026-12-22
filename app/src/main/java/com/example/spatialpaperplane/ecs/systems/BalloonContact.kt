package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt

/** Continuous nose-segment contact against an upright balloon, in plane-root meters. */
internal object BalloonContact {
    const val RADIUS = 0.14f
    const val FLOAT_AMPLITUDE = 0.045f
    private const val TIP_RADIUS = 0.025f

    fun fraction(start: Vector3, end: Vector3, center: Vector3): Float? {
        fun scaled(v: Vector3) = Vector3(v.x / (RADIUS + TIP_RADIUS),
            v.y / (RADIUS * 1.25f + TIP_RADIUS), v.z / (RADIUS + TIP_RADIUS))
        val offset = scaled(start - center)
        val delta = scaled(end - start)
        val c = Vector3.dot(offset, offset) - 1f
        if (!c.isFinite()) return null
        if (c <= 0f) return 0f
        val a = Vector3.dot(delta, delta)
        val b = 2f * Vector3.dot(offset, delta)
        if (!a.isFinite() || !b.isFinite() || a <= 0.00000001f) return null
        val discriminant = b * b - 4f * a * c
        if (!discriminant.isFinite() || discriminant < 0f) return null
        return ((-b - sqrt(discriminant)) / (2f * a)).takeIf { it in 0f..1f }
    }
}
