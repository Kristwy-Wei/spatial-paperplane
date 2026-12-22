package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Real ECS nose flight, room placement, pop presentation, relay and one-time settlement. */
internal object BalloonSelfChecks {
    suspend fun run(record: (String, Boolean, Any) -> Unit) {
        record("balloon-rewards-rise-with-every-pop", (0..8).map(BalloonRewards::points) ==
            listOf(0,10,30,60,100,150,210,270,330), "Score0,10,30,60,100,150,210,270,330; every later pop adds60")
        record("balloon-coins-follow-score", BalloonRewards.coins(30) == 3 && BalloonRewards.coins(330) == 33 &&
            BalloonRewards.coins(-10) == 0, "Every10 scored points convert to1 coin at flight settlement")
        record("balloon-rewards-bound-invalid-and-large-counts", BalloonRewards.points(-1) == 0 &&
            BalloonRewards.points(Int.MAX_VALUE) == Int.MAX_VALUE, "Negative counts earn nothing; large counts saturate")
        val center = Vector3.ZERO
        record("balloon-tip-sweep-cannot-tunnel", BalloonContact.fraction(Vector3(0f,0f,1f),Vector3(0f,0f,-1f),center)
            ?.let { it in 0.4f..0.5f } == true, "A complete2m nose path hits a28cm balloon")
        record("balloon-tip-miss-and-stationary-path", BalloonContact.fraction(Vector3(0.4f,0f,1f),Vector3(0.4f,0f,-1f),center) == null &&
            BalloonContact.fraction(Vector3(1f,0f,0f),Vector3(1f,0f,0f),center) == null,
            "Wing-distance path and stationary point outside balloon do not hit")
        record("balloon-invalid-tip-path-rejected", runCatching { Vector3(Float.NaN,0f,0f) }.isFailure,
            "SDK Vector3 rejects a nonfinite tracked point before collision testing")
        HandState.right = null; HandState.left = null
        BalloonChallenge.enabledInSelfTest = true
        try {
            GameplayManager.spawnPlane(forceRespawn = true)
            withTimeout(5000) { while (!GameState.roomReady) delay(20) }
            val prepared = BalloonChallenge.prepare(force = true)
            val total = BalloonChallenge.count()
            record("balloon-targets-use-real-room-and-bounded-count", prepared && total in 2..BalloonChallenge.MAX_BALLOONS,
                "${BalloonChallenge.searchSummary}; targets=$total")
            record("balloon-room-snapshot-freezes-before-first-grab", MeshScanManager.frozen && MeshScanManager.snapshotReady &&
                !GameState.planeGrabbed, "Stable measured room is committed before idle targets appear")
            val originalIds = BalloonChallenge.targetIds()
            val originalOrigins = BalloonChallenge.origins()
            repeat(10) { GameplayManager.onScanCoverageChanged(); delay(25) }
            record("idle-mesh-callbacks-retain-balloon-entities", BalloonChallenge.targetIds() == originalIds &&
                BalloonChallenge.origins() == originalOrigins && BalloonChallenge.count() == total &&
                BalloonChallenge.root.getChildren().map { it.id }.containsAll(originalIds),
                "Ten native-scene coverage notifications before grabbing keep the same attached targets")
            val ready = GameState.roomReady
            GameState.roomReady = false
            BalloonChallenge.update(0.02f)
            BalloonChallenge.update(0.02f)
            val retained = BalloonChallenge.targetIds() == originalIds && BalloonChallenge.count() == total
            GameState.roomReady = ready
            record("plane-readiness-dip-does-not-clear-room-balloons", retained,
                "A plane-local readiness gap preserves the still-valid room target layout")
            record("balloon-whole-floating-envelopes-clear-furniture", BalloonChallenge.origins().all(BalloonChallenge::placementClear) && total > 0,
                "Every target's envelope lies over measured triangles and clears native furniture casts")
            val beforeCenters = BalloonChallenge.centers()
            delay(180)
            val afterCenters = BalloonChallenge.centers()
            record("balloon-floats-gently-in-place", beforeCenters.zip(afterCenters).any { (it.first-it.second).length() > 0.001f } &&
                afterCenters.zip(BalloonChallenge.origins()).all { (it.first-it.second).length() <= BalloonContact.FLOAT_AMPLITUDE + 0.001f },
                "Slow vertical drift stays inside4.5cm measured clearance envelope")
            record("balloon-visuals-have-no-physical-collider", BalloonChallenge.purelyVisual(),
                "Balloon, string and later confetti cannot deflect a plane or replace furniture")
            val plane = checkNotNull(GameplayManager.getCurrentPlane())
            val tx = checkNotNull(plane.components[TransformComponent::class.java])
            val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
            record("flight-trail-has-no-default-white-particle-sprites",
                plane.components[ParticleComponent::class.java] == null,
                "Measured FlightPathFx geometry owns the visible trail; no default sprite emitter is instantiated")
            fun approach(): Pair<Vector3,Vector3> {
                val centers=(BalloonChallenge.routeCenters()+BalloonChallenge.centers()).distinct()
                for(center in centers) {
                    val toward=LandingChallenge.airPosition?.minus(center)
                    val preferred=if(toward!=null && toward.length()>0.1f)listOf(toward/toward.length()) else emptyList()
                    val directions=preferred+(0 until 16).map {i ->
                        val angle=i*Math.PI.toFloat()/8f
                        Vector3(kotlin.math.cos(angle),0f,kotlin.math.sin(angle))
                    }
                    for(direction in directions) {
                        val rotation=Quat(Vector3.UP,kotlin.math.atan2(-direction.x,-direction.z))
                        val offset=rotation.rotateVector(NoseContact.offset(comp.planeType))
                        if(RoomFlightPath.clear(center-direction*0.35f-offset,center+direction*0.12f-offset,0.03f) &&
                            RoomFlightPath.clear(center-direction*0.35f,center+direction*0.12f,0.04f))return center to direction
                    }
                }
                error("No measured covered nose approach to ${centers.size} placed balloons")
            }
            val firstApproach=approach()
            val first=firstApproach.first
            val firstDirection=firstApproach.second
            BalloonChallenge.sweep(plane, first + firstDirection*0.03f, first - firstDirection*0.03f)
            record("held-aircraft-cannot-pop-balloons", GameState.currentBalloonsPopped == 0 && BalloonChallenge.count() == total,
                "Moving a held aircraft through a target earns no score")
            val coins = GameState.coins
            val contactFlashes = GameplayManager.activeCollisionFlashCount()
            tx.quaternion = Quat(Vector3.UP,kotlin.math.atan2(-firstDirection.x,-firstDirection.z))
            tx.position = first - firstDirection*0.35f - tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
            comp.isBeingHeld = false; comp.velocity = firstDirection*2f
            GameState.lastLaunchSpeed = 2f
            GameplayManager.onPlaneReleased(plane)
            val hit = withTimeoutOrNull(1000) { while (GameState.currentBalloonsPopped == 0 && !comp.hasHitMesh) delay(5); true } == true
            record("native-flight-tip-pops-one-real-placed-balloon", hit && GameState.currentBalloonsPopped == 1 &&
                BalloonChallenge.count() == total - 1, "Actual FlightSystem sweep: count=${GameState.currentBalloonsPopped}; end=${comp.endReason}")
            record("balloon-pop-preserves-natural-flight", !comp.hasHitMesh && comp.bounceCount == 0 && Vector3.dot(comp.velocity,firstDirection) > 1f &&
                !comp.isBeingHeld, "Pop does not stop, bounce or propel plane; velocity=${comp.velocity}")
            record("native-balloon-pop-starts-readable-flight-beat", comp.balloonHitAge < BalloonHitPresentation.DURATION &&
                BalloonHitPresentation.motionScale(comp.balloonHitAge) < 1f,
                "Actual nose pop resets the beat; age=${comp.balloonHitAge}, velocity=${comp.velocity}")
            record("native-balloon-pop-has-no-default-sprite-emitter", BalloonChallenge.purelyVisual() &&
                plane.components[ParticleComponent::class.java] == null,
                "Loaded plane and balloon/confetti hierarchy contains no default particle sprites or colliders")
            record("first-balloon-shows-ten-points-without-early-coins", GameState.currentBalloonScore == 10 &&
                GameState.lastBalloonPoints == 10 && GameState.coins == coins, "Points display immediately; coins stay unchanged until settlement")
            record("balloon-pop-has-burst-confetti-and-spatial-audio", BalloonChallenge.effectCount() > 0 &&
                BalloonChallenge.fragmentCount() >= 16 && BalloonChallenge.lastPopAudioValid &&
                BalloonChallenge.lastPopAudioPosition?.let { (it-first).length() < 0.08f } == true,
                "Burst=${BalloonChallenge.effectCount()} fragments=${BalloonChallenge.fragmentCount()} validAudio=${BalloonChallenge.lastPopAudioValid}")
            record("balloon-pop-does-not-create-filled-contact-flash", GameplayManager.activeCollisionFlashCount() == contactFlashes &&
                BalloonChallenge.fragmentCount() >= 16,
                "An actual native balloon pop keeps colored confetti and audio without the filled furniture flash")
            BalloonChallenge.sweep(plane, first + firstDirection*0.03f, first - firstDirection*0.03f)
            record("same-balloon-counts-once", GameState.currentBalloonsPopped == 1 && GameState.currentBalloonScore == 10,
                "Repeated nose segment through the destroyed target does not count again")
            val caught = GameplayManager.onPlaneCaught(plane)
            record("catch-retains-current-balloon-score", caught && comp.isBeingHeld && GameState.currentBalloonScore == 10,
                "Actual lifecycle catch retains current flight score")
            val secondApproach=approach()
            val second=secondApproach.first
            val secondDirection=secondApproach.second
            BalloonChallenge.sweep(plane, second + Vector3(0f,0f,0.3f), second - Vector3(0f,0f,0.3f))
            record("carrying-cannot-add-balloon-score", GameState.currentBalloonsPopped == 1,
                "A caught plane cannot earn pops while being carried")
            tx.quaternion = Quat(Vector3.UP,kotlin.math.atan2(-secondDirection.x,-secondDirection.z))
            tx.position = second - secondDirection*0.35f - tx.quaternion.rotateVector(NoseContact.offset(comp.planeType))
            comp.velocity = secondDirection*2f; comp.isBeingHeld = false
            GameplayManager.onPlaneReleased(plane)
            withTimeoutOrNull(1000) { while (GameState.currentBalloonsPopped < 2 && !comp.hasHitMesh) delay(5) }
            record("rethrow-increases-pop-reward", GameState.currentBalloonsPopped == 2 && GameState.currentBalloonScore == 30 &&
                GameState.lastBalloonPoints == 20 && GameState.coins == coins,
                "Relay score=${GameState.currentBalloonScore}; second pop=${GameState.lastBalloonPoints}; end=${comp.endReason}")
            GameState.challengeIndex = FlightGoals.count
            val expected = 1 + FlightRewards.distanceCoins(GameState.currentDistance) + BalloonRewards.coins(30)
            GameplayManager.onPlaneExpired(plane)
            record("balloon-score-converts-once-at-settlement", GameState.coins == CoinGrowth.add(coins,expected) &&
                GameState.lastBalloonScore == 30 && GameState.lastBalloonsPopped == 2,
                "Expected reward=$expected; actual=${GameState.coins-coins}; lastScore=${GameState.lastBalloonScore}")
            val settledCoins = GameState.coins
            GameplayManager.onPlaneExpired(plane)
            record("duplicate-flight-end-cannot-repeat-balloon-reward", GameState.coins == settledCoins,
                "Repeated terminal notification leaves earned coins unchanged")
            record("balloon-best-score-recorded", GameState.bestBalloonScore >= 30,
                "Best balloon score=${GameState.bestBalloonScore}")
            GameplayManager.spawnPlane(forceRespawn = true)
            record("new-flight-resets-pops-keeps-last-result", GameState.currentBalloonsPopped == 0 &&
                GameState.currentBalloonScore == 0 && GameState.lastBalloonScore == 30,
                "Fresh aircraft resets current score while retaining last result")
            record("respawn-refills-popped-balloons-without-layout-rebuild", BalloonChallenge.targetIds() == originalIds &&
                BalloonChallenge.origins() == originalOrigins && BalloonChallenge.count() == total &&
                BalloonChallenge.root.getChildren().filter { it.id in originalIds }.all { balloon ->
                    balloon.getChildren().all { it.components[ModelComponent::class.java]?.isVisible == true }
                }, "Popped targets become visible in place; surviving balloons keep native entity IDs and positions")
            delay(1000)
            record("balloon-pop-effects-clean-up-and-stay-visual", BalloonChallenge.effectCount() == 0 &&
                BalloonChallenge.fragmentCount() == 0 && BalloonChallenge.purelyVisual(),
                "All confetti, flash and audio hosts cleaned after750ms")
            BalloonChallenge.clearTargets()
            record("room-reset-clears-pooled-balloon-entities", BalloonChallenge.count() == 0 &&
                BalloonChallenge.targetIds().isEmpty() && BalloonChallenge.root.getChildrenCount() == 0,
                "The room reset cleanup removes all pooled targets and arrows from the native scene")
        } finally {
            BalloonChallenge.enabledInSelfTest = false
            BalloonChallenge.clearTargets()
            GameplayManager.spawnPlane(forceRespawn = true)
        }
    }
}
