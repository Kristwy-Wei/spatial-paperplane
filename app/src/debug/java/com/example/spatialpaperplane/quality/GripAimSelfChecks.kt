package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

/** Keep rigid-pinch checks outside the large full-regression coroutine. */
internal object GripAimSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit) {
        GameplayManager.spawnPlane(forceRespawn = true)
        val offsetPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val offsetTx = checkNotNull(offsetPlane.components[TransformComponent::class.java])
        val originalPosition = offsetTx.position
        val grip = originalPosition + Vector3(0.06f,0f,0f)
        repeat(8) { SyntheticHands.feedHand(grip,true,true); delay(16) }
        val capturedGripOffset = offsetTx.quaternion.conjugate().rotateVector(offsetTx.position - grip)
        val movedGrip = grip + Vector3(0.03f,0f,0f)
        val roll = Quat(Vector3(0f,0f,1f),1.2f)
        repeat(6) {
            SyntheticHands.feedHand(movedGrip,true,true,palmRotation=roll)
            delay(16)
        }
        record("grab-keeps-offset-and-rigid-pose", GameplayManager.getCurrentPlane() === offsetPlane &&
            (offsetTx.position - movedGrip - roll.rotateVector(capturedGripOffset)).length() < 0.003f &&
            (offsetTx.quaternion.rotateVector(Vector3.UP) - roll.rotateVector(Vector3.UP)).length() < 0.003f,
            "Palm roll1.2rad is preserved;6cm grasp point remains fixed on the aircraft")
        GameplayManager.spawnPlane(forceRespawn = true)
        val aimingPlane = checkNotNull(GameplayManager.getCurrentPlane())
        val aimingTx = checkNotNull(aimingPlane.components[TransformComponent::class.java])
        val pinchOffset = Vector3(0f, 0.04f, -0.10f)
        val palmCenter = aimingTx.position - pinchOffset
        repeat(8) { SyntheticHands.feedHand(palmCenter + pinchOffset,true,true,palmLocal=palmCenter); delay(16) }
        val expectedAim = pinchOffset / pinchOffset.length()
        record("grab-aligns-nose-with-palm-to-pinch", GameState.planeGrabbed &&
            (aimingTx.quaternion.rotateVector(Vector3(0f,0f,-1f)) - expectedAim).length() < 0.003f,
            "Nose follows the measured palm-to-pinch vector rather than idle heading")
        var rigidAim = true
        val poses = listOf(Quat(Vector3.UP, 0.65f), Quat(Vector3(1f,0f,0f), 0.55f),
            Quat(Vector3(0f,0f,1f), -0.7f) * Quat(Vector3.UP, 0.4f))
        for (pose in poses) {
            SyntheticHands.feedHand(palmCenter + pose.rotateVector(pinchOffset),true,true,
                palmRotation=pose,palmLocal=palmCenter)
            delay(35)
            rigidAim = rigidAim && GameplayManager.getCurrentPlane() === aimingPlane &&
                (aimingTx.quaternion.rotateVector(Vector3(0f,0f,-1f)) - pose.rotateVector(expectedAim)).length() < 0.003f
        }
        record("held-nose-follows-pitch-yaw-and-roll-without-lag", rigidAim,
            "Actual ECS nose checked after one35ms hand frame for three rigid palm rotations")
        val steadyPose = poses.last()
        val steadyNose = aimingTx.quaternion.rotateVector(Vector3(0f,0f,-1f))
        repeat(10) { SyntheticHands.feedHand(palmCenter + steadyPose.rotateVector(pinchOffset),true,true,
            palmRotation=steadyPose,palmLocal=palmCenter); delay(16) }
        record("steady-pinch-keeps-aim-fixed", GameplayManager.getCurrentPlane() === aimingPlane &&
            aimingPlane.components[PaperPlaneComponent::class.java]?.isBeingHeld == true &&
            (aimingTx.quaternion.rotateVector(Vector3(0f,0f,-1f)) - steadyNose).length() < 0.003f,
            "Ten repeated frames cannot drift the held nose relative to the palm")
    }
}
