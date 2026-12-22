package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.*
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Eleven checks; preset distance/contact totals are declared fixtures, not human records. */
internal object CatchSelfChecks {
    suspend fun run(record: (String,Boolean,Any) -> Unit) {
        record("flight-window-is-fourteen-seconds", GameConfig.PLANE_LIFETIME == 14f,
            "Longer opportunity window; real contact and scan boundaries still settle earlier")
        GameState.challengeIndex = FlightGoals.count
        for(right in listOf(false,true)) {
            HandState.right=null; HandState.left=null
            GameplayManager.spawnPlane(forceRespawn=true)
            val plane=checkNotNull(GameplayManager.getCurrentPlane())
            val tx=checkNotNull(plane.components[TransformComponent::class.java])
            val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
            tx.position += Vector3(0f,0.9f,0f)
            comp.isBeingHeld=false; comp.velocity=Vector3(0f,0f,-0.3f)
            GameplayManager.onPlaneReleased(plane)
            repeat(8) { SyntheticHands.feedHand(tx.position+Vector3(0.24f,0f,0f),true,right);delay(16) }
            record("$right-distant-hand-cannot-catch-flight", !comp.isBeingHeld && comp.catchCount==0 && !comp.hasHitMesh,
                "Moving real ECS aircraft;24cm pinch cannot remotely catch")
            val before=GameState.coins
            GameState.currentDistance=1.2f; comp.bounceCount=2
            repeat(10) { SyntheticHands.feedHand(tx.position,true,right);delay(16) }
            val caughtDistance=GameState.currentDistance
            record("$right-near-stable-pinch-catches-flight", comp.isBeingHeld && comp.caughtInFlight && comp.catchCount==1 &&
                GameState.planeGrabbed && GameState.coins==before,
                "Actual near-hand input catches aircraft; no early settlement or reward")
            val caught=tx.position
            repeat(8) { i -> SyntheticHands.feedHand(caught+Vector3(0f,(i+1)*0.012f,0f),true,right);delay(16) }
            record("$right-carrying-caught-plane-earns-no-distance", GameState.currentDistance==caughtDistance && GameState.coins==before,
                "Carrying moves the held paper, never the flight distance ledger")
            SyntheticHands.feedHand(tx.position,false,right)
            withTimeoutOrNull(1000) { while(comp.isBeingHeld && GameplayManager.getCurrentPlane()===plane) delay(5) }
            record("$right-rethrow-keeps-flown-distance-and-combo", !comp.isBeingHeld && !comp.caughtInFlight &&
                comp.bounceCount==2 && GameState.currentDistance>=caughtDistance && GameState.coins==before,
                "Rethrow continues actual route; preset two-contact fixture survives, coins remain unchanged")
            GameplayManager.onPlaneExpired(plane,FlightEnd.EXPIRED)
            val settled=GameState.coins
            GameplayManager.onPlaneExpired(plane,FlightEnd.EXPIRED)
            record("$right-catch-relay-settles-only-once", settled>before && GameState.coins==settled && GameState.lastBounceBonus==5,
                "Declared relay fixture settles once at terminal end; two-contact bonus5")
        }
        HandState.right=null;HandState.left=null
        GameplayManager.spawnPlane(forceRespawn=true)
    }
}
