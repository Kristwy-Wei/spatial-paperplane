package com.example.spatialpaperplane.data

object GameConfig {
    const val LOG_TAG = "SpatialPaperPlane"

    /** Base hit reward; traveled horizontal meters add to this. */
    const val COINS_PER_HIT = 3

    /** How long (seconds) a paper plane keeps being simulated after release. */
    const val PLANE_LIFETIME = 8f

    /** After plane collides with mesh it respawns ready-to-throw. */
    const val RESPAWN_DELAY = 1.2f

    /** Hand-tracking pinch thresholds. */
    const val PINCH_GRAB_THRESHOLD = 0.7f
    const val PINCH_RELEASE_THRESHOLD = 0.4f

    /** Sample interval for release-velocity estimation (seconds). */
    const val VELOCITY_SAMPLE_WINDOW = 0.08f

    /** Collision group bits — use UInt as PICO SDK expects UInt. */
    const val GROUP_SPATIAL_MESH = 4u  // 1 << 2 (avoid 1u which is used by spatial-mesh-sample for GROUP_INTERACTION)
    const val GROUP_PAPER_PLANE = 2u  // 1 << 1
}
