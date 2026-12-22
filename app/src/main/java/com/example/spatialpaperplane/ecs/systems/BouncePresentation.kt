package com.example.spatialpaperplane.ecs.systems

/** Brief contact slow motion; changes elapsed simulation time, never adds energy. */
internal object BouncePresentation {
    const val DURATION = 0.45f

    fun motionScale(age: Float): Float {
        val t = ((age - 0.10f) / 0.35f).coerceIn(0f, 1f)
        return 0.28f + 0.72f * t * t * (3f - 2f * t)
    }
}
