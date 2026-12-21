package com.example.spatialpaperplane.data

/** Short, one-flight milestones; cumulative aircraft unlocks remain a separate progression. */
object FlightGoals {
    private val distances = listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f, 5f)
    private val rewards = listOf(3, 4, 5, 6, 8, 10, 12)
    val count: Int get() = distances.size
    fun target(index: Int): Float? = distances.getOrNull(index)
    fun reward(index: Int): Int = rewards.getOrElse(index) { 0 }
    fun isFirstThrow(distance: Float, launchSpeed: Float): Boolean =
        distance >= 0.25f && launchSpeed >= 0.4f
}
