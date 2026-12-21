package com.example.spatialpaperplane.data

/** One settlement combines distance, consecutive measured contacts and optional goals. */
internal object FlightRewards {
    fun distanceCoins(meters: Float): Int = if (meters.isFinite())
        (meters.coerceAtLeast(0f).toDouble() * 2).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0

    /** Contacts earn2,3,4,...9 coins; later contacts keep earning9 each. */
    fun bounceCoins(count: Int): Int {
        val n = count.toLong().coerceAtLeast(0)
        val rising = n.coerceAtMost(8)
        return (rising * (rising + 3) / 2 + (n - rising) * 9)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun nextBounceCoins(currentCount: Int): Int = 2 + currentCount.coerceIn(0, 7)
}
