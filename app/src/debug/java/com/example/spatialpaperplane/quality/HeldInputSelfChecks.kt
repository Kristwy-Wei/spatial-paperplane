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

internal object HeldInputSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, snapshot: () -> JSONObject) {
        // A head transform change must not move an already placed world-space plane.
        GameplayManager.spawnPlane(forceRespawn = true)
        val fixedPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val fixedTx = checkNotNull(fixedPlane.components[TransformComponent::class.java])
        val root = GameplayManager.planeRoot
        val head = checkNotNull(GameplayManager.cameraAnchor)
        val headTx = checkNotNull(head.components[TransformComponent::class.java])
        val savedHeadPosition = headTx.position
        val savedHeadRotation = headTx.quaternion
        val fixedWorldPosition = root.convertPositionTo(fixedTx.position, null)
        val forward = Vector3(0f, 0f, -1f)
        val fixedWorldForward = root.convertRotationTo(fixedTx.quaternion, null).rotateVector(forward)
        val oldHeadRelative = head.convertPositionFrom(fixedWorldPosition, null)
        try {
            headTx.position = savedHeadPosition + Vector3(0.45f, 0.1f, 0.2f)
            val translatedHeadRelative = head.convertPositionFrom(fixedWorldPosition, null)
            val rotated = Quat(Vector3.UP, 0.6f)
            headTx.quaternion = if ((rotated.rotateVector(forward) - savedHeadRotation.rotateVector(forward)).length() > 0.1f)
                rotated else Quat(Vector3.UP, 1.2f)
            val newWorldPosition = root.convertPositionTo(fixedTx.position, null)
            val newWorldForward = root.convertRotationTo(fixedTx.quaternion, null).rotateVector(forward)
            record("head-motion-keeps-plane-in-world", (newWorldPosition - fixedWorldPosition).length() < 0.001f &&
                (newWorldForward - fixedWorldForward).length() < 0.001f &&
                (translatedHeadRelative - oldHeadRelative).length() > 0.4f,
                "worldMovement=${(newWorldPosition - fixedWorldPosition).length()} worldDirectionChange=${(newWorldForward - fixedWorldForward).length()} headRelativeMovement=${(translatedHeadRelative - oldHeadRelative).length()}; synthetic head position and rotation")
        } finally { headTx.position = savedHeadPosition; headTx.quaternion = savedHeadRotation }

