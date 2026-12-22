package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.exp

/** Capture one rigid aim frame in the palm; opening fingertips cannot redefine it. */
internal object GripAim {
    /** Keep a held paper level; near-vertical finger poses cannot flip its heading. */
    fun comfortable(current: Quat,desired: Quat,dt: Float): Quat {
        val forward=desired.rotateVector(Vector3(0f,0f,-1f))
        val flat=Vector3(forward.x,0f,forward.z)
        val prior=current.rotateVector(Vector3(0f,0f,-1f))
        val heading=if(flat.length()>=0.3f)flat else Vector3(prior.x,0f,prior.z)
        val yaw=if(heading.length()>0.001f)atan2(-heading.x,-heading.z) else 0f
        val pitch=atan2(forward.y,flat.length().coerceAtLeast(0.3f)).coerceIn(-0.15f,0.30f)
        val target=Quat(Vector3.UP,yaw)*Quat(Vector3(1f,0f,0f),pitch)
        if(dt<0.1f && Vector3.dot(prior,target.rotateVector(Vector3(0f,0f,-1f)))>0.9996f)return current
        return Quat.slerp(current,target,(1f-exp(-dt/0.03f)).coerceIn(0f,1f))
    }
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
