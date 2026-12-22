package com.example.spatialpaperplane.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Mutable game progress kept in memory for this session. */
object GameState {
    private var preferences: SharedPreferences? = null
    var coins by mutableIntStateOf(0)
    var lifetimeCoins by mutableIntStateOf(0)
    var rewardRevision by mutableIntStateOf(0)
    var lastRewardCoins by mutableIntStateOf(0)
    var bounceRevision by mutableIntStateOf(0)
    var lastBounceBonus by mutableIntStateOf(0)
    var bestDistance by mutableStateOf(0f)
    var totalDistance by mutableStateOf(0f)
    val unlockedPlanes = mutableStateMapOf(PlaneType.CLASSIC to true)
    var lastFlightWasRecord by mutableStateOf(false)
    var lastUnlockMessage by mutableStateOf("")
    var unlockRevision by mutableIntStateOf(0)
    var lastUnlockedPlane by mutableStateOf<PlaneType?>(null)
    var unlockShowcaseActive by mutableStateOf(false)
    var lastGrowthMessage by mutableStateOf("")
    var lastLaunchSpeed by mutableStateOf(0f)
    var challengeIndex by mutableIntStateOf(0)
    var lastChallengeCompleted by mutableStateOf(false)
    var lastChallengeTarget by mutableStateOf(0f)
    var landingHits by mutableIntStateOf(0)
    var lastLandingHit by mutableStateOf(false)
    var landingTargetText by mutableStateOf("")
    var airRingCleared by mutableStateOf(false)
    var ringDirection by mutableStateOf("")
    var currentDistance by mutableStateOf(0f)
    var currentBalloonsPopped by mutableIntStateOf(0)
    var currentRoutePops by mutableIntStateOf(0)
    var routeTargetCount by mutableIntStateOf(0)
    var bankShotBonus by mutableIntStateOf(0)
    var bankShotRevision by mutableIntStateOf(0)
    var catchCueActive by mutableStateOf(false)
    fun interactionBonus(): Int = (if(routeTargetCount>=3 && currentRoutePops>=routeTargetCount)4 else 0)+bankShotBonus
    var availableBalloons by mutableIntStateOf(0)
    var currentBalloonScore by mutableIntStateOf(0)
    var lastBalloonsPopped by mutableIntStateOf(0)
    var lastBalloonScore by mutableIntStateOf(0)
    var bestBalloonScore by mutableIntStateOf(0)
    var balloonRevision by mutableIntStateOf(0)
    var lastBalloonPoints by mutableIntStateOf(0)
    var lastFlightDistance by mutableStateOf(0f)
    var showRoomMesh by mutableStateOf(false)
    var currentFlightProgress by mutableStateOf(0f)   // 0→PLANE_LIFETIME normalized
    var currentPlane by mutableStateOf(PlaneType.CLASSIC)
    val upgrades = mutableStateMapOf<Upgrade, Int>()

    /** Optional help shown inside the single HUD; it never gates hand input. */
    var showHelp by mutableStateOf(false)
    var meshCount by mutableIntStateOf(0)
    var roomReady by mutableStateOf(false)
    var roomReadStatus by mutableStateOf("正在检查当前房间…")
    var roomReadRevision by mutableIntStateOf(0)
    var roomReadAttempts by mutableIntStateOf(0)
    var roomCalibrationPending by mutableStateOf(false)
    var roomCalibrationReturns by mutableIntStateOf(0)
    var roomCalibrationError by mutableStateOf("")
    /** User confirmation of system calibration, independent of realtime Mesh availability. */
    var roomCalibrationConfirmed by mutableStateOf(false)
        private set
    var roomCalibrationAutoAttempted = false
    private var roomCalibrationLeftApp = false
    var status by mutableStateOf("正在读取已标定的房间…")
    var lastResult by mutableStateOf("")
    var handLabel by mutableStateOf("未检测到手")
    var pinching by mutableStateOf(false)
    var planeGrabbed by mutableStateOf(false)
    var aimHint by mutableStateOf("")
    var firstThrowDone by mutableStateOf(false)
        private set

