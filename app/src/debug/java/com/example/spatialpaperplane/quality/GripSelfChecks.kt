package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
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
        val directions=listOf(Vector3(0f,0f,-1f),Vector3(1f,0f,0f),Vector3(-1f,0f,0f),
            Vector3(0f,0f,1f),Vector3.UP)
        val origin=tx.position
        val start=listOf(0f,0.20f,0.40f,0.55f).map {origin+Vector3(0f,it,0f)}.first { point ->
            MeshScanManager.contains(point,GameplayManager.planeRoot) &&
                directions.any {RoomFlightPath.clear(point,point+it*0.30f,0.03f)}
        }
        tx.position=start
        val startForward=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
        fun contact() = plane.convertPositionTo(GeneratedPlaneModels.gripPosition(comp.planeType),GameplayManager.planeRoot)
        fun feed(point: Vector3,closed: Boolean=true,rotation: Quat=Quat.identity()) {
            SyntheticHands.feedHand(point,closed,true,palmRotation=rotation,palmLocal=point-Vector3(0f,0.08f,0f))
        }
        try {
            repeat(9) {feed(start);delay(16)}
            record("grip-places-real-fuselage-surface-at-pinch",GameState.planeGrabbed && comp.isBeingHeld &&
                (contact()-start).length()<0.002f,"Native stable pinch attaches the measured fuselage underside within2mm")
            record("grabbing-preserves-visible-nose-heading",Vector3.dot(startForward,
                tx.quaternion.rotateVector(Vector3(0f,0f,-1f)))>0.999f,
                "Acquisition preserves the aircraft orientation instead of snapping to a palm-to-pinch vector")
            val flexed=start+Vector3(0.012f,0.025f,0f)
            repeat(8) {SyntheticHands.feedHand(flexed,true,true,palmLocal=start-Vector3(0f,0.08f,0f));delay(16)}
            record("closed-finger-flex-keeps-aircraft-at-current-pinch",comp.isBeingHeld &&
                (contact()-flexed).length()<0.002f && comp.velocity==Vector3.ZERO,
                "Stationary palm with2.5cm finger flex keeps the current fingertip midpoint attached; no launch energy")
            repeat(8) {feed(start);delay(16)}
            repeat(12) {feed(start,rotation=Quat(Vector3(1f,0f,0f),1.2f));delay(16)}
            val forward=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
            record("steep-wrist-pose-retains-rigid-contact",comp.isBeingHeld &&
                Vector3.dot(forward,Quat(Vector3(1f,0f,0f),1.2f).rotateVector(startForward))>0.999f &&
                (contact()-start).length()<0.002f,
                "Deliberate pitch stays attached without flattening the airframe: forward=$forward")
            repeat(10) {i ->feed(start,rotation=Quat(Vector3.UP,if(i%2==0)0.015f else -0.015f));delay(16)}
            val before=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
            repeat(10) {i ->feed(start,rotation=Quat(Vector3.UP,if(i%2==0)-0.015f else 0.015f));delay(16)}
            record("small-wrist-noise-does-not-swing-the-aircraft",Vector3.dot(before,tx.quaternion.rotateVector(Vector3(0f,0f,-1f)))>0.998f,
                "Small tracked yaw disturbances remain below a few degrees")
            val direction=directions.first {
                RoomFlightPath.clear(start,start+it*0.30f,0.03f)
            }
            repeat(6) {i ->feed(start+direction*((i+1)*0.035f));delay(16)}
            val point=start+direction*0.21f
            record("grip-keeps-immediate-hand-translation",comp.isBeingHeld && (contact()-point).length()<0.002f,
                "The actual fuselage grip follows the tracked pinch without position lag")
            feed(point+direction*0.035f,false);delay(20);feed(point+direction*0.07f,false)
            withTimeoutOrNull(1000) {while(comp.isBeingHeld && GameplayManager.getCurrentPlane()===plane)delay(5)}
            val release=HandThrowSystem.releaseDiagnostics().lastOrNull()
            record("comfortable-grip-release-still-uses-real-measured-velocity",!comp.isBeingHeld &&
                GameState.lastLaunchSpeed>0.3f && release?.synthetic==true &&
                (release.launchVelocity-ThrowMotion.launchVelocity(release.handVelocity,comp.planeType,GameState.throwForceMultiplier())).length()<0.001f,
                "Measured launch remains independent of the reference planning speed")
            runReleaseIntent(record)
        } finally {HandState.right=null;HandState.left=null;GameplayManager.spawnPlane(forceRespawn=true)}
    }

    private suspend fun runReleaseIntent(record: (String,Boolean,Any)->Unit) {
        GameplayManager.spawnPlane(forceRespawn=true)
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val point=tx.position
        val palm=point-Vector3(0f,0.08f,0f)
        fun feed(strength: Float=1f,rotation: Quat=Quat.identity(),time: Long?=null) {
            SyntheticHands.feedHand(point,true,true,palmRotation=rotation,pinchStrength=strength,
                palmLocal=palm,frameTimeNs=time ?: android.os.SystemClock.elapsedRealtimeNanos(),repeatOpen=false)
        }
        repeat(9) {feed();delay(16)}
        val releaseCount=HandThrowSystem.releaseDiagnostics().size
        feed(0f);delay(20);feed();delay(20)
        record("one-opening-frame-cannot-release-plane",GameplayManager.getCurrentPlane()===plane && comp.isBeingHeld,
            "A transient fully open measurement followed by a closed pinch leaves the aircraft attached")
        feed(0f);delay(16);feed(0f);delay(16);feed();delay(20)
        record("two-opening-frames-cannot-release-plane",GameplayManager.getCurrentPlane()===plane && comp.isBeingHeld,
            "Two distinct open samples shorter than45ms cannot trigger a launch")
        repeat(10) {feed(0.25f);delay(16)}
        record("relaxed-pinch-does-not-launch-aircraft",GameplayManager.getCurrentPlane()===plane && comp.isBeingHeld,
            "39mm fingertip separation is relaxed holding, not clear release")
        repeat(12) {i->feed(rotation=Quat(Vector3.UP,i*0.06f));delay(16)}
        record("stationary-palm-aiming-adds-no-throw-speed",comp.isBeingHeld &&
            HandThrowSystem.releaseDiagnostics().size==releaseCount,"Wrist-only aiming remains a held aircraft")
        val repeated=android.os.SystemClock.elapsedRealtimeNanos()
        repeat(5) {feed(0f,time=repeated);delay(16)}
        record("repeated-frame-is-not-release-confirmation",GameplayManager.getCurrentPlane()===plane && comp.isBeingHeld,
            "Repeating one open tracking frame for80ms cannot meet distinct-frame confirmation")
        feed();delay(20)
        repeat(5) {feed(0f);delay(16)}
        record("opening-without-throw-returns-plane-without-flight",GameplayManager.getCurrentPlane()!==plane &&
            GameState.lastLaunchSpeed==0f && HandThrowSystem.releaseDiagnostics().size==releaseCount,
            "Clear opening with a stationary palm returns the plane and never starts flight or rewards")
    }
}
