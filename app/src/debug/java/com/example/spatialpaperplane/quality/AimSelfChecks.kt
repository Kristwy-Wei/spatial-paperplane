package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

/** Real-room curved prediction and unchanged actual flight/reward state. */
internal object AimSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        GameplayManager.spawnPlane(forceRespawn=true)
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val savedGrab=GameState.planeGrabbed;val savedReady=GameState.roomReady
        AimGuide.enabledInSelfTest=true
        try {
            GameState.planeGrabbed=false;AimGuide.update(force=true)
            record("idle-plane-has-no-planned-flight-overlay",AimGuide.count()==0,"The planning route appears only while deliberately holding the plane")
            val origin=tx.position
            val facing=tx.quaternion
            for(rise in listOf(0.10f,0.25f,0.40f)) {
                val start=origin+Vector3(0f,rise,0f)
                if(!MeshScanManager.contains(start,GameplayManager.planeRoot))continue
                for(i in 0 until 12) {
                    tx.position=start;tx.quaternion=facing*Quat(Vector3.UP,i*Math.PI.toFloat()/6f)
                    GameState.planeGrabbed=true;AimGuide.update(force=true)
                    if((AimGuide.current()?.points?.size ?: 0)>=4)break
                }
                if((AimGuide.current()?.points?.size ?: 0)>=4)break
            }
            val plan=AimGuide.current()
            record("held-plane-shows-curved-glide-planning-route",plan!=null && plan.points.size>=4 &&
                AimGuide.count()>=3 && GameState.aimHint.startsWith("参考"),"Native held preview: points=${plan?.points?.size}; stop=${plan?.end}")
            val points=plan?.points.orEmpty()
            val bends=points.zipWithNext().zipWithNext().any { (a,b) ->
                Vector3.cross(a.second.position-a.first.position,b.second.position-b.first.position).length()>0.000001f
            }
            record("planning-route-uses-gravity-and-glide-instead-of-straight-ray",bends && points.size>=4,
                "Future path bends under the same GlideMotion integration as real flight; bounces=${plan?.bounces}")
            // A known static hold permits an event-linked spatial capture, not a human gesture claim.
            delay(5000)
            val velocity=comp.velocity;val coins=GameState.coins;AimGuide.update(force=true)
            record("planning-is-read-only-with-no-force-or-reward",AimGuide.purelyVisual() && comp.velocity==velocity &&
                comp.isBeingHeld && GameState.coins==coins,"Preview targets and contacts never launch or score the actual aircraft")
            AimGuide.publishHandVelocity(Vector3(0f,0f,-2.4f),android.os.SystemClock.elapsedRealtimeNanos())
            AimGuide.update(force=true)
            record("planning-follows-recent-measured-launch-velocity",AimGuide.inputWasMeasured &&
                kotlin.math.abs(AimGuide.inputSpeed-2.4f)<0.001f,"Recent launch estimate replaces the labeled stationary reference")
            GameState.roomReady=false;AimGuide.update(force=true)
            record("planning-clears-when-room-is-unavailable",AimGuide.count()==0 && GameState.aimHint.isEmpty(),"No route is drawn over unavailable room data")
            GameState.roomReady=savedReady;GameState.planeGrabbed=false;AimGuide.update(force=true)
            record("planning-clears-on-release",AimGuide.count()==0 && GameState.aimHint.isEmpty(),"The player sees actual flight after releasing, with no steering")
        } finally {GameState.planeGrabbed=savedGrab;GameState.roomReady=savedReady;AimGuide.reset();GameplayManager.spawnPlane(forceRespawn=true)}
    }
}
