package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2

internal object BankShotSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        val incoming=Vector3(1f,0f,0f);val normal=Vector3(-1f,0f,0f)
        record("bank-route-reflects-toward-real-room-interior",BankShotChallenge.reflected(incoming,normal)==normal,
            "Geometric reflection points away from the measured wall")
        val grazing=Vector3(0.6f,0f,0.8f);val reflected=BankShotChallenge.reflected(grazing,normal)
        record("bank-route-keeps-tangent-without-adding-energy",kotlin.math.abs(reflected.length()-grazing.length())<0.001f &&
            kotlin.math.abs(reflected.z-grazing.z)<0.001f,"Path planning reflection does not add motion or alter actual BounceMotion")
        BankShotChallenge.enabledInSelfTest=true
        BalloonChallenge.enabledInSelfTest=true
        try {
            GameplayManager.spawnPlane(forceRespawn=true);LandingChallenge.prepare(force=true)
            BalloonChallenge.prepare(force=true)
            val prepared=BankShotChallenge.prepare(force=true);val target=BankShotChallenge.target
            record("bank-marker-is-on-real-furniture-with-clear-exit",prepared && target!=null &&
                RoomFlightPath.clear(target.position+target.normal*0.14f,target.exit,0.04f),
                "Measured bank target=$target")
            record("bank-marker-does-not-create-a-virtual-obstacle",BankShotChallenge.root.getChildren().none {
                it.components[CollisionComponent::class.java]!=null
            } && target!=null,"Only the actual furniture collider can arm the challenge")
            if(target==null) {
                record("native-marked-furniture-bounce-arms-challenge",false,"No measured suitable bank target")
                record("bank-target-rewards-once-and-resets",false,"No measured suitable bank target")
                return
            }
            val plane=checkNotNull(GameplayManager.getCurrentPlane());val tx=checkNotNull(plane.components[TransformComponent::class.java])
            val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java]);val direction=target.incoming
            tx.quaternion=Quat(Vector3.UP,atan2(-direction.x,-direction.z))
            tx.position=target.position-direction*0.35f-tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
            comp.velocity=direction*2.2f;comp.isBeingHeld=false;GameState.lastLaunchSpeed=2.2f
            GameplayManager.onPlaneReleased(plane)
            withTimeoutOrNull(1500) {while(comp.bounceCount==0 && !comp.hasHitMesh)delay(5)}
            record("native-marked-furniture-bounce-arms-challenge",comp.bounceCount>0 && BankShotChallenge.armed,
                "Native tip contact: bounces=${comp.bounceCount}; armed=${BankShotChallenge.armed}; end=${comp.endReason}")
            BankShotChallenge.onTarget(false);val first=GameState.bankShotBonus
            BankShotChallenge.onTarget(false);BankShotChallenge.onTarget(true);val upgraded=GameState.bankShotBonus
            BankShotChallenge.newRound()
            record("bank-target-rewards-once-and-resets",first==6 && upgraded==10 && GameState.bankShotBonus==0 && !BankShotChallenge.armed,
                "Native-contact reward callbacks: balloon6, ring10 total maximum; no duplicate addition; fresh round resets")
        } finally {BankShotChallenge.enabledInSelfTest=false;BalloonChallenge.enabledInSelfTest=false;
            BankShotChallenge.newRound();GameplayManager.spawnPlane(forceRespawn=true)}
    }
}
