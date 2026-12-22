package com.example.spatialpaperplane.data

/** Lifetime earnings drive automatic growth; changing planes or spending old coins cannot undo it. */
object CoinGrowth {
    private val milestones = listOf(40, 120, 240, 400, 600)
    fun level(earned: Int): Int = milestones.count { earned >= it }
    fun nextThreshold(earned: Int): Int? = milestones.firstOrNull { earned < it }
    fun planeAtLevel(level: Int): PlaneType = PlaneType.entries[level.coerceIn(0, PlaneType.entries.lastIndex)]
    fun threshold(type: PlaneType): Int = when (type) {
        PlaneType.CLASSIC -> 0
        PlaneType.GLIDER -> milestones[0]
        PlaneType.JET -> milestones[1]
        PlaneType.FLYING_WING -> milestones[2]
        PlaneType.CRUISER -> milestones[3]
    }
    fun add(earned: Int, reward: Int): Int =
        (earned.toLong().coerceAtLeast(0) + reward.toLong().coerceAtLeast(0)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun legacyEarnings(balance: Int, levels: Map<Upgrade, Int>): Int {
        val spent = Upgrade.entries.sumOf { upgrade ->
            val level = (levels[upgrade] ?: 0).coerceIn(0, upgrade.maxLevel).toLong()
            upgrade.baseCost.toLong() * level * (level + 1) / 2
        }
        return (balance.toLong().coerceAtLeast(0) + spent).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun progress(earned: Int): Float {
        val next = nextThreshold(earned) ?: return 1f
        val previous = milestones.lastOrNull { earned >= it } ?: 0
        return ((earned - previous).toFloat() / (next - previous)).coerceIn(0f, 1f)
    }
}
