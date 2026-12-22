package com.example.spatialpaperplane.ecs.components

import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.math.Vector3

enum class FlightEnd { MESH_HIT, SCAN_BOUNDARY, SCAN_CHANGED, EXPIRED }

/** Marks a flying paper plane and carries its per-flight state. */
class PaperPlaneComponent(
    var planeType: PlaneType,
    /** Seconds since release — used for lifetime/despawn. */
    var flightTime: Float = 0f,
    /** Has this plane already hit a mesh this flight? */
    var hasHitMesh: Boolean = false,
    /** Is it currently being held by the user's hand? */
    var isBeingHeld: Boolean = true,
    var velocity: Vector3 = Vector3.ZERO,
    var endReason: FlightEnd? = null,
    var bounceCount: Int = 0,
    var lastBounceTime: Float = -1f,
    var lastBounceNormal: Vector3 = Vector3.ZERO,
    var lastBouncePosition: Vector3 = Vector3.ZERO,
    var glideForward: Vector3 = Vector3(0f, 0f, -1f),
    var wingOpenFraction: Float = 0f,
    var visualTier: Int = 0,
    var reboundAge: Float = 1f,
    var caughtInFlight: Boolean = false,
    var catchCount: Int = 0,
    var balloonHitAge: Float = 1f,
) : Component() {
    override fun clone() = PaperPlaneComponent(planeType, flightTime, hasHitMesh, isBeingHeld,
        velocity, endReason, bounceCount, lastBounceTime, lastBounceNormal, lastBouncePosition, glideForward, wingOpenFraction, visualTier, reboundAge, caughtInFlight, catchCount, balloonHitAge)
}
