package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Vector3

/** A flying nose must cross the ring plane through its opening. */
internal object AirRingContact {
    fun crosses(start: Vector3, end: Vector3, center: Vector3, normal: Vector3, radius: Float): Boolean {
        val a = Vector3.dot(start - center, normal)
        val b = Vector3.dot(end - center, normal)
        val change = a - b
        if (kotlin.math.abs(change) < 0.00001f || a * b > 0f) return false
        val fraction = a / change
        if (fraction !in 0f..1f) return false
        val crossing = start + (end - start) * fraction - center
        val radial = crossing - normal * Vector3.dot(crossing, normal)
        return radial.length() <= (radius - 0.025f).coerceAtLeast(0f)
    }
}
