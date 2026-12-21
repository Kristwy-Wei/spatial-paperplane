package com.example.spatialpaperplane.ui

import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.spatialpaperplane.data.*
import com.example.spatialpaperplane.ecs.systems.*
import com.example.spatialpaperplane.manager.MeshScanManager
import com.example.spatialpaperplane.platform.RoomCalibrationLauncher
import com.example.spatialpaperplane.SHOP_WINDOW
import com.example.spatialpaperplane.SHOP_TAG
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.simulation.KinematicCollisionReportMode
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private const val HUD_ID = "paper_plane_hud"

@Composable
fun MainStage() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val handProvider = remember { HandTrackingProvider() }
    val headProvider = remember { HMDTrackingProvider() }
    val worldRoot = remember {
        Entity().apply {
            setName("PaperPlaneWorld")
            components.set(PhysicsWorldComponent().apply {
                gravity = Vector3.ZERO
                kinematicCollisionReportMode = KinematicCollisionReportMode.ALL
            })
        }
    }
    val camera = remember { Entity().apply { setName("TrackedHead") } }
    var sceneReady by remember { mutableStateOf(false) }
    LaunchedEffect(sceneReady, lifecycle, GameState.roomReadRevision) {
        if (!sceneReady) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            GameState.beginRoomRead()
            if (!GameState.roomCalibrationConfirmed) {
                GameState.roomReady = false
                GameState.status = "完成系统房间标定后才能抓取投掷"
                if (!GameState.roomCalibrationAutoAttempted &&
                    androidx.core.content.ContextCompat.checkSelfPermission(context,
                        "com.picovr.permission.SPATIAL_DATA") == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    GameState.roomCalibrationAutoAttempted = true
                    RoomCalibrationLauncher.open(context)
                }
                return@repeatOnLifecycle
            }
            GameplayManager.resume()
            registerSystem<HandThrowSystem>()
            registerSystem<FlightSystem>()
            registerSystem<LandingChallengeSystem>()
            registerSystem<CollisionFlashSystem>()
            registerSystem<FlightFeedbackSystem>()
            try {
                val result = handProvider.start()
                Log.d(GameConfig.LOG_TAG, "Hand provider: $result")
                Log.d(GameConfig.LOG_TAG, "Head provider: ${headProvider.start()}")
                launch {
                    var initialPlanePlaced = false
                    headProvider.dataFlow.collect { data ->
                        val pose = data.hmdPose
                        MeshScanManager.observeHead(pose.position)
                        camera.components[TransformComponent::class.java]?.apply {
                            position = worldRoot.convertPositionFrom(pose.position, null)
                            quaternion = worldRoot.convertRotationFrom(pose.rotation, null)
                        }
                        GameplayManager.refreshRoomReadiness()
                        if (!initialPlanePlaced && headProvider.state == DataProvider.State.STARTED &&
                            headProvider.supportState == DataProvider.SupportState.SUPPORTED) {
                            GameplayManager.spawnPlane()
                            initialPlanePlaced = true
                        }
                    }
                }
                MeshScanManager.start(GameplayManager::onScanCoverageChanged)
                launch {
                    delay(10_000)
                    if (!GameState.roomReady) {
                        GameState.roomReadStatus = "当前位置覆盖不足，请重新放置或读取房间"
                    }
                }
                GameplayManager.loadSounds()
                handProvider.dataFlow.collect { data ->
                    if (HandState.testInput) return@collect
                    HandState.publishFrame(data.right,data.left,android.os.SystemClock.elapsedRealtimeNanos())
                    GameState.handLabel = when {
                        data.right != null -> "右手已识别"
                        data.left != null -> "左手已识别"
                        else -> "未检测到手"
                    }
                }
            } finally {
                handProvider.stop()
                headProvider.stop()
                HandState.publishFrame(null,null,0L)
                GameState.roomReady = false
                unregisterSystem<HandThrowSystem>()
                unregisterSystem<FlightSystem>()
                unregisterSystem<LandingChallengeSystem>()
                unregisterSystem<CollisionFlashSystem>()
                unregisterSystem<FlightFeedbackSystem>()
                MeshScanManager.stop()
                GameplayManager.resetForPause()
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) GameState.roomPaused()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); GeneratedPlaneModels.release() }
    }
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        initial = { content, attachments ->
            content.addEntity(worldRoot)
            worldRoot.addChild(camera)
            worldRoot.addChild(MeshScanManager.root)
            GeneratedPlaneModels.prepare()
            GameplayManager.initialize(worldRoot, camera)
            LandingChallenge.root.components.set(AccessibilityComponent(label = "真实房间落点", value = "尚未准备真实落点")
                .apply { isAccessibilityElement = true })
            content.setAccessibilityActions(LandingChallenge.root, "challenge.landing-target") {}
            // FlightSystem owns swept contacts and responses. Native queued Enter/Update
            // events must not settle an aircraft that has just reflected from that surface.
            // Keep the compact HUD in the same place relative to the head.
            attachments.entity("paper_plane_hud")?.let { hud ->
                worldRoot.addChild(hud)
                hud.components.set(AnchorComponent(AnchorTarget.createCameraTarget(), AnchorComponent.TrackingMode.CONTINUOUS)
                    .apply { positionOffset = Vector3(0f, 0.36f, -1.2f) })
                hud.components.set(AccessibilityComponent(label = "飞行状态", value = "路程、金币和当前动作")
                    .apply { isAccessibilityElement = true })
                content.setAccessibilityActions(hud, "panel.flight-hud") {}
            }
            sceneReady = true
            Log.d(GameConfig.LOG_TAG, "Scene ready: shared world, kinematic reporting ALL")
        },
        attachments = {
            AttachmentPanel(HUD_ID) { HudPanel() }
        },
    )
}

