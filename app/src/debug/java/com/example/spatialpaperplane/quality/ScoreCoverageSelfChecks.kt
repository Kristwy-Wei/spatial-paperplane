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

internal object ScoreCoverageSelfChecks {
    fun run(record: (String, Boolean, Any) -> Unit, savedTotalDistance: Float, savedBest: Float, savedCoins: Int, savedLifetimeCoins: Int) {
        GameState.challengeIndex = 0
        val goalCoins = GameState.coins
        GameState.recordFlight(0.49f,1)
        record("room-challenge-does-not-award-below-target", GameState.challengeIndex == 0 &&
            !GameState.lastChallengeCompleted && GameState.coins == goalCoins+1, GameState.challengeIndex)
        val goalBefore = GameState.coins
        GameState.recordFlight(0.5f,1)
        record("room-challenge-awards-short-first-target", GameState.challengeIndex == 1 &&
            GameState.lastChallengeCompleted && GameState.coins == goalBefore+5 &&
            GameState.challengeTarget() == 1f, "0.5 m: base1 + distance1 + challenge3; next target 1 m")
        val repeatBefore = GameState.coins
        GameState.recordFlight(0.8f,1)
        record("room-challenge-cannot-farm-completed-target", GameState.challengeIndex == 1 &&
            !GameState.lastChallengeCompleted && GameState.coins == repeatBefore+2, GameState.challengeIndex)
        GameState.recordFlight(5f,1)
        record("room-challenge-advances-one-target-per-flight", GameState.challengeIndex == 2 &&
            GameState.challengeTarget() == 1.5f, "Long throw advances one milestone, not all milestones")
        GameState.challengeIndex = FlightGoals.count
        val completedCoins = GameState.coins
        GameState.recordFlight(5f,1)
        record("completed-room-challenges-give-no-repeat-bonus", GameState.challengeTarget() == null &&
            !GameState.lastChallengeCompleted && GameState.coins == completedCoins+11, GameState.challengeIndex)
        GameState.currentPlane = PlaneType.CLASSIC
        GameState.totalDistance = 0f
        GameState.coins = 0; GameState.lifetimeCoins = 0
        GameState.unlockedPlanes.clear();GameState.unlockedPlanes[PlaneType.CLASSIC]=true
        record("locked-aircraft-cannot-be-selected", !GameplayManager.switchPlane(PlaneType.GLIDER) &&
            GameState.currentPlane == PlaneType.CLASSIC,"Only classic starts unlocked")
        GameState.totalDistance = 14.5f
        GameState.recordFlight(0.4f,1)
        record("distance-alone-does-not-unlock-aircraft", !GameState.isUnlocked(PlaneType.GLIDER),GameState.totalDistance)
        GameState.recordFlight(0.2f,39)
        record("coin-milestone-unlocks-and-selects-glider", GameState.isUnlocked(PlaneType.GLIDER) &&
            GameState.currentPlane == PlaneType.GLIDER && GameState.lastUnlockMessage.contains("滑翔机"),GameState.totalDistance)
        GameState.recordFlight(35f,1)
        GameState.recordFlight(0.1f,1)
        record("distance-ledger-and-record-settlement", !GameState.isUnlocked(PlaneType.JET) &&
            GameState.totalDistance in 50.19f..50.21f && !GameState.lastFlightWasRecord && GameState.bestDistance >= 35f,
            "total=${GameState.totalDistance} best=${GameState.bestDistance}")
        GameState.totalDistance = savedTotalDistance
        GameState.bestDistance = savedBest
        GameState.coins = savedCoins
        GameState.lifetimeCoins = savedLifetimeCoins
        GameState.upgrades.clear()
        // All aircraft are enabled only in this synthetic harness to cover their real ECS behavior.
        PlaneType.entries.forEach { GameState.unlockedPlanes[it]=true }
        val floor = floatArrayOf(0f,0f,0f, 2f,0f,0f, 2f,0f,1f, 1f,0f,1f, 1f,0f,2f, 0f,0f,2f)
        val faces = intArrayOf(0,1,3, 1,2,3, 0,3,5, 3,4,5)
        val footprint = com.example.spatialpaperplane.manager.RoomCoverageSnapshot.create(floor, faces, Vector3.ZERO, Quat.identity())
        record("scan-footprint-keeps-concave-gap", footprint.coversBelow(Vector3(0.25f,1f,0.25f)) &&
            footprint.coversBelow(Vector3(0.25f,1f,1.75f)) && !footprint.coversBelow(Vector3(1.75f,1f,1.75f)) &&
            !footprint.coversBelow(Vector3(0.25f,-0.1f,0.25f)) &&
            footprint.highestBelow(Vector3(0.25f,1f,0.25f)) == 0f &&
            footprint.highestBelow(Vector3(1.75f,1f,1.75f)) == null, "Triangle height query preserves the L-shaped gap; no invented surface")
        val offset = Vector3(3f,0.5f,-2f); val rotation = Quat(Vector3.UP,0.7f)
        val transformed = com.example.spatialpaperplane.manager.RoomCoverageSnapshot.create(floor, faces, offset, rotation)
        val coveredPoint = offset + rotation.rotateVector(Vector3(0.25f,1f,0.25f))
        record("scan-snapshot-repeatable-transform", (1..1000).all { transformed.coversBelow(coveredPoint) } &&
            !transformed.coversBelow(offset + rotation.rotateVector(Vector3(1.75f,1f,1.75f))), "1000 identical queries after translation and rotation")
        record("loaded-room-id-matching", MeshScanManager.root.getChildren().all { MeshScanManager.isRoomMesh(it) },
            "${GameState.meshCount} loaded room entities")
        MeshScanManager.setPreviewVisible(false)
        record("hidden-mesh-retains-collision", MeshScanManager.root.getChildren().all {
            it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible == false &&
                it.components[com.pico.spatial.core.ecs.CollisionComponent::class.java] != null
        }, "Only rendering is hidden; collision components remain")
        MeshScanManager.setPreviewVisible(true)
        record("mesh-preview-can-be-enabled", MeshScanManager.root.getChildren().all {
            it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible == true
        }, "Loaded real geometry is visible")
        MeshScanManager.setPreviewVisible(false)
    }
}
