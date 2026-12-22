package com.example.spatialpaperplane.data

/** Successive pops earn10,20,...60 points; later pops keep earning60. */
internal object BalloonRewards {
    fun nextPoints(popped: Int): Int = 10 * (popped.coerceIn(0, 5) + 1)

    fun points(popped: Int): Int {
        val n = popped.toLong().coerceAtLeast(0)
        val rising = n.coerceAtMost(6)
        return (5 * rising * (rising + 1) + (n - rising) * 60)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun coins(score: Int): Int = score.coerceAtLeast(0) / 10
}
