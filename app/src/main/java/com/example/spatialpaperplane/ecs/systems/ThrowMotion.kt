package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.math.Vector3

/** Estimate release velocity from distinct tracked frames before the fingers open. */
internal object ThrowMotion {
    data class Sample(val position: Vector3, val timeNs: Long)

    fun estimateVelocity(samples: List<Sample>): Vector3 {
        if (samples.size < 2) return Vector3.ZERO
        val first = samples.first()
        val span = (samples.last().timeNs - first.timeNs) / 1_000_000_000f
        if (span < 0.025f) return Vector3.ZERO
        var weights = 0f
        var meanTime = 0f
        var meanPosition = Vector3.ZERO
        for (sample in samples) {
            val time = (sample.timeNs - first.timeNs) / 1_000_000_000f
            val weight = 1f + 3f * time / span
            weights += weight
            meanTime += time * weight
            meanPosition += (sample.position - first.position) * weight
        }
        meanTime /= weights
        meanPosition /= weights
        var covariance = Vector3.ZERO
        var variance = 0f
        for (sample in samples) {
            val time = (sample.timeNs - first.timeNs) / 1_000_000_000f
            val weight = 1f + 3f * time / span
            val centered = time - meanTime
            covariance += (sample.position - first.position - meanPosition) * (weight * centered)
            variance += weight * centered * centered
        }
        return if (variance > 0.000001f) covariance / variance else Vector3.ZERO
    }

    fun launchVelocity(handVelocity: Vector3, type: PlaneType, upgradeMultiplier: Float): Vector3 {
        val speed = handVelocity.length()
        if (speed < 0.2f) return Vector3.ZERO
        val launchSpeed = (speed * type.launchEfficiency * upgradeMultiplier).coerceAtMost(12f)
        return handVelocity * (launchSpeed / speed)
    }
}
