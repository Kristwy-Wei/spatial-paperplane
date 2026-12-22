package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2

internal object RouteSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        HandState.publishFrame(null,null,android.os.SystemClock.elapsedRealtimeNanos())
        BalloonChallenge.enabledInSelfTest=true
        try {
            GameplayManager.spawnPlane(forceRespawn=true)
            // Choose a measured route from the current room and head location; the
            // next bearing alone may intentionally produce a bank-shot-only ring.
            var prepared=false
            for (attempt in 0 until 12) {
                LandingChallenge.nextTarget()
                if (!LandingChallenge.prepare(force=true)) continue
                BalloonChallenge.prepare(force=true)
                if (BalloonChallenge.routeOrigins().size>=3) {prepared=true;break}
            }
            val points=BalloonChallenge.routeOrigins()
            val goal=checkNotNull(LandingChallenge.airPosition)
            record("route-links-at-least-three-balloons-to-gold-ring",prepared && points.size in 3..7,
                "${BalloonChallenge.searchSummary}; routeTargets=${points.size}")
            record("route-balloons-clear-real-furniture",points.size>=3 && points.all(BalloonChallenge::placementClear),
                "Complete floating balloon envelopes lie in measured clearance")
            record("route-segments-have-measured-flight-coverage",points.size>=3 && points.zipWithNext().all {
                RoomFlightPath.clear(it.first,it.second)
            } && RoomFlightPath.clear(points.last(),goal),"Every connecting flight segment clears real colliders and scan gaps")
            record("route-points-progress-toward-gold-ring",points.size>=3 && points.map {(goal-it).length()}.zipWithNext().all {
                it.first>it.second+0.10f
            },"Ordered warm targets lead toward the distant metal ring")
            record("route-arrows-and-balloons-have-no-collider",BalloonChallenge.purelyVisual(),
                "Route guide arrows are visual; launch and aerodynamic forces remain unchanged")
            record("route-hud-count-matches-rendered-targets",GameState.routeTargetCount==points.size && GameState.currentRoutePops==0,
                "One flight owns the measured route count")
            if (!prepared) {
                record("native-flight-pops-connected-balloon-route",false,"No measured three-balloon route found in this room")
                record("new-flight-clears-route-progress",false,"No route available for the fixture")
                return
            }
            val plane=checkNotNull(GameplayManager.getCurrentPlane());val tx=checkNotNull(plane.components[TransformComponent::class.java])
            val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
            val direction=(points.last()-points.first())/(points.last()-points.first()).length()
            tx.quaternion=Quat(Vector3.UP,atan2(-direction.x,-direction.z))
            tx.position=points.first()-direction*0.28f-tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
            comp.velocity=direction*4f;comp.isBeingHeld=false;GameState.lastLaunchSpeed=4f
            GameplayManager.onPlaneReleased(plane)
            withTimeoutOrNull(1800) {while(GameState.currentRoutePops<points.size && !comp.hasHitMesh)delay(5)}
            record("native-flight-pops-connected-balloon-route",GameState.currentRoutePops==points.size && GameState.interactionBonus()==4,
                "Actual FlightSystem route pops=${GameState.currentRoutePops}/${points.size}; end=${comp.endReason}")
            GameplayManager.onPlaneExpired(plane)
            GameplayManager.spawnPlane(forceRespawn=true)
            record("new-flight-clears-route-progress",GameState.currentRoutePops==0 && GameState.interactionBonus()==0,
                "A new plane resets route completion while preserving earned player coins")
        } finally {BalloonChallenge.enabledInSelfTest=false;BalloonChallenge.clearTargets();GameplayManager.spawnPlane(forceRespawn=true)}
    }
}