// ---------------------------------------------------------------------------
// HUD + Shop + Guide Panels
// ---------------------------------------------------------------------------

@Composable
private fun HudPanel() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    var more by remember { mutableStateOf(false) }
    val reward = remember { Animatable(1f) }
    LaunchedEffect(GameState.rewardRevision) {
        if (GameState.rewardRevision > 0 && GameState.lastRewardCoins > 0) {
            reward.snapTo(0f)
            reward.animateTo(1f, tween(1500))
        }
    }
    LaunchedEffect(GameState.planeGrabbed) {
        if (GameState.planeGrabbed) more = false
    }
    Column(
        modifier = Modifier.background(Color(0xCC1A1A1A), RoundedCornerShape(12.dp))
            .padding(12.dp).width(260.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            !GameState.roomCalibrationConfirmed -> {
                Text("准备房间", fontSize = 18.sp, color = Color.White)
                Text(GameState.roomReadStatus, fontSize = 14.sp, color = Color.White)
                RoomPreparationControls()
            }
            GameState.showHelp -> {
                Text("轻捏 → 前甩 → 松手", fontSize = 18.sp, color = Color.White)
                Text("靠近飞机，捏合拇指和食指。抓住后在身前空处前甩松手，不用举过头；让手保持在视野内。轻甩近、用力甩远，松手后自然滑翔。",
                    fontSize = 15.sp, color = Color.White)
                Text("飞行结束会结算金币并重生，没有生命次数限制。", fontSize = 14.sp, color = Color.White)
                Text("累计获得40金币自动进化滑翔机，120金币进化喷气式；之后继续自动提升能力，升级不扣金币。", fontSize = 14.sp, color = Color.White)
                Text("看到金色圆环时，投掷让飞机落入圆环。圆环在真实平整表面上，命中加 8 金币；拿过去轻放不算。", fontSize = 14.sp, color = Color.White)
                Text("墙面、家具边缘最多反弹两次；落地或落到桌面会结束。反弹后命中圆环，每次反弹再加 4 金币。", fontSize = 14.sp, color = Color.White)
                Button(onClick = { GameState.showHelp = false }) { Text("回到游戏") }
            }
            more -> {
                Button(onClick = { more = false }) { Text("回到游戏") }
                Button(onClick = { more = false; GameState.showHelp = true }) { Text("玩法说明") }
                Button(onClick = { scope.launch { navigator.openWindowContainer(SHOP_WINDOW, SHOP_TAG); more = false } }) {
                    Text("飞机切换")
                }
                Button(onClick = { GameplayManager.spawnPlane(forceRespawn = true); more = false },
                    enabled = GameState.meshCount > 0) { Text("重新放置飞机") }
                Button(onClick = { RoomCalibrationLauncher.open(context) }, enabled = !GameState.roomCalibrationPending) {
                    Text("重新标定房间")
                }
                Text("挑战纪录 ${"%.2f".format(GameState.bestDistance)} m", fontSize = 14.sp, color = Color.White)
                Text("累计路程 ${"%.1f".format(GameState.totalDistance)} m", fontSize = 14.sp, color = Color.White)
                Text("单次挑战 ${GameState.challengeIndex}/${com.example.spatialpaperplane.data.FlightGoals.count}", fontSize = 14.sp, color = Color.White)
                Text("真实落点命中 ${GameState.landingHits} 次", fontSize = 14.sp, color = Color.White)
                GameState.nextPlaneToUnlock()?.let { next ->
                    Text("再赚 ${(CoinGrowth.threshold(next) - GameState.lifetimeCoins).coerceAtLeast(0)} 金币进化${next.displayName}",
                        fontSize = 14.sp, color = Color.White)
                }
                Text("累计获得 ${GameState.lifetimeCoins} 金币 · 自动成长", fontSize = 14.sp, color = Color.White)
            }
            else -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val distance = if (GameState.currentDistance > 0f) GameState.currentDistance else GameState.lastFlightDistance
                    Text("路程 ${"%.2f".format(distance)} m", fontSize = 18.sp, color = Color.White)
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                        Text("金币 ${GameState.coins}", fontSize = 18.sp, color = Color(0xFFFFC107),
                            modifier = Modifier.graphicsLayer {
                                val pulse = kotlin.math.sin(reward.value * Math.PI).toFloat() * 0.13f
                                scaleX = 1f + pulse; scaleY = 1f + pulse
                            })
                        if (reward.value < 1f && GameState.lastRewardCoins > 0) {
                            Text("+${GameState.lastRewardCoins} 金币", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFD54F), modifier = Modifier.graphicsLayer {
                                    alpha = (1f - ((reward.value - 0.7f) / 0.3f).coerceIn(0f, 1f))
                                    translationY = -reward.value * 10f
                                })
                        }
                    }
                }
                Text(GameState.objectiveText(), fontSize = 14.sp, color = Color.White)
                Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x553F3F3F))) {
                    Box(Modifier.fillMaxWidth(CoinGrowth.progress(GameState.lifetimeCoins)).height(3.dp).background(Color(0xFFFFC107)))
                }
                Text(if (com.example.spatialpaperplane.BuildConfig.DEBUG && HandState.testInput)
                    "正在自动自测" else GameState.status, fontSize = 16.sp, color = Color.White)
                Button(onClick = { more = true }, enabled = !GameState.planeGrabbed) { Text("更多") }
            }
        }
    }
}

