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
    var bestDistance by mutableStateOf(0f)
    var totalDistance by mutableStateOf(0f)
    val unlockedPlanes = mutableStateMapOf(PlaneType.CLASSIC to true)
    var lastFlightWasRecord by mutableStateOf(false)
    var lastUnlockMessage by mutableStateOf("")
    var lastLaunchSpeed by mutableStateOf(0f)
    var challengeIndex by mutableIntStateOf(0)
    var lastChallengeCompleted by mutableStateOf(false)
    var lastChallengeTarget by mutableStateOf(0f)
    var landingHits by mutableIntStateOf(0)
    var lastLandingHit by mutableStateOf(false)
    var landingTargetText by mutableStateOf("")
    var currentDistance by mutableStateOf(0f)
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
        unlockedPlanes.clear()
        val unlocked = saved.getStringSet("unlockedPlanes", null)
        PlaneType.entries.filter { it == PlaneType.CLASSIC || it.name in unlocked.orEmpty() ||
            (unlocked == null && it == currentPlane) || totalDistance >= it.unlockDistance }
            .forEach { unlockedPlanes[it] = true }
        if (!isUnlocked(currentPlane)) currentPlane = PlaneType.CLASSIC
        Upgrade.entries.forEach { upgrades[it] = saved.getInt(it.name, 0).coerceIn(0, it.maxLevel) }
    }

    fun saveProgress() {
        // Debug regression input must never overwrite the player's persisted progress.
        if (HandState.testInput) return
        preferences?.edit()?.apply {
            putInt("coins", coins)
            putFloat("best", bestDistance)
            putFloat("totalDistance", totalDistance)
            putInt("challengeIndex", challengeIndex)
            putInt("landingHits", landingHits)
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

    fun challengeTarget(): Float? = FlightGoals.target(challengeIndex)

    fun objectiveText(): String {
        if (!firstThrowDone) return "先成功投掷一次"
        if (lastLandingHit) return if (lastTrickBonus > 0) "反弹命中落点 · +${8 + lastTrickBonus} 金币"
            else "命中真实落点 · +8 金币"
        if (landingTargetText.isNotEmpty()) return landingTargetText
        val target = challengeTarget()
        if (lastChallengeCompleted) return if (target != null)
            "达成 %.1f m · 下次 %.1f m".format(lastChallengeTarget, target)
        else "七项挑战完成 · 继续刷新纪录"
        return if (target != null) "本轮目标 %.1f m".format(target)
        else "挑战纪录 %.2f m".format(bestDistance)
    }

    var lastBounceCount by mutableIntStateOf(0)
    var lastTrickBonus by mutableIntStateOf(0)

    /** Book one completed flight; the gameplay lifecycle prevents duplicate settlement. */
    fun recordFlight(distance: Float, baseCoins: Int, landedInTarget: Boolean = false, bounces: Int = 0): Int {
        val meters = distance.coerceAtLeast(0f)
        val target = challengeTarget()
        lastChallengeTarget = target ?: 0f
        lastChallengeCompleted = target != null && meters >= target
        val challengeCoins = if (lastChallengeCompleted) FlightGoals.reward(challengeIndex) else 0
        if (lastChallengeCompleted) challengeIndex++
        if (FlightGoals.isFirstThrow(meters, lastLaunchSpeed)) recordFirstThrow()
        lastFlightWasRecord = meters > bestDistance + 0.01f
        bestDistance = maxOf(bestDistance, meters)
        totalDistance += meters
        val newlyUnlocked = PlaneType.entries.filter { !isUnlocked(it) && totalDistance >= it.unlockDistance }
        newlyUnlocked.forEach { unlockedPlanes[it] = true }
        lastUnlockMessage = newlyUnlocked.joinToString("、") { it.displayName }
        lastLandingHit = landedInTarget
        lastBounceCount = bounces.coerceIn(0, 2)
        lastTrickBonus = if (landedInTarget) lastBounceCount * 4 else 0
        if (landedInTarget) landingHits++
        val earned = baseCoins + meters.toInt() + challengeCoins + (if (landedInTarget) 8 else 0) + lastTrickBonus
        coins += earned
        saveProgress()
        return earned
    }

    fun levelOf(u: Upgrade): Int = upgrades[u] ?: 0

    /** Cost to go from `level` → `level+1`. */
    fun costAtLevel(u: Upgrade): Int = u.baseCost * (levelOf(u) + 1)

    /** Try to upgrade. Returns true if purchase succeeded. */
    fun tryUpgrade(u: Upgrade): Boolean {
        val lvl = levelOf(u)
        if (lvl >= u.maxLevel) return false
        val cost = u.baseCost * (lvl + 1)
        if (coins < cost) return false
        coins -= cost
        upgrades[u] = lvl + 1
        saveProgress()
        return true
    }

    /** Per-level bonus multiplier — upgrade levels 1..maxLevel. */
    fun throwForceMultiplier(): Float = 1f + 0.10f * levelOf(Upgrade.THROW_FORCE)
    fun glideBonus(): Float = 1f + 0.12f * levelOf(Upgrade.GLIDE_DISTANCE)

    fun resetDistance() {
        currentDistance = 0f
        currentFlightProgress = 0f
    }
}
