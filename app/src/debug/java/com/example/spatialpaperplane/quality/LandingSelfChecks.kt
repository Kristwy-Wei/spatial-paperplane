package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.sqrt

/** Eight current goal checks; floor landings alone are no longer a gold-ring reward. */
internal object LandingSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit,snapshot: ()->JSONObject) {
        HandState.publishFrame(null,null,SystemClock.elapsedRealtimeNanos())
        GameplayManager.switchPlane(PlaneType.CLASSIC)
        GameplayManager.spawnPlane(forceRespawn=true)
        LandingChallenge.nextTarget()
        val ready=LandingChallenge.prepare(force=true)
        val target=checkNotNull(LandingChallenge.target) {LandingChallenge.searchSummary}
        val center=checkNotNull(LandingChallenge.airPosition)
        val root=GameplayManager.planeRoot
        val camera=checkNotNull(GameplayManager.cameraAnchor)
        val relative=center-root.convertPositionFrom(Vector3.ZERO,camera)
        record("gold-ring-uses-measured-distant-room-space",ready && target.supportIds.isNotEmpty() &&
            MeshScanManager.contains(center,root) && sqrt(relative.x*relative.x+relative.z*relative.z)>=2.35f,
            "Measured support and air clearance; horizontal distance=${sqrt(relative.x*relative.x+relative.z*relative.z)}")
        record("gold-ring-marker-has-no-virtual-collider",LandingChallenge.root.getChildrenCount()==1 &&
            LandingChallenge.root.getChildren().none {it.components[CollisionComponent::class.java]!=null},
            "Metal ring is a flight target; all obstacles remain actual room Mesh")
        record("gold-ring-is-satin-metal-without-idle-emission",LandingChallenge.hasPhysicalPresentation(),
            "Native bevel normals, satin champagne metal and warm ivory coating, zero idle emission; actual MR lighting")
        LandingChallenge.beginFlight()
        record("floor-contact-alone-does-not-award-gold-ring",!LandingChallenge.settle(target.position+Vector3(0f,0.05f,0f),1f,1f),
            "A floor contact near the old marker cannot award an unseen goal")
        LandingChallenge.beginFlight()
        val initial=checkNotNull(GameplayManager.getCurrentPlane())
        val normal=LandingChallenge.airNormal
        LandingChallenge.enabledInSelfTest=true
        try {
            LandingChallenge.sweep(initial,center+normal,center-normal)
            record("held-plane-cannot-trigger-gold-ring",!LandingChallenge.passedThrough,
                "An actively held aircraft cannot complete passage")
            record("off-center-flight-path-misses-gold-ring",!AirRingContact.crosses(center+normal+Vector3(0f,0.5f,0f),
                center-normal+Vector3(0f,0.5f,0f),center,normal,0.35f),"A flight above the tube's opening earns nothing")
            for(right in listOf(false,true)) {
                GameState.upgrades.clear()
                GameplayManager.spawnPlane(forceRespawn=true)
                LandingChallenge.beginFlight()
                val plane=checkNotNull(GameplayManager.getCurrentPlane())
                val tx=checkNotNull(plane.components[TransformComponent::class.java])
                val direction=normal*-1f
                val heading=Quat(Vector3.UP,atan2(-direction.x,-direction.z))
                val start=center+normal*0.90f-heading.rotateVector(NoseContact.offset(PlaneType.CLASSIC))
                tx.position=start;tx.quaternion=heading
                GameplayManager.refreshRoomReadiness()
                repeat(8) {SyntheticHands.feedHand(start,true,right,palmRotation=heading);delay(16)}
                val moveStart=SystemClock.elapsedRealtimeNanos()
                var sampleTime=moveStart
                while(sampleTime-moveStart<180_000_000L) {
                    val moved=2f*(sampleTime-moveStart)/1_000_000_000f
                    SyntheticHands.feedHand(start+direction*moved,true,right,palmRotation=heading,frameTimeNs=sampleTime)
                    delay(16);sampleTime=SystemClock.elapsedRealtimeNanos()
                }
                val moved=2f*(sampleTime-moveStart)/1_000_000_000f
                SyntheticHands.feedHand(start+direction*moved,false,right,palmRotation=heading,frameTimeNs=sampleTime)
                val crossed=withTimeoutOrNull(1500) {
                    while(!LandingChallenge.passedThrough && plane.components[PaperPlaneComponent::class.java]?.hasHitMesh!=true)delay(5)
                    true
                }==true
                record("real-hand-air-ring-passage-$right",crossed && LandingChallenge.passedThrough && GameState.airRingCleared &&
                    GameState.lastLaunchSpeed in 1.5f..2.6f,snapshot())
                GameplayManager.onPlaneExpired(plane)
                HandState.publishFrame(null,null,SystemClock.elapsedRealtimeNanos())
            }
        } finally {LandingChallenge.enabledInSelfTest=false;GameplayManager.spawnPlane(forceRespawn=true)}
    }
}
