package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Twelve real-ECS input checks; neither head pose nor device tracking is injected. */
internal object InputIntentSelfChecks {
    suspend fun run(record: (String,Boolean,Any) -> Unit) {
        for (right in listOf(false,true)) {
            HandState.right = null; HandState.left = null
            GameplayManager.spawnPlane(forceRespawn = true)
            var plane = checkNotNull(GameplayManager.getCurrentPlane())
            var position = checkNotNull(plane.components[TransformComponent::class.java]).position
            val before = GameState.coins
            repeat(8) { SyntheticHands.feedHand(position + Vector3(0.24f,0f,0f),true,right);delay(16) }
            record("$right-distant-pinch-cannot-grab-or-launch", !GameState.planeGrabbed &&
                plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true && GameState.coins == before,
                "Pinch24cm from aircraft stays idle; balance unchanged")
            SyntheticHands.feedHand(position,true,right)
            delay(20)
            SyntheticHands.feedHand(position,false,right,repeatOpen=false)
            delay(50)
            record("$right-transient-pinch-cannot-grab", !GameState.planeGrabbed && GameState.coins == before,
                "Single20ms close pulse followed by opening does not acquire")
            GameplayManager.spawnPlane(forceRespawn = true)
            plane = checkNotNull(GameplayManager.getCurrentPlane())
            position = checkNotNull(plane.components[TransformComponent::class.java]).position
            repeat(10) { SyntheticHands.feedHand(position,true,right);delay(16) }
            record("$right-stable-near-pinch-grabs", GameState.planeGrabbed &&
                GameplayManager.getCurrentPlane() === plane, "Near pinch held across distinct tracking frames")
            SyntheticHands.feedHand(position,false,right,repeatOpen=false)
            delay(45)
            record("$right-single-open-frame-does-not-release", plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameplayManager.getCurrentPlane() === plane, "One open frame, even reread by ECS, cannot release")
            repeat(4) { SyntheticHands.feedHand(position,true,right);delay(16) }
            SyntheticHands.feedHand(position,false,right)
            withTimeoutOrNull(1000) { while(GameplayManager.getCurrentPlane()===plane)delay(5) }
            record("$right-stationary-opening-returns-without-flight", GameplayManager.getCurrentPlane()!==plane &&
                GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld==true &&
                GameState.coins==before && GameState.lastLaunchSpeed==0f, "Clear stationary opening returns the aircraft without flight, impulse or reward")
        }
        GameplayManager.spawnPlane(forceRespawn = true)
        val plane = checkNotNull(GameplayManager.getCurrentPlane())
        val position = checkNotNull(plane.components[TransformComponent::class.java]).position
        val global = GameplayManager.planeRoot.convertPositionTo(position,null)
        val invalid = HandPose(HandJoint.Index.entries.map { HandJoint(global,com.pico.spatial.core.math.Quat.identity(),it) })
        val tightPinch = HandPose(HandJoint.Index.entries.map {
            HandJoint(if(it == HandJoint.Index.PALM) global + Vector3(0f,0f,0.08f) else global,
                com.pico.spatial.core.math.Quat.identity(),it)
        })
        record("tight-real-shaped-pinch-remains-valid", HandState.pinchValue(tightPinch) == 1f,
            "Contacting fingertips with8cm palm separation remain valid; collapsed geometry is rejected")
        repeat(8) { HandState.publishFrame(invalid,null,SystemClock.elapsedRealtimeNanos());delay(16) }
        record("collapsed-hand-joints-cannot-grab", HandState.pinchValue(invalid) == null && !GameState.planeGrabbed &&
            plane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true,
            "Coincident thumb/index tracking data is invalid, not a maximum-strength pinch")
        HandState.right = null; HandState.left = null
        GameplayManager.spawnPlane(forceRespawn = true)
    }
}
