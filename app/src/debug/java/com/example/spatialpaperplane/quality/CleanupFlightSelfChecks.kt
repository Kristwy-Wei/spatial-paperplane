package com.example.spatialpaperplane.quality

import android.os.SystemClock
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.*
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*
import org.json.JSONObject

internal object CleanupFlightSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, snapshot: () -> JSONObject) {
        GameplayManager.spawnPlane(forceRespawn = true)
        val plane = GameplayManager.getCurrentPlane()!!
        val start = plane.components[TransformComponent::class.java]!!.position
        repeat(8) { SyntheticHands.feedHand(start, true, true); delay(16) }
        HandState.right = null; HandState.left = null
        delay(750)
        record("lost-hand-cancels-without-launch", GameplayManager.getCurrentPlane() !== plane &&
            GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true, snapshot())
        val outsidePlane = checkNotNull(GameplayManager.getCurrentPlane())
        val inside = checkNotNull(outsidePlane.components[TransformComponent::class.java]).position
        val coinsBeforeOutside = GameState.coins
        repeat(8) { SyntheticHands.feedHand(inside, true, true); delay(16) }
        repeat(3) { SyntheticHands.feedHand(Vector3(100f, 100f, 100f), true, true); delay(16) }
        SyntheticHands.feedHand(Vector3(100f, 100f, 100f), false, true)
        delay(50)
        record("outside-scan-release-is-cancelled", GameplayManager.getCurrentPlane() !== outsidePlane &&
            GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true &&
            GameState.coins == coinsBeforeOutside, snapshot())

        GameplayManager.switchPlane(PlaneType.CLASSIC)
        delay(100)
        BounceSelfChecks.run(record)
        GameplayManager.spawnPlane(forceRespawn = true)
        val touching = checkNotNull(GameplayManager.getCurrentPlane())
        val touchingTx = checkNotNull(touching.components[TransformComponent::class.java])
        val touchingComp = checkNotNull(touching.components[PaperPlaneComponent::class.java])
        val touchingStart = touchingTx.position
        repeat(8) { SyntheticHands.feedHand(touchingStart, true, true); delay(16) }
        val contact = GameplayManager.planeRoot.scene!!.rayCast(touchingStart + Vector3(0f,0.65f,0f),
            Vector3(0f,-1f,0f), 4f, CollisionCastHitMode.NEAREST,
            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), GameplayManager.planeRoot).results.first()
        check(MeshScanManager.isRoomMesh(contact.entity))
        val contactGrip = contact.position - NoseContact.offset(PlaneType.CLASSIC) + Vector3(0f,
            NoseContact.size(PlaneType.CLASSIC).y * 0.5f - 0.005f, 0f)
        // Carry the hand continuously; teleporting to the surface correctly triggers
        // the discontinuous-tracking guard rather than a physical contact release.
        repeat(20) { i ->
            SyntheticHands.feedHand(touchingStart + (contactGrip + Vector3(0f,0.08f,0f) - touchingStart) * ((i + 1) / 20f), true, true)
            delay(16)
        }
        repeat(4) { i -> SyntheticHands.feedHand(contactGrip+Vector3(0f,(3-i)*0.02f,0f),true,true);delay(16) }
        SyntheticHands.feedHand(contactGrip, false, true)
        val contactSettled = withTimeoutOrNull(1000) { while (!touchingComp.hasHitMesh) delay(10); true } == true
        record("held-contact-release-stops-at-mesh", contactSettled && touchingComp.endReason == FlightEnd.MESH_HIT,
            "${contact.entity.getName()} ${GameState.lastResult}; rejection=${GameplayManager.lastThrowRejection}; " +
                "samePlane=${GameplayManager.getCurrentPlane() === touching}; held=${touchingComp.isBeingHeld}")
        record("hit-audio-emits-at-real-contact", GameplayManager.lastHitAudioValid &&
            GameplayManager.lastHitAudioPosition?.let { (it - contact.position).length() < 0.15f } == true,
            "native hit emitter=${GameplayManager.lastHitAudioPosition} contact=${contact.position}")
        record("scored-contact-spawns-gold-reward", GameplayManager.activeRewardCoinCount() in 3..16 &&
            GameState.lastRewardCoins > 0 && GameState.rewardRevision > 0, "coins=${GameplayManager.activeRewardCoinCount()} reward=${GameState.lastRewardCoins}")
        record("gold-reward-does-not-add-colliders", GameplayManager.rewardCoinsHaveNoCollider(), "Visual-only collectibles")
        val effectsBeforePause = GameplayManager.activeEffectCount()
        GameplayManager.resetForPause()
        record("pause-cleans-active-fx", effectsBeforePause > 0 && GameplayManager.activeEffectCount() == 0 &&
            GameplayManager.activeCollisionFlashCount() == 0 &&
            GameplayManager.activeRewardCoinCount() == 0 &&
            !GameplayManager.audioIsPlaying() && GameplayManager.getCurrentPlane() == null, "effects=$effectsBeforePause->0")
        GameplayManager.resume(); GameplayManager.loadSounds(); GameplayManager.spawnPlane(forceRespawn = true)
        val resumed = checkNotNull(GameplayManager.getCurrentPlane())
        SyntheticHands.throwUpFromCurrentPlane()
        delay(250)
        record("flying-plane-remains-unfolded", resumed.components[PaperPlaneComponent::class.java]?.wingOpenFraction == 1f,
            "Flight uses fully unfolded hinges")
        record("pause-resume-audio-reloads", GameplayManager.audioIsPlaying(), snapshot())
        val resumedComp = checkNotNull(resumed.components[PaperPlaneComponent::class.java])
        check(!resumedComp.isBeingHeld && !resumedComp.hasHitMesh) { "No active flight to verify room restart" }
        val oldRevision = MeshScanManager.coverageRevision
        MeshScanManager.start(GameplayManager::onScanCoverageChanged)
        withTimeout(5000) { while (GameState.meshCount == 0) delay(20) }
        record("scan-restart-stops-stale-flight", resumedComp.endReason == FlightEnd.SCAN_CHANGED &&
            resumedComp.velocity.length() == 0f && MeshScanManager.coverageRevision > oldRevision,
            "revision=$oldRevision->${MeshScanManager.coverageRevision} reason=${resumedComp.endReason}")
        delay(1200)
    }
}
