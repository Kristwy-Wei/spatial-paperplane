package com.example.spatialpaperplane.data

/** Paper plane archetype. Values influence glide/speed but keep them all playable. */
enum class PlaneType(
    val displayName: String,
    /** Multiplies measured release speed; never adds a fixed launch impulse. */
    val launchEfficiency: Float,
    /** Lift coefficient — higher = slower descent. */
    val glideLift: Float,
    /** Drag coefficient (higher = slows down faster). */
    val drag: Float,
    /** Visual scale factor for the 3D mesh we'll generate. */
    val visualScale: Float,
) {
    CLASSIC("经典纸飞机", 1f, 0.38f, 1.20f, 1.0f),
    GLIDER("滑翔机", 0.95f, 0.65f, 0.70f, 1.05f),
    JET("喷气式", 1.12f, 0.30f, 1.50f, 0.9f);

    val unlockDistance: Float get() = when (this) {
        CLASSIC -> 0f
        GLIDER -> 15f
        JET -> 50f
    }
}

/** Single upgrade entry — level-based with cost progression. */
enum class Upgrade(
    val displayName: String,
    /** Max level. */
    val maxLevel: Int,
    /** Cost(level n) = baseCost * n. */
    val baseCost: Int,
) {
    THROW_FORCE("投掷力度", 5, 30),
    GLIDE_DISTANCE("滑翔距离", 5, 40),
}

