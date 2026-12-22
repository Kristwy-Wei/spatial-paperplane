package com.example.spatialpaperplane.ui

import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels

import android.util.Log
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.geometry.Offset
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
            registerSystem<BalloonChallengeSystem>()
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
                unregisterSystem<BalloonChallengeSystem>()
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
            GeneratedPlaneModels.prepare(context)
            GameplayManager.initialize(worldRoot, camera)
            LandingChallenge.root.components.set(AccessibilityComponent(label = "悬浮金环", value = "正在真实房间净空中准备金环")
                .apply { isAccessibilityElement = true })
            content.setAccessibilityActions(LandingChallenge.root, "challenge.landing-target") {}
            BalloonChallenge.root.components.set(AccessibilityComponent(label = "彩色气球挑战", value = "正在房间空处放置气球")
                .apply { isAccessibilityElement = true })
            content.setAccessibilityActions(BalloonChallenge.root, "challenge.room-balloons") {}
            AimGuide.root.components.set(AccessibilityComponent(label="飞行轨迹预览",value="捏住后预览滑翔和真实家具反弹路线")
                .apply {isAccessibilityElement=true})
            content.setAccessibilityActions(AimGuide.root,"flight.aim-guide") {}
            UnlockShowcaseFx.root.components.set(AccessibilityComponent(label="新飞机解锁展示",value="新飞机解锁后展开旋转展示")
                .apply {isAccessibilityElement=true})
            content.setAccessibilityActions(UnlockShowcaseFx.root,"growth.aircraft-unlock") {}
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
    var more by remember { mutableStateOf(false) }
    val reward = remember { Animatable(1f) }
    val comboPulse = remember { Animatable(0f) }
    val bankPulse = remember { Animatable(0f) }
    LaunchedEffect(GameState.bankShotRevision) {
        if(GameState.bankShotBonus>0) {bankPulse.snapTo(1f);bankPulse.animateTo(0f,tween(1000))}
    }
    LaunchedEffect(GameState.bounceRevision) {
        if (GameState.lastBounceCount > 0) {
            comboPulse.snapTo(1f)
            comboPulse.animateTo(0f, tween(750))
        }
    }
    LaunchedEffect(GameState.balloonRevision) {
        if (GameState.currentBalloonsPopped > 0) {
            comboPulse.snapTo(1f)
            comboPulse.animateTo(0f, tween(750))
        }
    }
    LaunchedEffect(GameState.airRingCleared) {
        if (GameState.airRingCleared) {
            comboPulse.snapTo(1f)
            comboPulse.animateTo(0f,tween(1000))
        }
    }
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
        modifier = Modifier
            .then(if (GameState.showHelp || !GameState.roomCalibrationConfirmed)
                Modifier.background(Color(0xDC111B22), RoundedCornerShape(12.dp)) else Modifier)
            .padding(12.dp).width(if (GameState.showHelp || !GameState.roomCalibrationConfirmed) 260.dp else 300.dp),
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
                Text("捏住飞机，在身前向前甩手并松开；轻甩近、用力甩远。",fontSize=15.sp,color=Color.White)
                Text("机头扎破气球赚分，穿过金环加奖励，借家具反弹继续飞。",fontSize=15.sp,color=Color.White)
                Text("金币累计自动进化飞机；飞回来可捏住再投，拿着移动不计分。",fontSize=14.sp,color=Color.White)
                Button(onClick = { GameState.showHelp = false }) { Text("回到游戏") }
            }
            else -> {
                val ink = Color(0xFFB4F6DF)
                val dim = Color(0xBB92CEBE)
                val showCurrent = GameState.planeGrabbed || (GameState.currentFlightProgress > 0f && GameState.lastRewardCoins == 0)
                val distance = if (showCurrent || GameState.currentDistance > 0f) GameState.currentDistance else GameState.lastFlightDistance
                val score = if (showCurrent || GameState.currentBalloonScore > 0) GameState.currentBalloonScore else GameState.lastBalloonScore
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("PAPER  /  ${GameState.currentPlane.name}", fontSize = 11.sp, color = dim,
                        fontFamily = FontFamily.Monospace)
                    Text("● ${GameState.coins}", fontSize = 13.sp, color = Color(0xFFFFD778),
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.graphicsLayer {
                            val pulse = kotlin.math.sin(reward.value * Math.PI).toFloat() * 0.13f
                            scaleX = 1f + pulse; scaleY = 1f + pulse
                        }.semantics { contentDescription = "金币 ${GameState.coins}" })
                }
                Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                    val mid = size.width * 0.5f; val y = size.height * 0.45f
                    drawLine(ink.copy(alpha=0.7f),Offset(0f,y),Offset(mid-22.dp.toPx(),y),1.dp.toPx())
                    drawLine(ink.copy(alpha=0.7f),Offset(mid+22.dp.toPx(),y),Offset(size.width,y),1.dp.toPx())
                    if(GameState.planeGrabbed) {
                        val aimColor=if(GameState.aimHint.contains("气球") || GameState.aimHint.contains("金环"))Color(0xFFFFD778) else ink
                        drawLine(aimColor,Offset(mid-12.dp.toPx(),y+5.dp.toPx()),Offset(mid-4.dp.toPx(),y-4.dp.toPx()),1.5.dp.toPx())
                        drawLine(aimColor,Offset(mid-4.dp.toPx(),y-4.dp.toPx()),Offset(mid+4.dp.toPx(),y-4.dp.toPx()),1.5.dp.toPx())
                        drawLine(aimColor,Offset(mid+4.dp.toPx(),y-4.dp.toPx()),Offset(mid+12.dp.toPx(),y+5.dp.toPx()),1.5.dp.toPx())
                    } else {
                        drawLine(ink,Offset(mid-15.dp.toPx(),y),Offset(mid-5.dp.toPx(),y),1.5.dp.toPx())
                        drawLine(ink,Offset(mid-5.dp.toPx(),y),Offset(mid,y+5.dp.toPx()),1.5.dp.toPx())
                        drawLine(ink,Offset(mid,y+5.dp.toPx()),Offset(mid+5.dp.toPx(),y),1.5.dp.toPx())
                        drawLine(ink,Offset(mid+5.dp.toPx(),y),Offset(mid+15.dp.toPx(),y),1.5.dp.toPx())
                    }
                    for (i in 0..12) {
                        val x=size.width*i/12f
                        drawLine(dim.copy(alpha=0.6f),Offset(x,y),Offset(x,y-(if(i%3==0)5.dp.toPx() else 2.dp.toPx())),1.dp.toPx())
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column {
                        Text("路程 / DIST", fontSize=10.sp, color=dim, fontFamily=FontFamily.Monospace)
                        Text("%05.2f m".format(distance),fontSize=27.sp,color=ink,fontFamily=FontFamily.Monospace)
                    }
                    Column(horizontalAlignment=androidx.compose.ui.Alignment.End) {
                        Text("气球 / SCORE",fontSize=10.sp,color=dim,fontFamily=FontFamily.Monospace)
                        Text("%03d".format(score),fontSize=25.sp,color=Color(0xFFFFD778),fontFamily=FontFamily.Monospace,
                            modifier=Modifier.graphicsLayer { scaleX=1f+comboPulse.value*0.08f;scaleY=1f+comboPulse.value*0.08f })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    val cue = when {
                        !GameState.roomReady -> "房间准备"
                        GameState.planeGrabbed -> GameState.aimHint.ifEmpty { "前甩 · 松手" }
                        GameState.airRingCleared -> "穿环成功 +8"
                        GameState.catchCueActive -> "捏住接力"
                        bankPulse.value>0f -> "反弹加分 +${GameState.bankShotBonus}"
                        comboPulse.value > 0f && GameState.currentBalloonsPopped > 0 -> "+${GameState.lastBalloonPoints} 分"
                        comboPulse.value > 0f && GameState.lastBounceCount > 0 -> "${GameState.lastBounceCount} 连反弹"
                        GameState.currentFlightProgress > 0f && GameState.lastRewardCoins == 0 -> "自然滑翔"
                        reward.value < 1f && GameState.lastRewardCoins > 0 -> "+${GameState.lastRewardCoins} 金币"
                        GameState.routeTargetCount>=3 -> "沿气球串线投掷"
                        else -> "靠近 · 轻捏"
                    }
                    Text(if(com.example.spatialpaperplane.BuildConfig.DEBUG && HandState.testInput) "自测中" else cue,
                        fontSize=13.sp,color=if(GameState.airRingCleared)Color(0xFFFFEAA2) else ink,
                        fontFamily=FontFamily.Monospace,
                        modifier=Modifier.graphicsLayer {
                            scaleX=1f+if(GameState.airRingCleared)comboPulse.value*0.12f else 0f
                            scaleY=scaleX
                        })
                    if (!GameState.airRingCleared && GameState.ringDirection.isNotEmpty()) {
                        val arrow=when(GameState.ringDirection) { "左侧"->"←";"右侧"->"→";"身后"->"↶";else->"↑" }
                        Text("$arrow 金环",fontSize=12.sp,color=Color(0xDDFFD778))
                    }
                    Text("⋯",fontSize=24.sp,color=if(GameState.planeGrabbed)dim.copy(alpha=0.3f) else ink,
                        modifier=Modifier.clickable(enabled=!GameState.planeGrabbed) { more=!more }
                            .semantics { contentDescription="更多" })
                }
                if (more) {
                    Column(Modifier.fillMaxWidth().background(Color(0xD9111B22),RoundedCornerShape(10.dp)).padding(10.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("飞机切换",fontSize=12.sp,color=dim)
                        PlaneType.entries.chunked(3).forEach { aircraft ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            aircraft.forEach { type ->
                                Button(onClick={GameplayManager.switchPlane(type)},modifier=Modifier.weight(1f)
                                    .semantics {contentDescription=type.displayName},
                                    enabled=GameState.isUnlocked(type) && !GameState.planeGrabbed) {
                                    Text((if(GameState.currentPlane==type)"✓ " else "")+type.shortName,fontSize=13.sp)
                                }
                            }
                        }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Button(onClick={more=false;GameState.showHelp=true},modifier=Modifier.weight(1f)) {Text("玩法说明",fontSize=13.sp)}
                            Button(onClick={GameplayManager.spawnPlane(forceRespawn=true);more=false},modifier=Modifier.weight(1f),
                                enabled=GameState.meshCount>0) {Text("重新放置",fontSize=13.sp)}
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            if (!GameState.roomReady) {
                            Text("房间标定",fontSize=12.sp,color=dim,modifier=Modifier.clickable(enabled=!GameState.roomCalibrationPending) {
                                more=false;RoomCalibrationLauncher.open(context)
                            }.semantics {contentDescription="重新标定房间"})
                            }
                            Text("收起",fontSize=12.sp,color=ink,modifier=Modifier.clickable {more=false}
                                .semantics {contentDescription="收起更多"})
                        }
                    }
                }
            }
        }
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
