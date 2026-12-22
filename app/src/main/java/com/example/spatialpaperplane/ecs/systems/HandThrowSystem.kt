package com.example.spatialpaperplane.ecs.systems

import android.os.SystemClock
import android.util.Log
import com.example.spatialpaperplane.BuildConfig
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.data.HandState
import com.example.spatialpaperplane.manager.MeshScanManager
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose

/** Only the hand that grabbed the plane can release it. Tracking loss cancels instead of throwing. */
class HandThrowSystem : System() {
    private data class Sample(val position: Vector3, val time: Long)
    private val history = ArrayDeque<Sample>()
    private var activePlane: Entity? = null
    private var grabbingRight: Boolean? = null
    private var lastSeen = 0L
    private var gripRotationInPalm = Quat.identity()
    private var localGripPoint = Vector3.ZERO
    private var lastDiagnosticNs = 0L
    private var lastDiagnosticReason = ""
    private var fingersOpening = false
    private var visualGripInPalm = Vector3.ZERO
    private var previousGripPoint: Sample? = null
    private var candidateRight: Boolean? = null
    private var candidateStartNs = 0L
    private var candidateFrameNs = 0L
    private var candidateFrames = 0
    private var openStartNs = 0L
    private var openFrameNs = 0L
    private var openFrames = 0
    private var releaseSamples: List<Sample> = emptyList()

    data class HandDiagnostic(val frameAgeMs: Long, val right: Boolean?, val pinch: Float?,
        val distance: Float?, val handPosition: Vector3?, val planePosition: Vector3?,
        val cameraPosition: Vector3?, val reason: String)

    data class ReleaseDiagnostic(val synthetic: Boolean, val right: Boolean, val pinch: Float,
        val samples: Int, val sampleSpanMs: Float, val newestSampleAgeMs: Float,
        val handVelocity: Vector3, val launchVelocity: Vector3, val planePosition: Vector3)

    companion object {
        private val releases = ArrayDeque<ReleaseDiagnostic>()
        @Synchronized fun releaseDiagnostics(): List<ReleaseDiagnostic> = releases.toList()
        @Synchronized private fun appendRelease(value: ReleaseDiagnostic) {
            if (releases.size == 16) releases.removeFirst()
            releases.addLast(value)
        }
        private val recent = ArrayDeque<HandDiagnostic>()
        @Synchronized fun diagnostics(): List<HandDiagnostic> = recent.toList()
        @Synchronized private fun append(value: HandDiagnostic) {
            if (recent.size == 48) recent.removeFirst()
            recent.addLast(value)
        }
    }

    private fun diagnose(now: Long, right: Boolean?, pinch: Float?, position: Vector3?,
        planePosition: Vector3?, reason: String, frameTimeNs: Long) {
        if (!BuildConfig.DEBUG || (now - lastDiagnosticNs < 250_000_000L && reason == lastDiagnosticReason)) return
        lastDiagnosticNs = now
        lastDiagnosticReason = reason
        append(HandDiagnostic((now - frameTimeNs) / 1_000_000L, right, pinch,
            if (position != null && planePosition != null) (position - planePosition).length() else null,
            position, planePosition, GameplayManager.cameraAnchor?.let {
                GameplayManager.planeRoot.convertPositionFrom(Vector3.ZERO, it)
            }, reason))
    }

    private fun pinchPosition(hand: HandPose): Vector3 = GameplayManager.planeRoot.convertPositionFrom(
        (hand.joint(HandJoint.Index.THUMB_TIP).position + hand.joint(HandJoint.Index.INDEX_TIP).position) * 0.5f, null)