@Composable
fun UpgradeShopWindow() {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .background(Color(0xCC263238), RoundedCornerShape(12.dp))
            .padding(12.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("✈ 飞机切换", fontSize = 16.sp, color = Color(0xFFFFC107),
            fontWeight = FontWeight.Bold)
        Text("当前飞机: ${GameState.currentPlane.displayName}", fontSize = 13.sp, color = Color.White)
        Text("金币：${GameState.coins}", fontSize = 16.sp, color = Color(0xFFFFC107))
        Text("累计获得 ${GameState.lifetimeCoins} 金币", fontSize = 13.sp, color = Color.White)
        Text(GameState.growthText(), fontSize = 13.sp, color = Color.White)
        Button(onClick = { scope.launch { navigator.closeWindowContainer(SHOP_WINDOW, SHOP_TAG) } }) {
            Text("返回飞行")
        }

        Spacer(Modifier.height(4.dp))
        Text("— 飞机款式 —", fontSize = 12.sp, color = Color(0xFFB0BEC5))
        PlaneType.entries.forEach { plane ->
            val isSelected = plane == GameState.currentPlane
            val unlocked = GameState.isUnlocked(plane)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "选择${plane.displayName}" }
                    .clickable(enabled = unlocked && !isSelected) {
                        GameplayManager.switchPlane(plane)
                    }
                    .background(
                        if (isSelected) Color(0xFF1976D2) else Color(0xFF37474F),
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("✈ ${plane.displayName}", fontSize = 13.sp, color = Color.White)
                Text(
                    text = when {
                        isSelected -> "✓ 使用中"
                        unlocked -> "点击切换"
                        else -> "再赚 ${(CoinGrowth.threshold(plane) - GameState.lifetimeCoins).coerceAtLeast(0)} 金币进化"
                    },
                    fontSize = 12.sp,
                    color = if (isSelected) Color(0xFFFFEB3B) else Color(0xFFB0BEC5)
                )
            }
        }

        Text("金币自动推动成长，升级不扣金币。", fontSize = 13.sp, color = Color(0xFFB0BEC5))
    }
}

@Composable
private fun RoomPreparationControls() {
    val context = LocalContext.current
    if (GameState.roomCalibrationError.isNotEmpty()) {
        Text(GameState.roomCalibrationError, fontSize = 12.sp, color = Color(0xFFFFC107))
    }
    Button(
        onClick = { RoomCalibrationLauncher.open(context) },
        enabled = !GameState.roomCalibrationPending,
        modifier = Modifier.semantics { contentDescription = "打开系统房间标定" },
    ) { Text("系统房间标定") }
    if (!GameState.roomCalibrationConfirmed) {
        Button(
            onClick = { GameState.confirmRoomCalibration() },
            enabled = !GameState.roomCalibrationPending && GameState.roomCalibrationReturns > 0,
            modifier = Modifier.semantics { contentDescription = "确认本房间已完成系统标定" },
        ) { Text("本房间已完成系统标定") }
    }
}
