package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import kotlinx.coroutines.delay

/** Actual ledger events, loaded SDK meshes, native audio and bounded showcase cleanup. */
internal object UnlockShowcaseSelfChecks {
    suspend fun run(record: (String,Boolean,Any)->Unit) {
        val coins=GameState.coins;val lifetime=GameState.lifetimeCoins;val type=GameState.currentPlane
        val unlocked=GameState.unlockedPlanes.toMap();val upgrades=GameState.upgrades.toMap()
        val challenge=GameState.challengeIndex;val revision=GameState.unlockRevision;val last=GameState.lastUnlockedPlane
        fun hasMesh(entity: com.pico.spatial.core.ecs.Entity): Boolean =
            entity.components[ModelComponent::class.java]!=null || entity.getChildren().any(::hasMesh)
        try {
            GameState.planeGrabbed=false
            GameState.coins=38;GameState.lifetimeCoins=38;GameState.challengeIndex=FlightGoals.count
            GameState.currentPlane=PlaneType.CLASSIC;GameState.unlockedPlanes.clear()
            GameState.unlockedPlanes[PlaneType.CLASSIC]=true
            UnlockShowcaseFx.reset()
            val initial=GameState.unlockRevision;val shows=UnlockShowcaseFx.shows
            GameState.recordFlight(0f,1);UnlockShowcaseFx.showIfNew()
            record("ordinary-reward-does-not-trigger-unlock-showcase",GameState.unlockRevision==initial &&
                UnlockShowcaseFx.activeModel()==null,"39 coins have no unlock event or display")
            GameState.recordFlight(0f,1);UnlockShowcaseFx.showIfNew()
            val model=checkNotNull(UnlockShowcaseFx.activeModel())
            record("real-unlock-reveals-new-aircraft-with-spatial-audio",GameState.unlockRevision==initial+1 &&
                UnlockShowcaseFx.shownType==PlaneType.GLIDER && hasMesh(model) &&
                UnlockShowcaseFx.lastAudioValid && GameState.unlockShowcaseActive,
                "Exactly40 coins displays the real loaded glider model and a valid native positional sound")
            GameState.recordFlight(0f,1);UnlockShowcaseFx.showIfNew()
            record("same-unlock-is-not-replayed-by-later-rewards",UnlockShowcaseFx.shows==shows+1 &&
                UnlockShowcaseFx.activeModel()===model,"A later coin cannot replay the existing unlock")
            val start=checkNotNull(model.components[TransformComponent::class.java]).position
            val coinsBefore=GameState.coins;val currentPlane=GameplayManager.getCurrentPlane()
            delay(850)
            val moved=checkNotNull(model.components[TransformComponent::class.java]).position
            val wings=model.getChildren().filter {it.getName().startsWith("PaperWing")}
            record("new-aircraft-rises-rotates-and-opens-wings",(moved-start).length()>0.05f &&
                wings.size==2 && wings.all {kotlin.math.abs(it.components[TransformComponent::class.java]!!.quaternion.z)<0.01f},
                "The actual model floats up and both articulated wing groups unfold")
            record("unlock-display-has-no-flight-collision-or-reward",UnlockShowcaseFx.purelyVisual() &&
                GameState.coins==coinsBefore && GameplayManager.getCurrentPlane()===currentPlane && currentPlane!==model,
                "Display has no PaperPlane, rigid body or collider; gameplay aircraft and ledger remain independent")
            GameplayManager.getCurrentPlane()?.let {GameplayManager.onPlaneGrabbed(it)}
            record("grabbing-clears-unlock-display-immediately",UnlockShowcaseFx.activeModel()==null &&
                !GameState.unlockShowcaseActive,"A new deliberate grab removes the celebration before gameplay")
            GameState.planeGrabbed=false
            GameState.recordFlight(0f,79);UnlockShowcaseFx.showIfNew()
            repeat(66) {UnlockShowcaseFx.update(0.05f)}
            UnlockShowcaseFx.initialize();UnlockShowcaseFx.showIfNew()
            record("showcase-expires-and-reentry-does-not-replay",UnlockShowcaseFx.activeModel()==null &&
                !GameState.unlockShowcaseActive,"3.2-second cleanup and scene reentry retain consumed event identity")
        } finally {
            UnlockShowcaseFx.clear()
            GameState.coins=coins;GameState.lifetimeCoins=lifetime;GameState.currentPlane=type
            GameState.unlockedPlanes.clear();GameState.unlockedPlanes.putAll(unlocked)
            GameState.upgrades.clear();GameState.upgrades.putAll(upgrades);GameState.challengeIndex=challenge
            GameState.unlockRevision=revision;GameState.lastUnlockedPlane=last
            UnlockShowcaseFx.reset()
        }
    }
}
