package com.example.spatialpaperplane.ecs.systems

/** Bounded visual magnification; physical contact and grasp sizes do not change. */
internal object AircraftVisibility {
    fun scale(distance: Float): Float = if(distance.isFinite())
        1f + ((distance - 1.4f) / 2.4f).coerceIn(0f,2f) else 1f
}
