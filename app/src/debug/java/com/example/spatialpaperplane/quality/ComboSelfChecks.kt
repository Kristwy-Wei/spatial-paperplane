package com.example.spatialpaperplane.quality

import android.content.Context
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject

/**13 checks; callback effect fixtures are separate from the native third-contact test. */
internal object ComboSelfChecks {
    private fun descendants(root: Entity): List<Entity> = listOf(root) + root.getChildren().flatMap(::descendants)

    fun run(context: Context, record: (String, Boolean, Any) -> Unit) {
        var velocity = Vector3(5f, 0f, 0f)
        val speeds = arrayListOf(velocity.length())
        var count = 0
        repeat(6) { index ->
            val normal = Vector3(if (velocity.x > 0) -1f else 1f, 0f, 0f)
            val reflected = BounceMotion.reflect(velocity, normal, index, 0.5f)
            if (reflected != null) { velocity = reflected.velocity; speeds.add(velocity.length()); count++ }
        }
        record("six-natural-reflections-have-no-count-stop", count == 6 && velocity.length() > 0.65f, speeds)
        record("every-combo-contact-dissipates-energy", speeds.zipWithNext().all { it.second < it.first }, speeds)
        val bonuses = (1..9).map(FlightRewards::bounceCoins)
        record("progressive-contact-reward-schedule", bonuses == listOf(2,5,9,14,20,27,35,44,53), bonuses)
        record("distance-reward-is-two-coins-per-meter", listOf(0.1f,0.5f,1f,2.5f,5f).map(FlightRewards::distanceCoins) ==
            listOf(0,1,2,5,10), "Fractional horizontal distance earns coins at half-meter steps")
        record("distance-and-combo-rewards-are-monotonic", (1..8).all { n ->
            FlightRewards.bounceCoins(n+1) > FlightRewards.bounceCoins(n) &&
                FlightRewards.distanceCoins(n+0.5f) > FlightRewards.distanceCoins(n.toFloat()) }, bonuses)
        val coins = GameState.coins; val lifetime = GameState.lifetimeCoins; val planeType = GameState.currentPlane
        val unlocked = GameState.unlockedPlanes.toMap(); val upgrades = GameState.upgrades.toMap()
        val total = GameState.totalDistance; val challenge = GameState.challengeIndex; val best = GameState.bestDistance
        try {
            GameState.challengeIndex = FlightGoals.count
            val earned = GameState.recordFlight(2f,1,false,6)
            record("six-bounces-earn-reward-without-landing-target", earned == 32 && GameState.lastBounceBonus == 27 &&
                GameState.lastTrickBonus == 0, "Base1 + distance4 + combo27 =32; actual=$earned combo=${GameState.lastBounceBonus}")
            GameState.coins = 0; GameState.lifetimeCoins = 0; GameState.currentPlane = PlaneType.CLASSIC
            GameState.upgrades.clear(); GameState.unlockedPlanes.clear(); GameState.unlockedPlanes[PlaneType.CLASSIC] = true
            val first = GameState.recordFlight(2f,1,false,3)
            val second = GameState.recordFlight(4f,1,false,5)
            record("combo-earnings-drive-automatic-plane-growth", first == 14 && second == 29 && GameState.coins == 43 &&
                GameState.lifetimeCoins == 43 && GameState.currentPlane == PlaneType.GLIDER, "Real ledger crosses40 without debit")
            record("reward-arithmetic-is-bounded", FlightRewards.bounceCoins(Int.MAX_VALUE) == Int.MAX_VALUE &&
                FlightRewards.distanceCoins(Float.MAX_VALUE) == Int.MAX_VALUE && FlightRewards.distanceCoins(Float.NaN) == 0,
                "Large or invalid values cannot overflow the coin ledger")
        } finally {
            GameState.coins = coins; GameState.lifetimeCoins = lifetime; GameState.currentPlane = planeType
            GameState.unlockedPlanes.clear(); GameState.unlockedPlanes.putAll(unlocked)
            GameState.upgrades.clear(); GameState.upgrades.putAll(upgrades)
            GameState.totalDistance = total; GameState.challengeIndex = challenge; GameState.bestDistance = best
        }
        record("near-view-impact-radius-stays-small", listOf(0.15f,0.3f,0.6f,1f,3f).all { distance ->
            (1..12).all { ImpactFeedback.radius(distance,it) / distance <= 0.0551f && ImpactFeedback.particles(it) <= 160 } },
            "At most about6.3degrees diameter; more contacts add color/detail, not a fullscreen ring")
        val models = PlaneType.entries.map { PaperPlaneFactory.create(it,4) }
        try {
            val authored = PlaneType.entries.map { type -> JSONObject(context.assets.open("models/${type.name.lowercase()}.json")
                .bufferedReader().use { it.readText() }).let { it.optJSONObject("normalizedWingPivots") ?: it.getJSONObject("authoredWingPivots") } }
            record("generated-wings-retain-source-authored-pivots", models.zip(authored).all { (model, metadata) ->
                listOf("PaperWingLeft","PaperWingRight").all { name ->
                    val tx = model.getChildren().single { it.getName() == name }.components[TransformComponent::class.java]!!
                    val expected = metadata.getJSONArray(name)
                    (tx.position - Vector3(expected.getDouble(0).toFloat(),expected.getDouble(1).toFloat(),
                        expected.getDouble(2).toFloat())).length() < 0.00001f
                } }, "Actual SDK hinge positions compared with corrected normalized spine pivots")
            record("late-fold-details-follow-authored-wing-height", models.take(2).zip(authored.take(2)).all { (model, metadata) ->
                val height = (metadata.getJSONArray("PaperWingLeft").getDouble(1) + metadata.getJSONArray("PaperWingRight").getDouble(1)) * 0.5
                val detail = model.getChildren().single { it.getName() == "AdvancedOrigamiFolds" }
                kotlin.math.abs(detail.components[TransformComponent::class.java]!!.position.y - height) < 0.0001
            }, "Generated jet spine height replaces the old zero-height placement")
            val advanced=models.drop(2).map(::descendants)
            record("advanced-airframes-use-generated-parts-without-legacy-folds",advanced.all {nodes ->
                nodes.none {it.getName()=="AdvancedOrigamiFolds" || it.getName()=="WingtipFold"} &&
                    nodes.count {it.getName() in listOf("PaperWingLeft","PaperWingRight")}==2
            },"Advanced loaded models retain both generated wing groups and omit obsolete floating gold decorations")
        } finally { models.forEach { it.destroy() } }

        GameplayManager.spawnPlane(forceRespawn = true)
        val plane = checkNotNull(GameplayManager.getCurrentPlane())
        val comp = checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val tx = checkNotNull(plane.components[TransformComponent::class.java])
        comp.isBeingHeld = false
        GameplayManager.onPlaneReleased(plane)
        var accepted = 0
        repeat(3) {
            comp.velocity = Vector3(3f,0f,0f)
            if (GameplayManager.tryBounce(plane,tx.position,Vector3(-1f,0f,0f))) accepted++
        }
        val stacked = GameplayManager.activeEffectCount()
        GameplayManager.resetForPause()
        record("combo-effects-stack-and-pause-cleans-them", accepted == 3 && stacked in 3..6 &&
            GameplayManager.activeEffectCount() == 0 && GameplayManager.activeCollisionFlashCount() == 0,
            "Three isolated effect callbacks, not native contact evidence; peak=$stacked")
        GameplayManager.resume(); GameplayManager.loadSounds(); GameplayManager.spawnPlane(forceRespawn = true)
    }
}
