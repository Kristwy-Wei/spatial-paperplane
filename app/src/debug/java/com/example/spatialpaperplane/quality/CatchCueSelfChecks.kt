package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

internal object CatchCueSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        record("catch-cue-requires-an-approaching-hand",CatchCueFx.approaching(Vector3.ZERO,Vector3(1f,0f,0f),Vector3(0.25f,0f,0f)),
            "A flying plane approaching a nearby hand invites a deliberate pinch")
        record("catch-cue-ignores-a-receding-plane",!CatchCueFx.approaching(Vector3.ZERO,Vector3(-1f,0f,0f),Vector3(0.25f,0f,0f)),
            "A receding plane does not emit a misleading catch cue")
        record("catch-cue-ignores-distant-hands",!CatchCueFx.approaching(Vector3.ZERO,Vector3(1f,0f,0f),Vector3(0.8f,0f,0f)),
            "Hands outside65cm cannot trigger the predicted near-hand cue")
        CatchCueFx.enabledInSelfTest=true
        try {
            GameplayManager.spawnPlane(forceRespawn=true)
            val plane=checkNotNull(GameplayManager.getCurrentPlane());val tx=checkNotNull(plane.components[TransformComponent::class.java])
            val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
            tx.position=LandingChallenge.airPosition ?: tx.position+Vector3(0f,0.4f,0f)
            val center=tx.position
            val direction=(listOf(LandingChallenge.airNormal)+(0 until 16).map {i ->
                val angle=i*Math.PI.toFloat()/8f
                Vector3(kotlin.math.cos(angle),0f,kotlin.math.sin(angle))
            }).first {RoomFlightPath.clear(center,center+it*0.65f,0.04f)}
            tx.quaternion=com.pico.spatial.core.math.Quat(Vector3.UP,kotlin.math.atan2(-direction.x,-direction.z))
            tx.position=center-tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
            val hand=tx.position+direction*0.30f
            comp.velocity=direction*2f;comp.isBeingHeld=false;GameState.lastLaunchSpeed=2f
            GameplayManager.onPlaneReleased(plane)
            val before=CathCueBaseline()
            var observed=false
            repeat(4) {SyntheticHands.feedHand(hand,false,true);delay(16)
                observed=observed || (GameState.catchCueActive && CatchCueFx.count()==1)}
            record("native-catch-cue-shows-halo-and-spatial-audio",(observed || CatchCueFx.activationRevision>before) && CatchCueFx.lastAudioValid,
                "Native approaching-hand halo created=${CatchCueFx.activationRevision>before}; observed=$observed; current=${CatchCueFx.count()}; audio=${CatchCueFx.lastAudioValid}")
            record("catch-cue-does-not-catch-or-propel-plane",!comp.isBeingHeld && !GameState.planeGrabbed &&
                CatchCueFx.purelyVisual() && !comp.hasHitMesh && Vector3.dot(comp.velocity,direction) in 1.2f..2.01f,
                "An open hand receives a visual cue without a grab or added flight force")
            HandState.publishFrame(null,null,android.os.SystemClock.elapsedRealtimeNanos());delay(40)
            record("lost-hand-clears-catch-cue",!GameState.catchCueActive && CatchCueFx.count()==0,
                "Tracking loss removes the invitation; pinch intent is still required")
        } finally {CatchCueFx.reset();GameplayManager.spawnPlane(forceRespawn=true)}
    }
    private fun CathCueBaseline(): Int=CatchCueFx.activationRevision
}