        // The other hand opening must not release the hand that owns the grab.
        val ownedPlane = fixedPlane
        val ownedPosition = fixedTx.position
        repeat(8) { SyntheticHands.feedHand(ownedPosition, true, true); delay(16) }
        repeat(4) {
            SyntheticHands.feedHand(ownedPosition + Vector3(0.1f, 0f, 0f), false, false, keepOther = true)
            SyntheticHands.feedHand(ownedPosition, true, true, keepOther = true)
            delay(16)
        }
        record("other-hand-cannot-release-grab", GameplayManager.getCurrentPlane() === ownedPlane &&
            ownedPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
            GameState.status.startsWith("已抓住"), snapshot())
        GripAimSelfChecks.run(record)
        GameplayManager.spawnPlane(forceRespawn = true)
        val assistedPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val assistedTx = checkNotNull(assistedPlane.components[TransformComponent::class.java])
        val assistedStart = assistedTx.position
        val gripDirection = assistedTx.quaternion.rotateVector(Vector3(1f,0f,0f))
        val assistedGrip = assistedStart + gripDirection * 0.08f
        repeat(8) { SyntheticHands.feedHand(assistedGrip,true,true);delay(16) }
        val localGrip = assistedTx.quaternion.conjugate().rotateVector(assistedTx.position-assistedGrip)
        val halfSize = com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory.collisionSize(
            checkNotNull(assistedPlane.components[PaperPlaneComponent::class.java]).planeType) * 0.5f
        record("assisted-grab-keeps-fingers-on-aircraft-bounds", GameState.planeGrabbed &&
            kotlin.math.abs(localGrip.x) <= halfSize.x + 0.003f && kotlin.math.abs(localGrip.z) <= halfSize.z + 0.003f,
            "local grasp=$localGrip half aircraft bounds=$halfSize")
        val assistedBefore = assistedTx.position
        SyntheticHands.feedHand(assistedGrip+gripDirection*0.06f,true,true)
        delay(25)
        record("fast-held-motion-follows-without-smoothing-lag", (assistedTx.position-assistedBefore-gripDirection*0.06f).length() < 0.003f,
            "movement=${assistedTx.position-assistedBefore}")
        GameplayManager.spawnPlane(forceRespawn = true)
        val recoilPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val recoilTx = checkNotNull(recoilPlane.components[TransformComponent::class.java])
        val recoilGrab = recoilTx.position
        repeat(8) { SyntheticHands.feedHand(recoilGrab,true,true); delay(16) }
        repeat(15) { i -> SyntheticHands.feedHand(recoilGrab + Vector3(0f,0.65f*(i+1)/15,0f),true,true); delay(16) }
        val raised = recoilGrab + Vector3(0f,0.65f,0f)
        val recoilDirection = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f), Vector3(0f,0f,-1f))
            .first { direction -> (0..12).all { MeshScanManager.contains(raised + direction * (it * 0.02f), GameplayManager.planeRoot) } }
        val recoilMotionStart = SystemClock.elapsedRealtimeNanos()
        var recoilFrameTime = recoilMotionStart
        while (recoilFrameTime - recoilMotionStart < 160_000_000L) {
            SyntheticHands.feedHand(raised + recoilDirection * (1.2f * (recoilFrameTime - recoilMotionStart) / 1_000_000_000f),
                true,true,frameTimeNs=recoilFrameTime)
            delay(16)
            recoilFrameTime = SystemClock.elapsedRealtimeNanos()
        }
        val recoilPalm = raised + recoilDirection * (1.2f * (recoilFrameTime - recoilMotionStart) / 1_000_000_000f)
        val beforeOpen = recoilTx.position
        SyntheticHands.feedHand(raised+Vector3(2f,0f,0f),true,true,pinchStrength=0.5f,
            palmLocal = recoilPalm)
        delay(25)
        SyntheticHands.feedHand(raised+Vector3(2f,0f,0f),false,true,
            palmLocal = recoilPalm)
        withTimeoutOrNull(1000) {
            while (recoilPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameplayManager.getCurrentPlane() === recoilPlane) delay(10)
        }
        record("release-excludes-finger-opening-recoil", GameplayManager.getCurrentPlane() === recoilPlane &&
            recoilPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == false &&
            (recoilTx.position-beforeOpen).length() < 0.5f,
            "Partially open and fully open frames shift 2 meters sideways; last held pose stays in the room")
        val releaseReceipt = HandThrowSystem.releaseDiagnostics().lastOrNull()
        record("partial-opening-does-not-change-throw-direction", releaseReceipt != null &&
            Vector3.dot(releaseReceipt.launchVelocity, recoilDirection) > 0.3f &&
            (releaseReceipt.launchVelocity - recoilDirection * Vector3.dot(releaseReceipt.launchVelocity, recoilDirection)).length() < 0.2f,
            "launch=${releaseReceipt?.launchVelocity}")
        record("release-receipt-records-input-source-and-sample-age", releaseReceipt?.synthetic == true &&
            releaseReceipt.samples >= 2 && releaseReceipt.sampleSpanMs >= 25f && releaseReceipt.newestSampleAgeMs >= 0f,
            releaseReceipt.toString())
        GameplayManager.spawnPlane(forceRespawn = true)
        val openingPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val openingTx = checkNotNull(openingPlane.components[TransformComponent::class.java])
        val openingGrab = openingTx.position
        repeat(8) { SyntheticHands.feedHand(openingGrab, true, true); delay(16) }
        repeat(15) { i -> SyntheticHands.feedHand(openingGrab + Vector3(0f, 0.65f * (i + 1) / 15, 0f), true, true); delay(16) }
        val openingStart = openingGrab + Vector3(0f, 0.65f, 0f)
        val openingDirection = listOf(Vector3(1f,0f,0f), Vector3(-1f,0f,0f), Vector3(0f,0f,1f), Vector3(0f,0f,-1f))
            .first { direction -> (0..30).all { MeshScanManager.contains(openingStart + direction * (it * 0.02f), GameplayManager.planeRoot) } }
        repeat(7) { i -> SyntheticHands.feedHand(openingStart + openingDirection * (i * 0.018f), true, true); delay(16) }
        val openingBefore = openingTx.position
        val openingPalm = openingStart + openingDirection * 0.15f
        SyntheticHands.feedHand(openingPalm + Vector3(2f,0f,0f), true, true,
            pinchStrength = 0.5f, palmLocal = openingPalm)
        delay(25)
        record("opening-hand-motion-keeps-paper-attached", (openingTx.position - openingBefore).length() > 0.02f &&
            (openingTx.position - openingPalm).length() < 0.01f, "Palm advances while fingertips change shape by 2 meters")
        // Keep a measured1.8m/s palm motion through several opening frames. Fixed
        // positions plus coroutine delays did not establish the asserted input speed.
        val openingMotionStart = SystemClock.elapsedRealtimeNanos()
        var openingSampleTime = openingMotionStart
        while (openingSampleTime - openingMotionStart < 120_000_000L) {
            val palm = openingPalm + openingDirection * (1.8f * (openingSampleTime - openingMotionStart) / 1_000_000_000f)
            SyntheticHands.feedHand(palm + Vector3(2f,0f,0f), true, true,
                pinchStrength = 0.5f, palmLocal = palm, frameTimeNs = openingSampleTime)
            delay(16)
            openingSampleTime = SystemClock.elapsedRealtimeNanos()
        }
        val finalPalm = openingPalm + openingDirection * (1.8f * (openingSampleTime - openingMotionStart) / 1_000_000_000f)
        SyntheticHands.feedHand(finalPalm + Vector3(2f,0f,0f), false, true, palmLocal = finalPalm)
        withTimeoutOrNull(1000) {
            while (openingPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameplayManager.getCurrentPlane() === openingPlane) delay(5)
        }
        val openingReceipt = HandThrowSystem.releaseDiagnostics().lastOrNull()
        record("final-opening-acceleration-contributes-to-throw", openingReceipt != null &&
            (openingReceipt.handVelocity.x * openingDirection.x + openingReceipt.handVelocity.z * openingDirection.z) > 1.4f,
            openingReceipt.toString())
        record("opening-fingertip-shape-does-not-steer-release", openingReceipt != null &&
            (openingReceipt.handVelocity - openingDirection * openingReceipt.handVelocity.length()).length() < 0.1f &&
            openingReceipt.newestSampleAgeMs in 0f..75f, openingReceipt.toString())
        GameplayManager.spawnPlane(forceRespawn = true)
        val jumpingPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val jumpingCoins = GameState.coins
        val jumpingGrab = checkNotNull(jumpingPlane.components[TransformComponent::class.java]).position
        repeat(8) { SyntheticHands.feedHand(jumpingGrab, true, true); delay(16) }
        SyntheticHands.feedHand(jumpingGrab + Vector3(2f, 0f, 0f), true, true)
        delay(25)
        SyntheticHands.feedHand(jumpingGrab + Vector3(2f, 0f, 0f), false, true)
        delay(30)
        record("implausible-palm-jump-cancels-release", GameplayManager.getCurrentPlane() !== jumpingPlane &&
            GameplayManager.getCurrentPlane()?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true &&
            GameState.coins == jumpingCoins && GameplayManager.lastThrowRejection in
                listOf("incoherent hand tracking", "hand outside loaded mesh coverage"),
            "A discontinuous palm frame cannot launch or award coins; rejection=${GameplayManager.lastThrowRejection}")
        GameplayManager.spawnPlane(forceRespawn = true)
        val pausedPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val pausedGrab = checkNotNull(pausedPlane.components[TransformComponent::class.java]).position
        repeat(8) { SyntheticHands.feedHand(pausedGrab,true,true); delay(16) }
        repeat(12) { i -> SyntheticHands.feedHand(pausedGrab+Vector3(0f,(i+1)*0.04f,0f),true,true); delay(16) }
        val pausedPosition = pausedGrab+Vector3(0f,0.48f,0f)
        repeat(16) { SyntheticHands.feedHand(pausedPosition,true,true,pinchStrength=0.5f); delay(16) }
        SyntheticHands.feedHand(pausedPosition,false,true)
        withTimeoutOrNull(1000) {
            while (pausedPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
                GameplayManager.getCurrentPlane() === pausedPlane) delay(5)
        }
        record("long-opening-pause-does-not-reuse-old-throw", GameplayManager.getCurrentPlane() === pausedPlane &&
            pausedPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == false &&
            GameState.lastLaunchSpeed == 0f, "Opening pause exceeds150ms; actual release speed=${GameState.lastLaunchSpeed}; stale motion adds no impulse")
    }
}
