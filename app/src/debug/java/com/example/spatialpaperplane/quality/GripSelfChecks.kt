package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Real HandThrowSystem grip, wrist disturbance, movement and measured opening. */
internal object GripSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        GameplayManager.spawnPlane(forceRespawn=true)
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val start=tx.position
        fun feed(point: Vector3,closed: Boolean=true,rotation: Quat=Quat.identity()) {
            SyntheticHands.feedHand(point,closed,true,palmRotation=rotation,palmLocal=point-Vector3(0f,0.08f,0f))
        }
        try {
            repeat(9) {feed(start);delay(16)}
            record("comfortable-grip-centers-plane-at-pinch",GameState.planeGrabbed && comp.isBeingHeld &&
                (tx.position-start).length()<0.03f,"Native stable pinch puts the aircraft within3cm instead of a wing-length lever arm")
            val flexed=start+Vector3(0.012f,0.025f,0f)
            repeat(8) {SyntheticHands.feedHand(flexed,true,true,palmLocal=start-Vector3(0f,0.08f,0f));delay(16)}
            val contact=tx.position-tx.quaternion.rotateVector(Vector3(0f,-0.01f,0.015f))
            record("closed-finger-flex-keeps-aircraft-at-current-pinch",comp.isBeingHeld &&
                (contact-flexed).length()<0.002f && comp.velocity==Vector3.ZERO,
                "Stationary palm with2.5cm finger flex keeps the current fingertip midpoint attached; no launch energy")
            repeat(8) {feed(start);delay(16)}
            repeat(12) {feed(start,rotation=Quat(Vector3(1f,0f,0f),1.2f));delay(16)}
            val forward=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
            record("steep-wrist-pose-keeps-held-plane-easy-to-aim",comp.isBeingHeld && kotlin.math.abs(forward.y)<0.36f,
                "Held nose stays near level instead of following a near-vertical wrist: forward=$forward")
            repeat(10) {i ->feed(start,rotation=Quat(Vector3.UP,if(i%2==0)0.015f else -0.015f));delay(16)}
            val before=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
            repeat(10) {i ->feed(start,rotation=Quat(Vector3.UP,if(i%2==0)-0.015f else 0.015f));delay(16)}
            record("small-wrist-noise-does-not-swing-the-aircraft",Vector3.dot(before,tx.quaternion.rotateVector(Vector3(0f,0f,-1f)))>0.998f,
                "Small tracked yaw disturbances remain below a few degrees")
            val direction=listOf(Vector3(0f,0f,-1f),Vector3(1f,0f,0f),Vector3(-1f,0f,0f)).first {
                RoomFlightPath.clear(start,start+it*0.30f,0.03f)
            }
            repeat(6) {i ->feed(start+direction*((i+1)*0.035f));delay(16)}
            val point=start+direction*0.21f
            record("comfortable-grip-keeps-immediate-hand-translation",comp.isBeingHeld && (tx.position-point).length()<0.03f,
                "Only rotation is stabilized; aircraft translation follows the tracked pinch without lag")
            feed(point+direction*0.035f,false);delay(20);feed(point+direction*0.07f,false)
            withTimeoutOrNull(1000) {while(comp.isBeingHeld && GameplayManager.getCurrentPlane()===plane)delay(5)}
            val release=HandThrowSystem.releaseDiagnostics().lastOrNull()
            record("comfortable-grip-release-still-uses-real-measured-velocity",!comp.isBeingHeld &&
                GameState.lastLaunchSpeed>0.3f && release?.synthetic==true &&
                (release.launchVelocity-ThrowMotion.launchVelocity(release.handVelocity,comp.planeType,GameState.throwForceMultiplier())).length()<0.001f,
                "Measured launch remains independent of the reference planning speed")
        } finally {HandState.right=null;HandState.left=null;GameplayManager.spawnPlane(forceRespawn=true)}
    }
}
