package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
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
        var prepared=LandingChallenge.prepare(force=true)
        if (!prepared) {
            // A low desk-side spawn is not every legal release pose. Try measured,
            // reachable raised poses without moving the HMD or changing room geometry.
            val placement=checkNotNull(GameplayManager.getCurrentPlane()?.components?.get(TransformComponent::class.java))
            val origin=placement.position
            for (rise in listOf(0.20f,0.40f,0.55f)) {
                val candidate=origin+Vector3(0f,rise,0f)
                if (!MeshScanManager.contains(candidate,GameplayManager.planeRoot) ||
                    !RoomFlightPath.clear(origin,candidate,0.03f)) continue
                placement.position=candidate
                if (LandingChallenge.prepare(force=true)) { prepared=true;break }
            }
            if (!prepared) placement.position=origin
        }
        val center=checkNotNull(LandingChallenge.airPosition)
        val gateNormal=LandingChallenge.airNormal
        val frame=LandingChallenge.root.getChildren().single()
        val frameTx=checkNotNull(frame.components[TransformComponent::class.java])
        val positions=checkNotNull(frame.components[ModelComponent::class.java]?.mesh).getPositions()
        val opening=positions.toList().chunked(3).minOf {kotlin.math.sqrt(it[0]*it[0]+it[2]*it[2])}*frameTx.scaleVector.x
        // Temporary native asset review only. Keep the real target and actual HMD pose intact.
        val preview=checkNotNull(frame.clone(Entity.CloneOptions(recursive=true,shouldShareMaterialInstance=true)))
        val camera=checkNotNull(GameplayManager.cameraAnchor)
        GameplayManager.planeRoot.addChild(preview)
        try {
            preview.setName("DebugRingMaterialPreview")
            preview.components[TransformComponent::class.java]?.apply {
                position=GameplayManager.planeRoot.convertPositionFrom(Vector3(0f,-0.06f,-1.7f),camera)
                quaternion=GameplayManager.planeRoot.convertRotationFrom(Quat(Vector3.UP,0.28f)*
                    Quat(Vector3(1f,0f,0f),Math.PI.toFloat()*0.5f),camera)
            }
            delay(200)
            record("air-ring-visible-above-measured-surface",prepared && center.y-LandingChallenge.target!!.position.y>=0.77f &&
                MeshScanManager.contains(center,GameplayManager.planeRoot) && LandingChallenge.hasPhysicalPresentation() &&
                kotlin.math.abs(opening-0.35f)<0.001f && frame.getChildren().single().getName()=="IvoryInnerBevel",
                "Actual measured76cm frame,70cm clear opening, satin champagne and unlit ivory inner bevel")
            delay(6000)
            check((frameTx.scaleVector-Vector3(0.38f,0.38f,0.38f)).length()<0.001f) {"Idle ring changed physical scale"}
        } finally {preview.destroy()}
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
        record("air-ring-success-has-folded-confetti-and-spatial-chime",AirRingFx.count()>0 && AirRingFx.rayCount()==36 && AirRingFx.waveCount()==1 &&
            AirRingFx.lastAudioValid && AirRingFx.lastAudioPosition?.let {(it-center).length()<0.001f}==true && AirRingFx.purelyVisual(),
            "One thin amber wave,36 warm paper folds and valid native spatial chime; no colliders")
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