    fun loadProgress(context: Context) {
        preferences = context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE)
        val saved = preferences ?: return
        firstThrowDone = saved.getBoolean("firstThrowDone", false)
        roomCalibrationConfirmed = saved.getBoolean("roomCalibrationConfirmed", false)
        roomCalibrationLeftApp = saved.getBoolean("roomCalibrationReturnPending", false)
        roomCalibrationPending = roomCalibrationLeftApp
        roomCalibrationAutoAttempted = roomCalibrationLeftApp
        coins = saved.getInt("coins", 0).coerceAtLeast(0)
        bestDistance = saved.getFloat("best", 0f).coerceAtLeast(0f)
        currentPlane = PlaneType.entries.firstOrNull { it.name == saved.getString("plane", "CLASSIC") }
            ?: PlaneType.CLASSIC
        totalDistance = saved.getFloat("totalDistance", 0f).coerceAtLeast(0f)
        challengeIndex = saved.getInt("challengeIndex", 0).coerceIn(0, FlightGoals.count)
        landingHits = saved.getInt("landingHits", 0).coerceAtLeast(0)
        bestBalloonScore = saved.getInt("bestBalloonScore", 0).coerceAtLeast(0)
        unlockedPlanes.clear()
        val unlocked = saved.getStringSet("unlockedPlanes", null)
        PlaneType.entries.filter { it == PlaneType.CLASSIC || it.name in unlocked.orEmpty() ||
            (unlocked == null && it == currentPlane) || (!saved.contains("lifetimeCoins") && totalDistance >= it.unlockDistance) }
            .forEach { unlockedPlanes[it] = true }
        if (!isUnlocked(currentPlane)) currentPlane = PlaneType.CLASSIC
        Upgrade.entries.forEach { upgrades[it] = saved.getInt(it.name, 0).coerceIn(0, it.maxLevel) }
        lifetimeCoins = if (saved.contains("lifetimeCoins")) saved.getInt("lifetimeCoins", coins).coerceAtLeast(coins)
            else CoinGrowth.legacyEarnings(coins, upgrades.toMap())
        applyCoinGrowth()
        // Persist the migration once so new automatic levels are never counted as old purchases.
        saveProgress()
    }

    fun saveProgress() {
        // Debug regression input must never overwrite the player's persisted progress.
        if (HandState.testInput) return
        preferences?.edit()?.apply {
            putInt("coins", coins)
            putInt("lifetimeCoins", lifetimeCoins)
            putFloat("best", bestDistance)
            putFloat("totalDistance", totalDistance)
            putInt("challengeIndex", challengeIndex)
            putInt("landingHits", landingHits)
            putInt("bestBalloonScore", bestBalloonScore)
            putStringSet("unlockedPlanes", unlockedPlanes.filterValues { it }.keys.map { it.name }.toSet())
            putString("plane", currentPlane.name)
            Upgrade.entries.forEach { putInt(it.name, levelOf(it)) }
        }?.apply()
    }

    fun recordFirstThrow() {
        if (HandState.testInput) return
        firstThrowDone = true
        preferences?.edit()?.putBoolean("firstThrowDone", true)?.apply()
    }

    fun beginRoomRead() {
        roomReadAttempts++
        if (roomCalibrationPending && roomCalibrationLeftApp) {
            roomCalibrationPending = false
            roomCalibrationLeftApp = false
            if (!HandState.testInput) preferences?.edit()?.putBoolean("roomCalibrationReturnPending", false)?.apply()
            roomCalibrationReturns++
            roomReadStatus = "已返回游戏，请确认本房间已完成系统标定"
        } else if (roomCalibrationPending) {
            roomReadStatus = "正在打开系统房间标定…"
        } else if (!roomCalibrationConfirmed) {
            roomReadStatus = "需要先完成本房间的系统标定"
        } else {
            roomReadStatus = "正在检查当前房间…"
        }
        roomCalibrationError = ""
    }

    fun calibrationOpened() {
        roomCalibrationConfirmed = false
        roomCalibrationLeftApp = false
        roomCalibrationPending = true
        roomReady = false
        if (!HandState.testInput) preferences?.edit()?.putBoolean("roomCalibrationConfirmed", false)?.apply()
    }

    fun roomPaused() {
        if (roomCalibrationPending) {
            roomCalibrationLeftApp = true
            if (!HandState.testInput) preferences?.edit()?.putBoolean("roomCalibrationReturnPending", true)?.apply()
        }
    }

    fun confirmRoomCalibration() {
        if (roomCalibrationPending || roomCalibrationReturns == 0) return
        roomCalibrationConfirmed = true
        if (!HandState.testInput) preferences?.edit()?.putBoolean("roomCalibrationConfirmed", true)?.apply()
        roomReadRevision++
    }

    fun isUnlocked(type: PlaneType): Boolean = unlockedPlanes[type] == true

    fun nextPlaneToUnlock(): PlaneType? = PlaneType.entries.firstOrNull { !isUnlocked(it) }

    fun growthText(): String {
        val next = CoinGrowth.nextThreshold(lifetimeCoins) ?: return "成长已满级 · 继续挑战反弹穿环和纪录"
        val nextType = CoinGrowth.planeAtLevel(CoinGrowth.level(lifetimeCoins) + 1)
        val change = if (!isUnlocked(nextType)) "进化为${nextType.displayName}" else "提升飞行能力"
        return "再赚 ${next - lifetimeCoins} 金币$change"
    }

    private fun applyCoinGrowth(announce: Boolean = false) {
        val level = CoinGrowth.level(lifetimeCoins)
        val gained = PlaneType.entries.filter { !isUnlocked(it) && lifetimeCoins >= CoinGrowth.threshold(it) }
        gained.forEach { unlockedPlanes[it] = true }
        if (gained.isNotEmpty()) currentPlane = gained.maxBy { it.ordinal }
        if (announce && gained.isNotEmpty()) {
            lastUnlockedPlane = currentPlane
            unlockRevision++
        }
        lastUnlockMessage = gained.joinToString("、") { it.displayName }
        Upgrade.entries.forEach { upgrades[it] = maxOf(levelOf(it), level.coerceAtMost(it.maxLevel)) }
    }

    fun challengeTarget(): Float? = FlightGoals.target(challengeIndex)

    fun objectiveText(): String {
        if (unlockShowcaseActive) return "解锁 · ${lastUnlockedPlane?.displayName.orEmpty()}"
        if (currentFlightProgress > 0f && currentBalloonsPopped > 0 && lastRewardCoins == 0)
            return "🎈 ${currentBalloonsPopped} 个 · ${currentBalloonScore} 分 · 继续扎破加分"
        if (!firstThrowDone) return "先成功投掷一次"
        if (lastLandingHit) return if (lastTrickBonus > 0) "反弹穿环 · +${8 + lastTrickBonus} 金币"
            else "穿过金环 · +8 金币"
        if (currentFlightProgress > 0f && lastRewardCoins == 0 && landingTargetText.isNotEmpty()) return landingTargetText
        return growthText()
    }

    var lastBounceCount by mutableIntStateOf(0)
    var lastTrickBonus by mutableIntStateOf(0)

    fun recordBalloonPop(): Int {
        val before = currentBalloonScore
        currentBalloonsPopped = CoinGrowth.add(currentBalloonsPopped, 1)
        currentBalloonScore = BalloonRewards.points(currentBalloonsPopped)
        lastBalloonPoints = (currentBalloonScore.toLong() - before).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        balloonRevision++
        return lastBalloonPoints
    }

    /** Book one completed flight; the gameplay lifecycle prevents duplicate settlement. */
    fun recordFlight(distance: Float, baseCoins: Int, landedInTarget: Boolean = false, bounces: Int = 0,
        balloonScore: Int = 0, interactionBonus: Int = 0): Int {
        val oldGrowthLevel = CoinGrowth.level(lifetimeCoins)
        val meters = if (distance.isFinite()) distance.coerceAtLeast(0f) else 0f
        val target = challengeTarget()
        lastChallengeTarget = target ?: 0f
        lastChallengeCompleted = target != null && meters >= target
        val challengeCoins = if (lastChallengeCompleted) FlightGoals.reward(challengeIndex) else 0
        if (lastChallengeCompleted) challengeIndex++
        if (FlightGoals.isFirstThrow(meters, lastLaunchSpeed)) recordFirstThrow()
        lastFlightWasRecord = meters > bestDistance + 0.01f
        bestDistance = maxOf(bestDistance, meters)
        totalDistance += meters
        lastLandingHit = landedInTarget
        lastBounceCount = bounces.coerceAtLeast(0)
        lastBounceBonus = FlightRewards.bounceCoins(lastBounceCount)
        lastTrickBonus = if (landedInTarget) (lastBounceCount.toLong() * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0
        if (landedInTarget) landingHits++
        lastBalloonScore = balloonScore.coerceAtLeast(0)
        lastBalloonsPopped = if (lastBalloonScore > 0) currentBalloonsPopped else 0
        bestBalloonScore = maxOf(bestBalloonScore, lastBalloonScore)
        val earned = (baseCoins.coerceAtLeast(0).toLong() + FlightRewards.distanceCoins(meters) + challengeCoins +
            (if (landedInTarget) 8 else 0) + lastTrickBonus + lastBounceBonus + BalloonRewards.coins(lastBalloonScore)+interactionBonus.coerceAtLeast(0))
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        coins = CoinGrowth.add(coins, earned)
        lifetimeCoins = CoinGrowth.add(lifetimeCoins, earned)
        applyCoinGrowth(announce = true)
        lastGrowthMessage = when {
            lastUnlockMessage.isNotEmpty() -> "自动进化为$lastUnlockMessage"
            CoinGrowth.level(lifetimeCoins) > oldGrowthLevel -> "飞行能力升级 · Lv.${CoinGrowth.level(lifetimeCoins)}"
            else -> ""
        }
        saveProgress()
        return earned
    }

    fun levelOf(u: Upgrade): Int = upgrades[u] ?: 0

    /** Cost to go from `level` → `level+1`. */
    fun costAtLevel(u: Upgrade): Int = u.baseCost * (levelOf(u) + 1)

    /** Legacy purchase entry is disabled; coins now advance automatic growth without a debit. */
    fun tryUpgrade(u: Upgrade): Boolean {
        return false
    }

    /** Per-level bonus multiplier — upgrade levels 1..maxLevel. */
    fun throwForceMultiplier(): Float = 1f + 0.10f * levelOf(Upgrade.THROW_FORCE)
    fun glideBonus(): Float = 1f + 0.12f * levelOf(Upgrade.GLIDE_DISTANCE)

    fun resetDistance() {
        currentDistance = 0f
        currentFlightProgress = 0f
        currentBalloonsPopped = 0
        currentBalloonScore = 0
    }
}
