package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Color4

/** Combo feedback grows in detail and hue while keeping a small angle near the viewer. */
internal object ImpactFeedback {
    fun radius(distance: Float, count: Int): Float =
        minOf(0.10f + count.coerceIn(0, 5) * 0.012f,
            (if (distance.isFinite()) distance.coerceAtLeast(0.02f) else 0.02f) * 0.055f)

    fun particles(count: Int): Int = 80 + count.coerceIn(1, 5) * 16

    fun color(count: Int, alpha: Float = 1f): Color4 = when (count) {
        1 -> Color4(0.15f, 0.85f, 1f, alpha)
        2 -> Color4(1f, 0.80f, 0.15f, alpha)
        3 -> Color4(0.75f, 0.40f, 1f, alpha)
        4 -> Color4(1f, 0.35f, 0.65f, alpha)
        else -> Color4(1f, 0.50f, 0.12f, alpha)
    }
}
