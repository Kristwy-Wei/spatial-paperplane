package com.example.spatialpaperplane.data

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose

/**
 * Thread-safe holder for the latest hand-tracking data.
 *
 * The Composable layer owns the single HandTrackingProvider and publishes a complete
 * immutable hand frame from dataFlow. ECS systems read from it inside update().
 *
 * We intentionally compute pinch ourselves from raw joint positions instead
 * of relying on HandPinch — the OS gesture submodule isn't producing pinch
 * data on this firmware (rpReady/lpReady always false), even though raw hand
 * joint data flows perfectly.
 */
object HandState {

    data class Frame(val right: HandPose?, val left: HandPose?, val timeNs: Long)
    @Volatile private var latestFrame = Frame(null,null,0L)
    @Volatile var hasRight: Boolean = false
    @Volatile var hasLeft: Boolean = false

    fun snapshot(): Frame = latestFrame

    fun publishFrame(right: HandPose?, left: HandPose?, timeNs: Long) {
        hasRight = right != null
        hasLeft = left != null
        latestFrame = Frame(right,left,timeNs)
    }

    // Keep debug harness setters compatible; real tracking publishes both hands and time together.
    var right: HandPose?
        get() = latestFrame.right
        set(value) { val frame = latestFrame; publishFrame(value,frame.left,frame.timeNs) }
    var left: HandPose?
        get() = latestFrame.left
        set(value) { val frame = latestFrame; publishFrame(frame.right,value,frame.timeNs) }
    var lastFrameNs: Long
        get() = latestFrame.timeNs
        set(value) { val frame = latestFrame; publishFrame(frame.right,frame.left,value) }
    /** Set only by the debug-source-set regression harness. */
    @Volatile var testInput: Boolean = false

    /** Distance between index tip and thumb tip → fully pinched (m). */
    private const val PINCH_CLOSED_M = 0.012f
    /** Distance → fully open (m). */
    private const val PINCH_OPEN_M = 0.048f

    /**
     * Compute pinch strength [0..1] by measuring index-tip to thumb-tip distance.
     * Returns null if the hand has no joints (missing frame).
     */
    fun pinchValue(hand: HandPose): Float? {
        // Use hand.joint(Index) — foundation-layer handJoints list may not be
        // sorted by ordinal, so raw ordinal indexing is unreliable.
        val thumb = runCatching { hand.joint(HandJoint.Index.THUMB_TIP).position }.getOrNull() ?: return null
        val index = runCatching { hand.joint(HandJoint.Index.INDEX_TIP).position }.getOrNull() ?: return null
        val d = distance(thumb, index)
        if (!d.isFinite()) return null
        val palm = runCatching { hand.joint(HandJoint.Index.PALM).position }.getOrNull() ?: return null
        if (d < 0.002f && distance(palm,thumb) < 0.01f) return null
        return when {
            d <= PINCH_CLOSED_M -> 1.0f
            d >= PINCH_OPEN_M   -> 0.0f
            else -> 1.0f - (d - PINCH_CLOSED_M) / (PINCH_OPEN_M - PINCH_CLOSED_M)
        }
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    }
}
