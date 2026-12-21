package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2

internal object AirRingSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        val zero=Vector3.ZERO;val normal=Vector3(0f,0f,1f)
        record("air-ring-crossing-detects-full-tip-path",AirRingContact.crosses(Vector3(0f,0f,1f),Vector3(0f,0f,-1f),zero,normal,0.38f),
            "A nose crosses the entire opening, including a long per-frame segment")
        record("air-ring-crossing-rejects-rim-miss",!AirRingContact.crosses(Vector3(0.5f,0f,1f),Vector3(0.5f,0f,-1f),zero,normal,0.38f),
            "Crossing outside the clear opening earns nothing")
        record("air-ring-parallel-or-stationary-path-rejected",!AirRingContact.crosses(Vector3(0f,0f,1f),Vector3(1f,0f,1f),zero,normal,0.38f) &&
            !AirRingContact.crosses(zero,zero,zero,normal,0.38f),"Tangential and stationary paths do not pass through")
        HandState.right=null;HandState.left=null
        GameplayManager.spawnPlane(forceRespawn=true)
        LandingChallenge.nextTarget()
        val prepared=LandingChallenge.prepare(force=true)
        val center=checkNotNull(LandingChallenge.airPosition)
        val gateNormal=LandingChallenge.airNormal
        record("air-ring-visible-above-measured-surface",prepared && center.y-LandingChallenge.target!!.position.y>=0.77f &&
            MeshScanManager.contains(center,GameplayManager.planeRoot),"Upright76cm ring is78cm above the measured real patch")
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        LandingChallenge.sweep(plane,center+gateNormal,center-gateNormal)
        record("held-aircraft-cannot-complete-air-ring",!LandingChallenge.passedThrough,"Carrying through the opening is ignored")
        val direction=gateNormal*-1f
        LandingChallenge.enabledInSelfTest=true
        tx.quaternion=Quat(Vector3.UP,atan2(-direction.x,-direction.z))
        tx.position=center+gateNormal*0.45f-tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
        comp.velocity=direction*2f;comp.isBeingHeld=false
        GameState.lastLaunchSpeed=2f
        GameplayManager.onPlaneReleased(plane)
        val crossed=withTimeoutOrNull(1500) { while(!LandingChallenge.passedThrough && !comp.hasHitMesh)delay(5);true }==true
        record("native-flight-through-air-ring-triggers-feedback",crossed && LandingChallenge.passedThrough && GameState.airRingCleared && !comp.hasHitMesh,
            "Actual clipped FlightSystem nose path; passed=${LandingChallenge.passedThrough}; end=${comp.endReason}")
        record("air-ring-success-has-gold-waves-rays-and-spatial-chime",AirRingFx.count()>0 && AirRingFx.rayCount()==36 &&
            AirRingFx.lastAudioValid && AirRingFx.lastAudioPosition?.let {(it-center).length()<0.001f}==true && AirRingFx.purelyVisual(),
            "Two golden shockwaves,36 light rays and valid native spatial chime; no colliders")
        GameState.challengeIndex=FlightGoals.count
        val coins=GameState.coins;val hits=GameState.landingHits
        val expected=1+FlightRewards.distanceCoins(GameState.currentDistance)+8
        GameplayManager.onPlaneExpired(plane)
        val first=GameState.coins
        GameplayManager.onPlaneExpired(plane)
        record("air-ring-awards-once-at-flight-end",first==CoinGrowth.add(coins,expected) && GameState.coins==first &&
            GameState.lastLandingHit && GameState.landingHits==hits+1,"Air-ring bonus8 included once with distance and base reward")
        delay(1250)
        record("air-ring-success-effect-cleans-up",AirRingFx.count()==0 && AirRingFx.rayCount()==0,
            "Success geometry and audio hosts removed after1.05seconds")
        LandingChallenge.nextTarget()
        record("next-air-ring-resets-success-cue",!LandingChallenge.passedThrough && !GameState.airRingCleared,
            "Fresh room target clears previous success cue")
        GameplayManager.spawnPlane(forceRespawn=true)
        LandingChallenge.enabledInSelfTest=false
    }
}