    override fun update(context: SceneUpdateContext) {
        val plane = GameplayManager.getCurrentPlane() ?: return
        if (activePlane != plane) {
            activePlane = plane
            grabbingRight = null
            history.clear()
            fingersOpening = false
            previousGripPoint = null
            candidateRight = null
            candidateFrames = 0
            openStartNs = 0L
        }
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (comp.hasHitMesh) return
        val wasFlying = !comp.isBeingHeld
        val grabRadius = if(wasFlying) 0.08f else GameConfig.GRAB_RADIUS
        val handFrame = HandState.snapshot()
        val now = SystemClock.elapsedRealtimeNanos()
        val tx = plane.components[TransformComponent::class.java] ?: return
        val hand = when (grabbingRight) {
            true -> handFrame.right
            false -> handFrame.left
            null -> {
                val candidates = listOfNotNull(handFrame.right, handFrame.left)
                val eligible = candidates.filter { (HandState.pinchValue(it) ?: 0f) >= GameConfig.PINCH_GRAB_THRESHOLD &&
                    (pinchPosition(it) - tx.position).length() < grabRadius }
                (eligible.ifEmpty { candidates }).minByOrNull { (pinchPosition(it) - tx.position).length() }
            }
        }
        if (hand == null || now - handFrame.timeNs > 500_000_000L) {
            candidateRight = null; candidateFrames = 0; openStartNs = 0L
            diagnose(now, grabbingRight, null, null, tx.position, "tracking unavailable",handFrame.timeNs)
            GameState.handLabel = "未检测到手"
            GameState.pinching = false
            if (grabbingRight == null && GameState.roomReady && !wasFlying)
                GameState.status = "伸出手，靠近身前纸飞机"
            if (grabbingRight != null && now - lastSeen > 500_000_000L) {
                grabbingRight = null
                history.clear()
                GameplayManager.spawnPlane(forceRespawn = true)
                GameState.status = "手部跟踪中断，飞机已放回。请重新捏住"
            }
            return
        }
        lastSeen = now
        val right = hand === handFrame.right
        GameState.handLabel = if (right) "右手已识别" else "左手已识别"
        val pinch = HandState.pinchValue(hand)
        if (pinch == null) {
            candidateRight = null; candidateFrames = 0; openStartNs = 0L
            if (grabbingRight != null) {
                grabbingRight = null; history.clear()
                GameplayManager.spawnPlane(forceRespawn = true)
                GameState.status = "手部数据无效，飞机已放回。请重新捏住"
            }
            return
        }
        GameplayManager.lastPinchValue = pinch
        GameplayManager.lastPinching = pinch >= 0.5f
        GameState.pinching = GameplayManager.lastPinching
        val root = GameplayManager.planeRoot
        // HandTracking joint poses are global; the plane transform is parent-local.
        val pinchPosition = pinchPosition(hand)
        val palm = hand.joint(HandJoint.Index.PALM)
        val distance = (pinchPosition - tx.position).length()
        val reason = when {
            grabbingRight != null -> "held"
            pinch < GameConfig.PINCH_GRAB_THRESHOLD -> "fingers open"
            distance >= grabRadius -> "hand too far"
            !GameplayManager.canThrow() -> GameplayManager.describeThrowBlock()
            else -> "grab eligible"
        }
        diagnose(now, right, pinch, pinchPosition, tx.position, reason,handFrame.timeNs)
        if (grabbingRight == null && reason != "grab eligible") {
            candidateRight = null; candidateFrames = 0
        }
        if (grabbingRight == null && reason == "grab eligible") {
            if (candidateRight != right || handFrame.timeNs - candidateFrameNs > 120_000_000L) {
                candidateRight = right; candidateStartNs = handFrame.timeNs
                candidateFrameNs = 0L; candidateFrames = 0
            }
            if (candidateFrameNs != handFrame.timeNs) { candidateFrames++; candidateFrameNs = handFrame.timeNs }
            val confirmation=if(wasFlying)40_000_000L else GameConfig.GRAB_CONFIRM_NS
            if (candidateFrames < 3 || handFrame.timeNs - candidateStartNs < confirmation) {
                if (!wasFlying) GameState.status = "手已靠近 · 轻捏住飞机"
                return
            }
            if (!MeshScanManager.freeze()) {
                GameState.status = "房间数据仍在读取，稍后再捏住飞机"
                return
            }
            if (wasFlying && !GameplayManager.onPlaneCaught(plane)) return
            grabbingRight = right
            candidateRight = null; candidateFrames = 0; openStartNs = 0L
            history.clear()
            fingersOpening = false
            visualGripInPalm = palm.rotation.conjugate().rotateVector(
                (hand.joint(HandJoint.Index.THUMB_TIP).position +
                    hand.joint(HandJoint.Index.INDEX_TIP).position) * 0.5f - palm.position)
            previousGripPoint = null
            // Preserve the visible nose at contact; wrist changes rotate this fixed grip.
            // A palm-to-fingertip vector must not snap the aircraft sideways on acquisition.
            gripRotationInPalm = palm.rotation.conjugate() * root.convertRotationTo(tx.quaternion, null)
            // Place the actual fixed fuselage surface between the tips, including root scale.
            val modelGrip = GeneratedPlaneModels.gripPosition(comp.planeType)
            localGripPoint = Vector3(modelGrip.x * tx.scaleVector.x, modelGrip.y * tx.scaleVector.y,
                modelGrip.z * tx.scaleVector.z)
            tx.position = pinchPosition - tx.quaternion.rotateVector(localGripPoint)
            GameplayManager.onPlaneGrabbed(plane)
            if (wasFlying) GameState.status = "接住了 · 再甩手，继续接力飞行"
            Log.d(GameConfig.LOG_TAG, "Grab detected: right=$right position=$pinchPosition")
        }
        if (grabbingRight == null) {
            if (wasFlying) return
            GameState.status = when {
                GameplayManager.canThrow() && distance < GameConfig.GRAB_RADIUS -> "手已靠近 · 拇指和食指轻捏"
                GameplayManager.canThrow() -> "把手靠近身前纸飞机"
                distance >= GameConfig.GRAB_RADIUS -> "把捏合的手靠近飞机"
                !GameState.roomCalibrationConfirmed -> "请先完成房间标定"
                else -> "飞机位置尚未覆盖，请在更多里重新放置"
            }
            return
        }
        // Closed tips place the aircraft; opening preserves the latest closed contact.
        // Keep fingertip shape changes out of the separate palm-based motion fit.
        val tipReach = ((hand.joint(HandJoint.Index.THUMB_TIP).position +
            hand.joint(HandJoint.Index.INDEX_TIP).position) * 0.5f - palm.position).length()
        // Relaxing a grip is still holding: keep following the current tips until
        // clear opening. Reject an anatomically impossible tip jump from visual contact.
        fingersOpening = pinch <= GameConfig.PINCH_RELEASE_THRESHOLD || tipReach > 0.22f
        if (!fingersOpening) {
            visualGripInPalm = palm.rotation.conjugate().rotateVector(
                (hand.joint(HandJoint.Index.THUMB_TIP).position +
                    hand.joint(HandJoint.Index.INDEX_TIP).position) * 0.5f - palm.position)
        }
        val visualGripPoint = if (!fingersOpening) pinchPosition else
            root.convertPositionFrom(palm.position + palm.rotation.rotateVector(visualGripInPalm), null)
        // Palm translation measures the throw. Rotating a stationary wrist or flexing
        // touching fingertips cannot create a virtual lever-arm launch velocity.
        val gripPoint = root.convertPositionFrom(palm.position, null)
        val frameTime = handFrame.timeNs
        val previous = previousGripPoint
        val interval = previous?.let { (frameTime - it.time) / 1_000_000_000f }
        val coherent = previous == null || (interval != null && interval >= 0f &&
            (gripPoint - previous.position).length() <= 0.04f + 14f * interval)
        if (!coherent) {
            GameplayManager.lastThrowRejection = if (MeshScanManager.contains(gripPoint, root))
                "incoherent hand tracking" else "hand outside loaded mesh coverage"
            GameplayManager.lastThrowRejectedPosition = gripPoint
            grabbingRight = null
            previousGripPoint = null
            history.clear()
            GameplayManager.spawnPlane(forceRespawn = true)
            GameState.status = "手部追踪跳变，飞机已放回。请重新捏住"
            return
        }
        if (interval != null && interval > 0.15f) history.clear()
        if (coherent && history.lastOrNull()?.time != frameTime) {
            history.addLast(Sample(gripPoint, frameTime))
            previousGripPoint = Sample(gripPoint, frameTime)
            while (history.size > 2 && frameTime - history.first().time >
                (GameConfig.VELOCITY_SAMPLE_WINDOW * 1_000_000_000L).toLong()) history.removeFirst()
        }
        if (coherent) {
            // A held airframe is rigid in the palm: preserve all three rotation axes.
            // Flattening pitch/roll makes it rotate through the player's fingers.
            tx.quaternion = root.convertRotationFrom(palm.rotation * gripRotationInPalm, null)
            tx.position = visualGripPoint - tx.quaternion.rotateVector(localGripPoint)
            val measured=ThrowMotion.estimateVelocity(history.map {ThrowMotion.Sample(it.position,it.time)})
            AimGuide.publishHandVelocity(ThrowMotion.launchVelocity(measured,comp.planeType,GameState.throwForceMultiplier()),frameTime)
        }
        if (pinch > GameConfig.PINCH_RELEASE_THRESHOLD) {
            openStartNs = 0L; openFrames = 0; releaseSamples = emptyList()
        }
        if (pinch <= GameConfig.PINCH_RELEASE_THRESHOLD) {
            if (openStartNs == 0L) {
                openStartNs = handFrame.timeNs; openFrameNs = handFrame.timeNs
                openFrames = 1
                releaseSamples = history.toList()
                return
            }
            if (handFrame.timeNs == openFrameNs) return
            openFrames++; openFrameNs = handFrame.timeNs
            if (openFrames < GameConfig.RELEASE_CONFIRM_FRAMES ||
                handFrame.timeNs - openStartNs < GameConfig.RELEASE_CONFIRM_NS) return
            openStartNs = 0L
            if (!coherent || !GameplayManager.canThrow() || !MeshScanManager.contains(gripPoint, root)) {
                GameplayManager.lastThrowRejection = when {
                    !coherent -> "incoherent hand tracking"
                    !MeshScanManager.contains(gripPoint, root) -> "hand outside loaded mesh coverage"
                    else -> GameplayManager.describeThrowBlock()
                }
                GameplayManager.lastThrowRejectedPosition = gripPoint
                Log.w(GameConfig.LOG_TAG, "Release rejected: ${GameplayManager.lastThrowRejection} at $pinchPosition")
                grabbingRight = null
                history.clear()
                GameplayManager.spawnPlane(forceRespawn = true)
                GameState.status = if (!coherent) "手部追踪跳变，飞机已放回。请重新捏住" else
                    "请回到已扫描房间内再松手投掷"
                return
            }
            // Confirmation filters a false opening frame; release speed still belongs
            // to the first opening, before the real hand brakes after letting go.
            val latestSample = releaseSamples.lastOrNull()?.time
            val handVelocity = if (latestSample != null && handFrame.timeNs - latestSample <= 150_000_000L)
                ThrowMotion.estimateVelocity(releaseSamples.map { ThrowMotion.Sample(it.position, it.time) })
            else Vector3.ZERO
            val displacement = releaseSamples.firstOrNull()?.let { first ->
                (releaseSamples.last().position - first.position).length()
            } ?: 0f
            if (handVelocity.length() < GameConfig.MIN_THROW_HAND_SPEED ||
                displacement < GameConfig.MIN_THROW_DISPLACEMENT) {
                // An intentional put-down is not a scored flight, even after a wrist turn.
                GameplayManager.lastThrowRejection = "release without throw motion"
                GameState.lastLaunchSpeed = 0f
                grabbingRight = null; history.clear(); releaseSamples = emptyList()
                GameplayManager.spawnPlane(forceRespawn = true)
                GameState.status = "已放回 · 捏住后甩手投掷"
                return
            }
            comp.velocity = ThrowMotion.launchVelocity(handVelocity, comp.planeType, GameState.throwForceMultiplier())
            GameState.lastLaunchSpeed = comp.velocity.length()
            if(!HandState.testInput)AimGuide.rememberRealThrow(GameState.lastLaunchSpeed)
            if (BuildConfig.DEBUG) {
                val firstTime = releaseSamples.firstOrNull()?.time ?: handFrame.timeNs
                val lastTime = releaseSamples.lastOrNull()?.time ?: handFrame.timeNs
                appendRelease(ReleaseDiagnostic(HandState.testInput, right, pinch, releaseSamples.size,
                    (lastTime - firstTime) / 1_000_000f, (handFrame.timeNs - lastTime) / 1_000_000f,
                    handVelocity, comp.velocity, tx.position))
            }
            GameplayManager.lastThrowRejection = null
            GameplayManager.lastThrowRejectedPosition = null
            comp.isBeingHeld = false
            comp.flightTime = 0f
            grabbingRight = null
            history.clear()
            releaseSamples = emptyList()
            GameplayManager.onPlaneReleased(plane)
            Log.d(GameConfig.LOG_TAG, "Release detected: launch=${comp.velocity} position=${tx.position}")
        }
    }
}
