package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.acos

/** Capture one rigid aim frame in the palm; opening fingertips cannot redefine it. */
internal object GripAim {
    fun rotationInPalm(pinchOffsetInPalm: Vector3): Quat {
        // The gap between two touching tips is too small to define a stable heading.
        // Palm-to-pinch defines the finger direction; degenerate input uses palm forward.
        if (pinchOffsetInPalm.length() < 0.02f) return Quat.identity()
        val forward = Vector3(0f, 0f, -1f)
        val aim = pinchOffsetInPalm / pinchOffsetInPalm.length()
        val dot = Vector3.dot(forward, aim).coerceIn(-1f, 1f)
        val axis = Vector3.cross(forward, aim)
        return if (axis.length() < 0.0001f) {
            if (dot < 0f) Quat(Vector3.UP, Math.PI.toFloat()) else Quat.identity()
        } else Quat(axis / axis.length(), acos(dot))
    }
}
