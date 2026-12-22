package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.atan2

/** Native held-nose sight, measured obstruction and unchanged flight/reward state. */
internal object AimSelfChecks {
    fun run(record: (String,Boolean,Any)->Unit) {
        GameplayManager.spawnPlane(forceRespawn=true)
        BalloonChallenge.enabledInSelfTest=true
        BalloonChallenge.prepare(force=true)
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val savedGrab=GameState.planeGrabbed;val savedReady=GameState.roomReady
        AimGuide.enabledInSelfTest=true
        try {
            GameState.planeGrabbed=false;AimGuide.update()
            record("idle-plane-has-no-aim-overlay",AimGuide.count()==0 && GameState.aimHint.isEmpty(),"Idle scene keeps the flight view clear")
            GameState.planeGrabbed=true
            var sight: AimGuide.Sight?=null
            for(i in 0 until 12) {
                tx.quaternion=Quat(Vector3.UP,i*Math.PI.toFloat()/6f);AimGuide.update();sight=AimGuide.current()
                if(sight!=null)break
            }
            record("held-plane-shows-native-crosshair-and-six-guide-points",sight!=null && AimGuide.count()==8 &&
                GameState.aimHint.isNotEmpty(),"Two crosshair bars plus six bounded direction points")
            val direction=tx.quaternion.rotateVector(Vector3(0f,0f,-1f))
            record("aim-guide-follows-current-nose-direction",sight?.let {
                val vector=it.end-it.start;vector.length()<=2.501f &&
                    Vector3.dot(vector/vector.length(),direction)>0.999f
            }==true,"World-space preview stays collinear with actual held nose, at most2.5m")
            val velocity=comp.velocity;val coins=GameState.coins;AimGuide.update()
            record("aim-helper-is-visual-without-launch-or-reward",AimGuide.purelyVisual() && comp.velocity==velocity &&
                comp.isBeingHeld && GameState.coins==coins,"No collider, force, auto-grab, throw or coin award")
            val center=BalloonChallenge.centers().firstOrNull()
            val target=center?.let {AimGuide.trace(it+Vector3(0f,0f,0.18f),Vector3(0f,0f,-1f))}
            record("aim-trace-recognizes-a-real-placed-balloon",target?.hint=="🎈 对准气球",
                "A native room ray and current target geometry identify the first balloon")
            GameState.roomReady=false;AimGuide.update()
            record("aim-clears-when-room-is-not-ready",AimGuide.count()==0 && GameState.aimHint.isEmpty(),"No stale sight over unavailable room data")
            GameState.roomReady=savedReady;GameState.planeGrabbed=false;AimGuide.update()
            record("aim-clears-on-release-and-reset",AimGuide.count()==0 && GameState.aimHint.isEmpty(),"The aiming overlay disappears before natural flight")
        } finally {AimGuide.enabledInSelfTest=false;BalloonChallenge.enabledInSelfTest=false;BalloonChallenge.clearTargets()
            GameState.planeGrabbed=savedGrab;GameState.roomReady=savedReady;AimGuide.reset()}
    }
}
