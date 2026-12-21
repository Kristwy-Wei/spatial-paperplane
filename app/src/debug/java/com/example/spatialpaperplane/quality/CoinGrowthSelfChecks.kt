package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import com.example.spatialpaperplane.ecs.systems.ThrowMotion
import com.example.spatialpaperplane.ecs.systems.GlideMotion
import com.pico.spatial.core.math.Vector3

/** Automatic growth checks use the production ledger; no manual shop purchases. */
internal object CoinGrowthSelfChecks {
    fun run(record: (String, Boolean, Any) -> Unit) {
        val coins = GameState.coins; val lifetime = GameState.lifetimeCoins
        val type = GameState.currentPlane; val unlocked = GameState.unlockedPlanes.toMap()
        val upgrades = GameState.upgrades.toMap(); val challenge = GameState.challengeIndex
        val total = GameState.totalDistance; val hits = GameState.landingHits
        fun reset(earned: Int) {
            GameState.coins = earned; GameState.lifetimeCoins = earned
            GameState.currentPlane = PlaneType.CLASSIC
            GameState.unlockedPlanes.clear(); GameState.unlockedPlanes[PlaneType.CLASSIC] = true
            GameState.upgrades.clear(); GameState.challengeIndex = FlightGoals.count
        }
        try {
            reset(39)
            GameState.recordFlight(0f, 0)
            record("coins-below-milestone-keep-classic", !GameState.isUnlocked(PlaneType.GLIDER) &&
                GameState.growthText().contains("1 金币"), "39 cumulative coins; next40")
            GameState.recordFlight(0f, 1)
            record("exact-forty-coins-evolve-glider-without-debit", GameState.currentPlane == PlaneType.GLIDER &&
                GameState.coins == 40 && GameState.lifetimeCoins == 40 && Upgrade.entries.all { GameState.levelOf(it) == 1 },
                "Actual ledger automatically selects glider and improves both capabilities")
            GameState.recordFlight(0f, 80)
            record("exact-one-twenty-coins-evolve-jet", GameState.currentPlane == PlaneType.JET &&
                GameState.coins == 120 && GameState.lifetimeCoins == 120 && GameState.unlockedPlanes.size == 3,
                "Second aircraft evolution keeps all120 coins")
            val earned = GameState.recordFlight(0.5f, 3, true, 2)
            record("landing-and-bounce-bonus-advance-growth", earned == 25 && GameState.lifetimeCoins == 145 &&
                GameState.coins == 145, "Real score rules:3 base +1 distance +8 target +8 target trick +5 combo")
            val switched = GameplayManager.switchPlane(PlaneType.CLASSIC)
            record("plane-switch-keeps-earned-growth", switched && GameState.lifetimeCoins == 145 &&
                GameState.isUnlocked(PlaneType.JET), "Choosing an earlier plane cannot lose unlocked growth")
            record("legacy-manual-purchase-is-disabled", !GameState.tryUpgrade(Upgrade.THROW_FORCE) &&
                GameState.coins == 145 && GameState.lifetimeCoins == 145, "No manual shop debit remains")
            GameState.recordFlight(0f, 1)
            record("selected-earlier-plane-survives-later-reward", GameState.currentPlane == PlaneType.CLASSIC &&
                GameState.lifetimeCoins == 146, "Only a newly reached aircraft milestone changes selection")
            reset(0)
            GameState.recordFlight(0f, 400)
            record("large-reward-applies-all-earned-growth", GameState.currentPlane == PlaneType.JET &&
                GameState.unlockedPlanes.size == 3 && Upgrade.entries.all { GameState.levelOf(it) == 4 } &&
                GameState.coins == 400, "One settlement can cross several automatic milestones")
            GameState.recordFlight(0f, 200)
            record("growth-caps-without-extra-aircraft", CoinGrowth.level(GameState.lifetimeCoins) == 5 &&
                CoinGrowth.nextThreshold(GameState.lifetimeCoins) == null && CoinGrowth.progress(GameState.lifetimeCoins) == 1f &&
                GameState.coins == 600 && GameState.unlockedPlanes.size == 3, "Five existing ability levels; exactly three aircraft")
            record("old-spent-coins-count-toward-growth", CoinGrowth.legacyEarnings(39,
                mapOf(Upgrade.THROW_FORCE to 3, Upgrade.GLIDE_DISTANCE to 0)) == 219,
                "Old level3 cost30+60+90 remains part of lifetime earnings")
            reset(39); GameState.upgrades[Upgrade.THROW_FORCE] = 5
            GameState.recordFlight(0f, 1)
            record("automatic-growth-preserves-stronger-old-upgrade", GameState.levelOf(Upgrade.THROW_FORCE) == 5 &&
                GameState.levelOf(Upgrade.GLIDE_DISTANCE) == 1, "Old purchased capability never decreases")
            reset(0); GameState.unlockedPlanes[PlaneType.JET] = true; GameState.currentPlane = PlaneType.JET
            GameState.recordFlight(0f, 1)
            record("automatic-growth-preserves-old-aircraft", GameState.isUnlocked(PlaneType.JET) &&
                GameState.currentPlane == PlaneType.JET, "Legacy unlocked aircraft remain usable")
            fun flight(earnedCoins: Int): Pair<Float, Float> {
                reset(0); GameState.recordFlight(0f, earnedCoins)
                val planeType = GameState.currentPlane
                var velocity = ThrowMotion.launchVelocity(Vector3(0f,0.6f,-3f), planeType, GameState.throwForceMultiplier())
                val initialSpeed = velocity.length()
                var position = Vector3(0f,1.5f,0f)
                repeat((GameConfig.PLANE_LIFETIME * 90).toInt()) {
                    if (position.y > 0f) {
                        val before = velocity
                        velocity = GlideMotion.velocity(before,planeType,GameState.glideBonus(),1f/90f)
                        position += (before+velocity)*(0.5f/90f)
                    }
                }
                return initialSpeed to -position.z
            }
            val profiles = listOf(0,40,120,240,400,600).map(::flight)
            record("automatic-evolution-improves-measured-launch-response", profiles.zipWithNext().all {
                it.second.first > it.first.first * 1.05f }, "Same hand velocity, all six production growth stages: $profiles")
            record("automatic-evolution-improves-natural-flight-range", profiles.zipWithNext().all {
                it.second.second > it.first.second * 1.03f }, "Same1.5m height and hand input; unrendered physics, not room distance: $profiles")
            val before = Vector3(0f,0f,-3f)
            val lower = GlideMotion.velocity(before,PlaneType.JET,1.24f,1f/90f)
            val higher = GlideMotion.velocity(before,PlaneType.JET,1.6f,1f/90f)
            record("higher-growth-reduces-forward-deceleration", kotlin.math.abs(higher.z) > kotlin.math.abs(lower.z),
                "Same airflow; lower=$lower higher=$higher")
        } finally {
            GameState.coins = coins; GameState.lifetimeCoins = lifetime; GameState.currentPlane = type
            GameState.unlockedPlanes.clear(); GameState.unlockedPlanes.putAll(unlocked)
            GameState.upgrades.clear(); GameState.upgrades.putAll(upgrades)
            GameState.challengeIndex = challenge; GameState.totalDistance = total; GameState.landingHits = hits
        }
    }
}
