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

internal object InitialHandSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit, savedHelp: Boolean, snapshot: () -> JSONObject) {
        record("default-entry-has-no-help-gate", !GameState.showHelp && GameplayManager.canThrow() && GameState.roomReady,
            "Normal launch state before any guide override; help=$savedHelp ${GameState.roomReadStatus}")
        val hud = GameplayManager.planeRoot.getParent()?.getChildren()?.firstOrNull {
            it.components[com.pico.spatial.core.ecs.AccessibilityComponent::class.java]?.label == "飞行状态"
        }
        val hudAnchor = hud?.components?.get(com.pico.spatial.core.ecs.AnchorComponent::class.java)
        record("hud-uses-continuous-camera-following", hudAnchor?.trackingMode ==
            com.pico.spatial.core.ecs.AnchorComponent.TrackingMode.CONTINUOUS &&
            (hudAnchor.positionOffset-Vector3(0f,0.36f,-1.2f)).length() < 0.001f,
            "Native camera AnchorComponent mode=${hudAnchor?.trackingMode} offset=${hudAnchor?.positionOffset}; not a physical head-motion test")
        record("flight-audio-prepared-before-release", GameplayManager.flightAudioPrepared() && !GameplayManager.audioIsPlaying(),
            "Audio decoded before grab/release; prepared=${GameplayManager.flightAudioPrepared()}")
        withTimeout(5000) {
            while(true) {
                val idle = checkNotNull(GameplayManager.getCurrentPlane()).components[TransformComponent::class.java]!!
                val camera = checkNotNull(GameplayManager.cameraAnchor)
                val relative = idle.position - GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)
                if(relative.length()<=0.65f) break
                delay(20)
            }
        }
        val entryPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val entryTransform = checkNotNull(entryPlane.components[TransformComponent::class.java])
        val entryComponent = checkNotNull(entryPlane.components[PaperPlaneComponent::class.java])
        val camera = checkNotNull(GameplayManager.cameraAnchor)
        val fromHead = entryTransform.position - GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)
        record("default-plane-is-within-natural-hand-reach", kotlin.math.sqrt(fromHead.x * fromHead.x + fromHead.z * fromHead.z) <= 0.55f &&
            fromHead.length() <= 0.65f, "Actual default plane relative to current native camera=$fromHead; no HMD injection")
        val wings = entryPlane.getChildren().filter { it.getName().startsWith("PaperWing") }
        record("idle-plane-has-two-folded-wings", wings.size == 2 && entryComponent.wingOpenFraction == 0f &&
            wings.all { it.components[TransformComponent::class.java]?.quaternion?.let { q ->
                (q.rotateVector(Vector3(1f,0f,0f)) - Vector3(1f,0f,0f)).length() > 0.5f } == true }, "Folded visual hinges; collider unchanged")
        val entryRoot = GameplayManager.planeRoot
        val realSurface = entryRoot.scene!!.rayCast(entryTransform.position + Vector3(0f,0.5f,0f),
            Vector3(0f,-1f,0f),20f,CollisionCastHitMode.NEAREST,
            CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),entryRoot).results.first()
        entryTransform.position = realSurface.position - Vector3(0f,0.1f,0f)
        GameState.planeGrabbed = false
        GameplayManager.onScanCoverageChanged()
        val settledSurface = withTimeoutOrNull(1500) {
            var current = realSurface
            while (true) {
                GameplayManager.refreshRoomReadiness()
                val hit = entryRoot.scene!!.rayCast(entryTransform.position + Vector3(0f,1f,0f), Vector3(0f,-1f,0f),
                    20f,CollisionCastHitMode.NEAREST,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),entryRoot)
                    .results.firstOrNull()
                if (hit != null) current = hit
                if (GameState.roomReady && entryTransform.position.y > current.position.y + 0.1f &&
                    MeshScanManager.contains(entryTransform.position,entryRoot)) break
                delay(20)
            }
            current
        }
        record("idle-plane-rests-above-real-scanned-surface", settledSurface != null &&
            MeshScanManager.isRoomMesh(settledSurface.entity), "settledSurface=${settledSurface?.position} plane=${entryTransform.position}")
        val entryPosition = entryTransform.position
        repeat(8) { SyntheticHands.feedHand(entryPosition, true, true); delay(16) }
        record("default-entry-grab", GameState.planeGrabbed && GameplayManager.getCurrentPlane() === entryPlane, snapshot())
        HandState.right = null; HandState.left = null
        GameState.showHelp = true
        GameplayManager.spawnPlane(forceRespawn = true)
        val helpPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val helpPosition = checkNotNull(helpPlane.components[TransformComponent::class.java]).position
        val respawnOffset = helpPosition - GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO,camera)
        record("respawn-keeps-plane-near-the-player", kotlin.math.sqrt(respawnOffset.x * respawnOffset.x + respawnOffset.z * respawnOffset.z) <= 0.55f,
            "Actual respawn horizontal reach stays below55cm; offset=$respawnOffset")
        repeat(8) { SyntheticHands.feedHand(helpPosition, true, true); delay(16) }
        record("optional-help-does-not-block-grab", GameState.showHelp && GameState.planeGrabbed &&
            GameplayManager.getCurrentPlane() === helpPlane, snapshot())
        GameState.showHelp = false
        for (right in listOf(false, true)) {
            HandState.right = null; HandState.left = null
            GameplayManager.spawnPlane(forceRespawn = true)
            val selected = checkNotNull(GameplayManager.getCurrentPlane())
            val position = checkNotNull(selected.components[TransformComponent::class.java]).position
            repeat(8) {
                SyntheticHands.feedHand(position + Vector3(0.5f,0f,0f), false, !right, keepOther = true)
                SyntheticHands.feedHand(position, true, right, keepOther = true)
                delay(16)
            }
            record("both-hands-select-pinching-$right", GameState.planeGrabbed &&
                GameState.handLabel == if (right) "右手已识别" else "左手已识别", snapshot())
        }
        HandState.right = null; HandState.left = null
        GameplayManager.spawnPlane(forceRespawn = true)
        val softPinchPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val softPinchPosition = checkNotNull(softPinchPlane.components[TransformComponent::class.java]).position
        repeat(8) { SyntheticHands.feedHand(softPinchPosition,true,true,pinchStrength=0.75f);delay(16) }
        repeat(4) { SyntheticHands.feedHand(softPinchPosition,true,true,pinchStrength=0.65f);delay(16) }
        record("soft-pinch-acquires-and-relaxed-grip-remains-held", GameState.planeGrabbed &&
            GameplayManager.getCurrentPlane() === softPinchPlane &&
            softPinchPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true,
            "0.75 acquires, 0.65 remains held; release still requires 0.4")
        repeat(12) { SyntheticHands.feedHand(softPinchPosition,true,true); delay(16) }
        record("grab-opens-real-wing-entities", softPinchPlane.components[PaperPlaneComponent::class.java]?.wingOpenFraction == 1f &&
            softPinchPlane.getChildren().filter { it.getName().startsWith("PaperWing") }.all {
                (checkNotNull(it.components[TransformComponent::class.java]).quaternion.rotateVector(Vector3(1f,0f,0f)) - Vector3(1f,0f,0f)).length() < 0.01f
            }, "Actual ECS hinges fully unfold while continuously grabbed")
        SyntheticHands.feedHand(softPinchPosition,true,true)
        val capturedFrame = HandState.snapshot()
        val selectedRight = capturedFrame.right
        SyntheticHands.feedHand(softPinchPosition+Vector3(0.01f,0f,0f),true,true)
        val nextFrame = HandState.snapshot()
        record("captured-hand-frame-stays-coherent-after-publish", selectedRight != null &&
            selectedRight === capturedFrame.right && selectedRight !== nextFrame.right &&
            capturedFrame.timeNs < nextFrame.timeNs,
            "New provider frame changes its hand object; cached frame retains pose identity and its matching time")
        record("bounded-hand-diagnostic-has-positions", HandThrowSystem.diagnostics().size in 1..48 &&
            HandThrowSystem.diagnostics().any { it.handPosition != null && it.planePosition != null && it.distance != null },
            HandThrowSystem.diagnostics().last().toString())
        HandState.right = null; HandState.left = null
        GameplayManager.spawnPlane(forceRespawn = true)
        val hintPosition = checkNotNull(GameplayManager.getCurrentPlane()?.components?.get(TransformComponent::class.java)).position
        repeat(5) { SyntheticHands.feedHand(hintPosition,false,true); delay(16) }
        record("open-hand-near-plane-shows-pinch-step", !GameState.planeGrabbed &&
            GameState.status.startsWith("手已靠近"), GameState.status)
        repeat(5) { SyntheticHands.feedHand(hintPosition+Vector3(0.5f,0f,0f),false,true); delay(16) }
        record("open-hand-far-plane-shows-approach-step", !GameState.planeGrabbed &&
            GameState.status.startsWith("把手靠近"), GameState.status)
        HandState.right = null; HandState.left = null
    }
}
