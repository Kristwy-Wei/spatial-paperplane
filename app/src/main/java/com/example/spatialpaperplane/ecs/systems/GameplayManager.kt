package com.example.spatialpaperplane.ecs.systems

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.spatialpaperplane.manager.MeshScanManager
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.components.FlightEnd
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorGradientMode
import com.pico.spatial.core.ecs.particle.ParticleColorType
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleIntVaryingProperty
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import kotlin.math.atan2
import kotlin.math.acos
import kotlin.random.Random
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.simulation.CollisionCastHitMode
import com.pico.spatial.core.ecs.simulation.CollisionGroup

/** Single flight lifecycle; all plane and effect transforms use the world scene roots. */
object GameplayManager {
    private var initialPlacementPending = false
    private var strandedSinceNs = 0L
    var cameraAnchor: Entity? = null
    var lastThrowRejection: String? = null
        internal set
    var lastThrowRejectedPosition: Vector3? = null
        internal set
    val planeRoot = Entity().apply { setName("PaperPlaneRoot") }
    private val fxRoot = Entity().apply { setName("FxRoot") }
    @Volatile var lastPinchValue = 0f
    @Volatile var lastPinching = false
    private var currentPlane: Entity? = null
    private val handler = Handler(Looper.getMainLooper())
    private val effectHandler = Handler(Looper.getMainLooper())
    private val effectPlayers = LinkedHashMap<Entity, AudioPlayerController?>()
    private val burstedPlanes = HashSet<Entity>()
    private var active = false
    private var flightSound: AudioResource? = null
    private var hitSound: AudioResource? = null
    private var flightPlayer: AudioPlayerController? = null

    fun loadSounds() {
        UnlockShowcaseFx.prepareResources()
        CatchCueFx.prepareResources()
        AirRingFx.prepareResources()
        if (flightSound == null) flightSound = AudioResource.load("paper-flight", "asset://audio/flight.wav").also { it.toGlobal() }
        if (hitSound == null) hitSound = AudioResource.load("paper-hit", "asset://audio/hit.wav").also { it.toGlobal() }
        currentPlane?.let(::prepareFlightSound)
    }

    private fun prepareFlightSound(plane: Entity) {
        if (flightPlayer?.valid == true && flightPlayer?.entity?.id == plane.id) return
        stopFlightSound()
        flightPlayer = flightSound?.let { plane.prepareAudio(it).apply { setLoop(true) } }
    }

    fun flightAudioPrepared(): Boolean = flightPlayer?.valid == true && (flightPlayer?.getDuration() ?: -1L) > 0L

    var lastHitAudioPosition: Vector3? = null
        private set
    var lastHitAudioValid = false
        private set

    // Keep native positional rendering; use gentler room-scale distance attenuation for quiet paper sounds.
    private fun soundDistance(position: Vector3, root: Entity): Float = cameraAnchor?.let {
        (position - root.convertPositionFrom(Vector3.ZERO, it)).length()
    } ?: 0f

    fun updateFlightSound(plane: Entity, speed: Float, flightTime: Float) {
        val position = plane.components[TransformComponent::class.java]?.position ?: return
        val volume = ((0.32f + speed * 0.055f).coerceAtMost(0.78f) /
            (1f + soundDistance(position, planeRoot) * 0.18f)) * (flightTime / 0.12f).coerceIn(0.6f, 1f)
        plane.components[ObjectAudioComponent::class.java]?.volume = volume
    }

    fun audioIsPlaying(): Boolean = flightPlayer?.isPlaying() == true
    fun activeEffectCount(): Int = fxRoot.getChildrenCount()
    fun activeBurstParticleCount(): Int = fxRoot.getChildren().sumOf {
        it.components[ParticleComponent::class.java]?.mainBurstCount?.value ?: 0
    }
    fun activeCollisionFlashCount(): Int = CollisionFlash.count()
    fun collisionFlashesHaveNoCollider(): Boolean = CollisionFlash.purelyVisual()
    fun activeRewardCoinCount(): Int = FlightRewardFx.count()
    fun rewardCoinsHaveNoCollider(): Boolean = FlightRewardFx.purelyVisual()

    private fun stopFlightSound() {
        flightPlayer?.stop()
        flightPlayer?.close()
        flightPlayer = null
    }

    fun initialize(worldRoot: Entity, camera: Entity) {
        cameraAnchor = camera
        worldRoot.addChild(planeRoot)
        worldRoot.addChild(fxRoot)
        LandingChallenge.initialize()
        BalloonChallenge.initialize()
        AirRingFx.initialize()
        BankShotChallenge.initialize()
        CatchCueFx.initialize()
        AimGuide.initialize()
        FlightPathFx.initialize()
        UnlockShowcaseFx.initialize()
        active = true
    }

    fun canThrow(): Boolean = active && GameState.roomReady && GameState.roomCalibrationConfirmed &&
        GameState.meshCount > 0 && currentPlane?.components?.get(TransformComponent::class.java)
            ?.position?.let { com.example.spatialpaperplane.manager.MeshScanManager.contains(it, planeRoot) } == true

    fun describeThrowBlock(): String = when {
        !active -> "gameplay paused"
        !GameState.roomCalibrationConfirmed -> "system room calibration not confirmed"
        GameState.meshCount == 0 -> "no room mesh"
        currentPlane == null -> "no plane"
        else -> "plane outside loaded mesh coverage"
    }

    fun onScanCoverageChanged() {
        if (!com.example.spatialpaperplane.manager.MeshScanManager.frozen) {
            LandingChallenge.clearTarget()
            BalloonChallenge.clearTargets()
        }
        refreshRoomReadiness()
        val plane = currentPlane ?: return
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (!active || comp.isBeingHeld || comp.hasHitMesh) return
        val position = plane.components[TransformComponent::class.java]?.position ?: return
        if (!com.example.spatialpaperplane.manager.MeshScanManager.contains(position, planeRoot)) {
            onPlaneExpired(plane, FlightEnd.SCAN_CHANGED)
        }
    }

    private fun placeIdlePlaneAboveScannedSurface() {
        val plane = currentPlane ?: return
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        val tx = plane.components[TransformComponent::class.java] ?: return
        val meshes = com.example.spatialpaperplane.manager.MeshScanManager
        if (!active || !comp.isBeingHeld || comp.hasHitMesh || GameState.planeGrabbed || !GameState.roomCalibrationConfirmed) return
        cameraAnchor?.let { camera ->
            val relative = tx.position - planeRoot.convertPositionFrom(Vector3.ZERO,camera)
            val far = relative.y < -0.50f || kotlin.math.sqrt(relative.x*relative.x+relative.z*relative.z) > 0.75f
            val now = android.os.SystemClock.elapsedRealtimeNanos()
            if (!far || !meshes.snapshotReady) strandedSinceNs = 0L
            else {
                if(strandedSinceNs == 0L) strandedSinceNs = now
                if(now-strandedSinceNs >= 300_000_000L) {
                    val forward = planeRoot.convertRotationFrom(Quat.identity(),camera).rotateVector(Vector3(0f,0f,-1f))
                    val horizontal = Vector3(forward.x,0f,forward.z)
                    val direction = if(horizontal.length()>0.01f) horizontal/horizontal.length() else Vector3(0f,0f,-1f)
                    val near = planeRoot.convertPositionFrom(Vector3.ZERO,camera)+direction*0.38f+Vector3(0f,-0.22f,0f)
                    if(meshes.contains(near,planeRoot)) {
                        tx.position = near; tx.quaternion = Quat(Vector3.UP,atan2(-direction.x,-direction.z))
                    }
                    strandedSinceNs = 0L
                }
            }
        }
        val offsets = listOf(Vector3.ZERO, Vector3(-0.08f,0f,0f), Vector3(0.08f,0f,0f),
            Vector3(0f,0f,-0.08f), Vector3(0f,0f,0.08f), Vector3(-0.16f,0f,0f),
            Vector3(0.16f,0f,0f), Vector3(0f,0f,-0.16f), Vector3(0f,0f,0.16f))
        for (offset in offsets) {
            val hit = planeRoot.scene?.rayCast(tx.position + offset + Vector3(0f,1f,0f), Vector3(0f,-1f,0f), 20f,
                CollisionCastHitMode.NEAREST, CollisionGroup(GameConfig.GROUP_SPATIAL_MESH), planeRoot)
                ?.results?.firstOrNull() ?: continue
            if (!meshes.isRoomMesh(hit.entity)) continue
            val resting = hit.position + Vector3(0f, PaperPlaneFactory.collisionSize(comp.planeType).y * 0.5f + 0.12f, 0f)
            if (offset == Vector3.ZERO && tx.position.y >= resting.y && meshes.contains(tx.position, planeRoot)) return
            if (!meshes.contains(resting, planeRoot)) continue
            tx.position = resting
            GameState.status = "靠近飞机，用拇指和食指轻捏"
            return
        }
    }

    fun refreshRoomReadiness() {
        // Native actor poses can settle after an anchor callback. Retry idle placement while
        // head tracking continues, instead of keeping an early below-surface placement forever.
        placeIdlePlaneAboveScannedSurface()
        val position = currentPlane?.components?.get(TransformComponent::class.java)?.position
        val physicsReady = position != null && planeRoot.scene?.rayCast(position, Vector3(0f,-1f,0f),20f,
            CollisionCastHitMode.NEAREST,CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),planeRoot)
            ?.results?.any { com.example.spatialpaperplane.manager.MeshScanManager.isRoomMesh(it.entity) } == true
        GameState.roomReady = active && !initialPlacementPending && GameState.roomCalibrationConfirmed && GameState.meshCount > 0 &&
            com.example.spatialpaperplane.manager.MeshScanManager.snapshotReady &&
            physicsReady && position != null && com.example.spatialpaperplane.manager.MeshScanManager.contains(position, planeRoot)
        if (position != null && !GameState.planeGrabbed && currentPlane?.components?.get(PaperPlaneComponent::class.java)?.isBeingHeld == true) {
            GameState.status = when {
                !GameState.roomCalibrationConfirmed -> "请先完成本房间标定"
                GameState.meshCount == 0 || !com.example.spatialpaperplane.manager.MeshScanManager.snapshotReady -> "正在读取已标定的房间"
                !GameState.roomReady -> "飞机位置尚未覆盖，请在更多里重新放置"
                GameState.status.startsWith("飞机位置") || GameState.status.startsWith("未读取房间") ||
                    GameState.status.startsWith("正在读取") || GameState.status.startsWith("请先完成") ->
                    "靠近飞机，用拇指和食指轻捏"
                else -> GameState.status
            }
        }
        GameState.roomReadStatus = when {
            !GameState.roomCalibrationConfirmed -> "请先完成本房间标定"
            GameState.meshCount == 0 || !com.example.spatialpaperplane.manager.MeshScanManager.snapshotReady -> "正在读取房间"
            GameState.roomReady -> "飞机当前位置已覆盖"
            else -> "飞机位置没有覆盖，请重新放置"
        }
    }

    fun spawnPlane(
        initialType: com.example.spatialpaperplane.data.PlaneType = GameState.currentPlane,
        forceRespawn: Boolean = false,
    ) {
        if (!active) return
        if (!forceRespawn && currentPlane?.components?.get(PaperPlaneComponent::class.java)?.hasHitMesh == false) return
        handler.removeCallbacksAndMessages(null)
        strandedSinceNs = 0L
        stopFlightSound()
        currentPlane?.destroy()
        burstedPlanes.clear()
        val plane = PaperPlaneFactory.create(initialType)
        planeRoot.addChild(plane)
        val camera = cameraAnchor ?: return
        initialPlacementPending = GameState.meshCount == 0 || !MeshScanManager.snapshotReady
        plane.components[TransformComponent::class.java]?.apply {
            val forward = planeRoot.convertRotationFrom(Quat.identity(), camera).rotateVector(Vector3(0f, 0f, -1f))
            val horizontal = Vector3(forward.x, 0f, forward.z)
            val reachDirection = if (horizontal.length() > 0.01f) horizontal / horizontal.length() else Vector3(0f,0f,-1f)
            position = planeRoot.convertPositionFrom(Vector3.ZERO, camera) + reachDirection * 0.38f + Vector3(0f,-0.22f,0f)
            quaternion = Quat(Vector3.UP, atan2(-forward.x, -forward.z))
        }
        currentPlane = plane
        GameState.planeGrabbed = false
        GameState.resetDistance()
        BalloonChallenge.newRound()
        GameState.status = if (GameState.meshCount == 0) "未读取房间。请先完成系统房间标定" else
            "靠近飞机，用拇指和食指轻捏"
        if (GameState.meshCount > 0 && !com.example.spatialpaperplane.manager.MeshScanManager.contains(
                plane.components[TransformComponent::class.java]!!.position, planeRoot)) {
            GameState.status = "飞机不在已标定范围内。请回到扫描的房间，再点重新放置"
        }
        placeIdlePlaneAboveScannedSurface()
        refreshRoomReadiness()
        if (initialPlacementPending) handler.postDelayed({
            if (currentPlane !== plane || GameState.planeGrabbed) return@postDelayed
            val tx = plane.components[TransformComponent::class.java] ?: return@postDelayed
            val forward = planeRoot.convertRotationFrom(Quat.identity(),camera).rotateVector(Vector3(0f,0f,-1f))
            val horizontal = Vector3(forward.x,0f,forward.z)
            val direction = if(horizontal.length()>0.01f) horizontal/horizontal.length() else Vector3(0f,0f,-1f)
            tx.position = planeRoot.convertPositionFrom(Vector3.ZERO,camera) + direction*0.38f + Vector3(0f,-0.22f,0f)
            tx.quaternion = Quat(Vector3.UP,atan2(-direction.x,-direction.z))
            initialPlacementPending=false
            refreshRoomReadiness()
        },1500)
        prepareFlightSound(plane)
        Log.d(GameConfig.LOG_TAG, "Plane spawned: $initialType pos=${plane.components[TransformComponent::class.java]?.position} parent=${plane.getParent()?.getName()}")
    }

    fun getCurrentPlane(): Entity? = currentPlane

    fun onPlaneGrabbed(plane: Entity) {
        UnlockShowcaseFx.clear()
        GameState.planeGrabbed = true
        prepareFlightSound(plane)
        setTrailEmitting(plane, false)
        GameState.status = "已抓住 · 在身前空处前甩并松手"
    }

    fun onPlaneReleased(plane: Entity) {
        val continuing = plane.components[PaperPlaneComponent::class.java]?.caughtInFlight == true
        plane.components[PaperPlaneComponent::class.java]?.let { comp ->
            comp.caughtInFlight = false
            val horizontal = Vector3(comp.velocity.x, 0f, comp.velocity.z)
            val nose = plane.components[TransformComponent::class.java]?.quaternion?.rotateVector(Vector3(0f, 0f, -1f))
                ?: Vector3(0f, 0f, -1f)
            val heading = if (horizontal.length() > 0.2f) horizontal else Vector3(nose.x, 0f, nose.z)
            if (heading.length() > 0.001f) comp.glideForward = heading / heading.length()
        }
        GameState.planeGrabbed = false
        GameState.lastChallengeCompleted = false
        GameState.lastLandingHit = false
        if (!continuing) {
            GameState.lastBounceCount = 0
            GameState.lastBounceBonus = 0
        }
        GameState.lastTrickBonus = 0
        GameState.lastRewardCoins = 0
        if (!continuing) {
            LandingChallenge.beginFlight()
            BankShotChallenge.beginFlight()
            GameState.resetDistance()
        }
        setTrailEmitting(plane, true)
        GameState.status = if (continuing) "接力飞行 · 路程和反弹继续累计" else "已出手 · 让飞机自然滑翔"
        prepareFlightSound(plane)
        updateFlightSound(plane, plane.components[PaperPlaneComponent::class.java]?.velocity?.length() ?: 0f, 0f)
        flightPlayer?.play()
        Log.d(GameConfig.LOG_TAG, "Spatial flight audio: valid=${flightPlayer?.valid} playing=${flightPlayer?.isPlaying()}")
    }

    private fun setTrailEmitting(plane: Entity, emitting: Boolean) {
        plane.components[ParticleComponent::class.java]?.isEmitting = emitting
    }

    fun onPlaneCaught(plane: Entity): Boolean {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return false
        if (!active || plane !== currentPlane || comp.isBeingHeld || comp.hasHitMesh) return false
        comp.isBeingHeld = true
        comp.caughtInFlight = true
        comp.catchCount++
        comp.velocity = Vector3.ZERO
        comp.reboundAge = 1f
        stopFlightSound()
        setTrailEmitting(plane,false)
        // Keep only actual flown distance/contacts; carrying never earns distance or coins.
        return true
    }

    fun tryBounce(plane: Entity, hitPosition: Vector3, normal: Vector3, meshId: Long?=null): Boolean {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return false
        if (!active || plane !== currentPlane || comp.hasHitMesh || comp.isBeingHeld) return false
        val response = BounceMotion.reflect(comp.velocity, normal, comp.bounceCount, Random.nextFloat()) ?: return false
        val tx = plane.components[TransformComponent::class.java] ?: return false
        comp.velocity = response.velocity
        comp.bounceCount++
        BankShotChallenge.observeBounce(hitPosition,normal,meshId)
        comp.lastBounceTime = comp.flightTime
        comp.reboundAge = 0f
        comp.lastBounceNormal = response.normal
        comp.lastBouncePosition = tx.position
        GameState.lastBounceCount = comp.bounceCount
        GameState.lastBounceBonus = com.example.spatialpaperplane.data.FlightRewards.bounceCoins(comp.bounceCount)
        GameState.bounceRevision++
        plane.components[ParticleComponent::class.java]?.apply {
            birthRate = 42f
            colorGradient = ParticleColorGradient(ImpactFeedback.color(comp.bounceCount, 0.85f),
                ImpactFeedback.color(comp.bounceCount, 0f), ParticleColorType.LINEAR,
                Color4(0f, 0f, 0f, 0f), ParticleColorGradientMode.LINEAR)
        }
        // Move only a small separating distance, within the actual committed room coverage.
        val separated = tx.position + response.normal * 0.012f
        if (MeshScanManager.contains(separated, planeRoot)) tx.position = separated
        val nosePosition = NoseContact.position(tx.position, tx.quaternion, comp.planeType)
        val contactRadius = NoseContact.size(comp.planeType).length() * 0.5f + 0.06f
        val contact = if ((hitPosition - nosePosition).length() <= contactRadius) hitPosition else nosePosition
        spawnCollisionBurst(fxRoot.convertPositionFrom(contact, planeRoot), comp.bounceCount)
        GameState.status = "💥 第 ${comp.bounceCount} 次反弹 · 连击 +${GameState.lastBounceBonus} 金币"
        Log.d(GameConfig.LOG_TAG, "Mesh bounce ${comp.bounceCount}: normal=$normal velocity=${comp.velocity}")
        return true
    }

    fun onMeshHit(plane: Entity, hitPosition: Vector3) {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (!active || plane !== currentPlane || comp.hasHitMesh || comp.isBeingHeld) return
        comp.hasHitMesh = true
        comp.endReason = FlightEnd.MESH_HIT
        comp.velocity = Vector3.ZERO
        stopFlightSound()
        setTrailEmitting(plane, false)
        val planePosition = plane.components[TransformComponent::class.java]?.position ?: return
        val transform = checkNotNull(plane.components[TransformComponent::class.java])
        val nosePosition = NoseContact.position(planePosition, transform.quaternion, comp.planeType)
        val contactRadius = NoseContact.size(comp.planeType).length() * 0.5f + 0.06f
        // Initial-overlap casts on this device can return a zero contact point. The cast still proves
        // a real mesh hit; keep its sound at the stopped aircraft rather than an unrelated origin.
        val contactPosition = if ((hitPosition - nosePosition).length() <= contactRadius) hitPosition else nosePosition
        if (burstedPlanes.add(plane)) spawnCollisionBurst(fxRoot.convertPositionFrom(contactPosition, planeRoot))
        val earned = GameState.recordFlight(GameState.currentDistance, GameConfig.COINS_PER_HIT,
            LandingChallenge.settle(contactPosition), comp.bounceCount, GameState.currentBalloonScore,GameState.interactionBonus())
        showReward(planePosition, earned)
        GameState.lastFlightDistance = GameState.currentDistance
        GameState.lastResult = "💥 碰到房间物体 · +%d 金币".format(earned) + achievementText()
        GameState.status = GameState.lastResult
        Log.d(GameConfig.LOG_TAG, "Plane hit mesh: distance=${GameState.currentDistance} earned=$earned coins=${GameState.coins}")
        scheduleRespawn(plane)
    }

    fun onPlaneExpired(plane: Entity, end: FlightEnd = FlightEnd.EXPIRED) {
        val comp = plane.components[PaperPlaneComponent::class.java] ?: return
        if (!active || plane !== currentPlane || comp.hasHitMesh) return
        comp.hasHitMesh = true
        GameState.lastFlightDistance = GameState.currentDistance
        comp.endReason = end
        comp.velocity = Vector3.ZERO
        stopFlightSound()
        setTrailEmitting(plane, false)
        val earned = awardFlight(1)
        plane.components[TransformComponent::class.java]?.position?.let { showReward(it, earned) }
        val reason = when (end) {
            FlightEnd.SCAN_BOUNDARY -> "到达已扫描房间边界"
            FlightEnd.SCAN_CHANGED -> "房间数据更新，本次飞行已停止"
            else -> "本次飞行结束"
        }
        GameState.lastResult = "%s · +%d 金币".format(reason, earned) + achievementText()
        GameState.status = GameState.lastResult
        Log.d(GameConfig.LOG_TAG, "Plane ended: reason=$reason distance=${GameState.currentDistance}")
        scheduleRespawn(plane)
    }

    private fun achievementText(): String {
        val primary = when {
            GameState.lastTrickBonus > 0 -> "反弹穿环 +${GameState.lastTrickBonus}"
            GameState.lastLandingHit -> "穿环成功"
            GameState.lastChallengeCompleted -> "挑战达成"
            GameState.lastFlightWasRecord -> "新纪录"
            else -> ""
        }
        val combo = if (GameState.lastBounceBonus > 0) " · ${GameState.lastBounceCount} 连反弹 +${GameState.lastBounceBonus}" else ""
        val balloons = if (GameState.lastBalloonScore > 0) " · 🎈 ${GameState.lastBalloonsPopped} 个 ${GameState.lastBalloonScore} 分" else ""
        val unlock = if (GameState.lastGrowthMessage.isNotEmpty()) " · ${GameState.lastGrowthMessage}" else ""
        return (if (primary.isNotEmpty()) " · $primary" else "") + combo + balloons + unlock
    }

    private fun awardFlight(base: Int): Int = GameState.recordFlight(GameState.currentDistance, base,
        landedInTarget = LandingChallenge.finishPassedThrough(),
        bounces = currentPlane?.components?.get(PaperPlaneComponent::class.java)?.bounceCount ?: 0,
        balloonScore = GameState.currentBalloonScore,interactionBonus=GameState.interactionBonus())

    private fun showReward(position: Vector3, earned: Int) {
        GameState.lastRewardCoins = earned
        GameState.rewardRevision++
        FlightRewardFx.spawn(fxRoot, fxRoot.convertPositionFrom(position, planeRoot), earned)
        UnlockShowcaseFx.showIfNew()
    }

    private fun scheduleRespawn(plane: Entity) {
        handler.postDelayed({
            if (active && currentPlane === plane) {
                if (GameState.lastLandingHit) {
                    LandingChallenge.nextTarget()
                    BalloonChallenge.clearTargets()
                }
                spawnPlane(forceRespawn = true)
            }
        }, (GameConfig.RESPAWN_DELAY * 1000).toLong())
    }

    fun switchPlane(type: com.example.spatialpaperplane.data.PlaneType): Boolean {
        if (!GameState.isUnlocked(type)) return false
        GameState.currentPlane = type
        GameState.saveProgress()
        spawnPlane(type, forceRespawn = true)
        return true
    }

    fun resume() { active = true }

    fun resetForPause() {
        GameState.planeGrabbed = false
        active = false
        stopFlightSound()
        effectHandler.removeCallbacksAndMessages(null)
        effectPlayers.values.forEach { player ->
            player?.let { if (it.isPlaying()) it.stop(); it.close() }
        }
        effectPlayers.clear()
        BalloonChallenge.reset()
        AirRingFx.reset()
        BankShotChallenge.reset()
        CatchCueFx.reset()
        AimGuide.reset()
        FlightPathFx.reset()
        CollisionFlash.reset()
        FlightRewardFx.reset()
        UnlockShowcaseFx.reset()
        GameState.lastRewardCoins = 0
        handler.removeCallbacksAndMessages(null)
        currentPlane?.destroy()
        currentPlane = null
        LandingChallenge.reset()
        fxRoot.getChildren().forEach { it.destroy() }
        flightSound?.close(); flightSound = null
        hitSound?.close(); hitSound = null
        GameState.resetDistance()
        burstedPlanes.clear()
    }

    // -------- FX helpers --------

    /**
     * Spawns a short-lived burst of sparks at [position]. Uses a tiny invisible
     * ModelEntity + ParticleComponent so we have something to parent to fxRoot
     * and automatically clean up after the burst finishes.
     */
    private fun removeEffect(burst: Entity) {
        effectPlayers.remove(burst)?.close()
        CollisionFlash.remove(burst)
        runCatching { burst.destroy() }
    }

    private fun spawnCollisionBurst(position: Vector3, bounceCount: Int = 0) {
        if (effectPlayers.size >= 6) removeEffect(effectPlayers.keys.first())
        val viewerDistance = soundDistance(position, fxRoot).coerceAtLeast(0.02f)
        val box = runCatching {
            MeshResource.createBox(Vector3(0.01f, 0.01f, 0.01f), 0f)
        }.getOrNull()
        val material = com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0f, 0f, 0f, 0f))
            setBlendingMode(com.pico.spatial.core.ecs.resource.BlendingMode.TRANSPARENT)
        }
        val burst = ModelEntity(box ?: MeshResource.createBox(Vector3(0.01f, 0.01f, 0.01f), 0f), material)
        burst.setName("FxBurst")
        burst.components[TransformComponent::class.java]?.position = position
        // The flash stays at contact; only its visual plane faces the viewer for legibility.
        cameraAnchor?.let { camera ->
            val towardCamera = fxRoot.convertPositionFrom(Vector3.ZERO, camera) - position
            if (towardCamera.length() > 0.001f) {
                val normal = towardCamera / towardCamera.length()
                val axis = Vector3.cross(Vector3(0f, 0f, 1f), normal)
                burst.components[TransformComponent::class.java]?.quaternion = if (axis.length() > 0.001f)
                    Quat(axis / axis.length(), acos(normal.z.coerceIn(-1f, 1f)))
                else if (normal.z < 0f) Quat(Vector3.UP, Math.PI.toFloat()) else Quat.identity()
            }
        }
        CollisionFlash.spawn(burst, bounceCount, viewerDistance)

        val pc = ParticleComponent()
        pc.maxParticleCount = ImpactFeedback.particles(bounceCount)
        pc.isLoop = false    // single burst
        pc.birthRate = 0f
        pc.mainBurstCount = ParticleIntVaryingProperty(value = pc.maxParticleCount)
        pc.mainBurstCycles = 1
        pc.mainBurstProbability = 1f
        pc.mainBurstStartTime = 0f
        pc.mainBurstTime = 0.1f
        pc.isEmitting = true
        pc.lifetime = 0.45f
        pc.startSize = minOf(0.026f, viewerDistance * 0.015f)
        pc.startSpeed = minOf(0.35f, viewerDistance * 0.12f)
        pc.emitSpreadingAngle = 180f   // hemispherical outward
        pc.emitterShape = ParticleEmitterShape(
            ParticleEmitterShapeType.SPHERE,
            Vector3.ZERO,
            ParticleEmissionLocation.VOLUME,
            minOf(0.018f, viewerDistance * 0.014f), 0f
        )
        pc.blendingMode = ParticleBlendingMode.ADDITIVE
        pc.isColorGradientEnabled = true
        pc.colorGradient = ParticleColorGradient(
            ImpactFeedback.color(bounceCount),
            ImpactFeedback.color(bounceCount, 0f),
            ParticleColorType.LINEAR,
            Color4(0f, 0f, 0f, 0f),
            ParticleColorGradientMode.LINEAR
        )
        burst.components.set(pc)
        fxRoot.addChild(burst)
        burst.components.set(ObjectAudioComponent(volume = 0.9f / (1f + soundDistance(position, fxRoot) * 0.14f),
            distanceAttenuationMode = DistanceAttenuationMode.FIXED, reverbVolume = 0.2f))
        val hitPlayer = hitSound?.let { burst.playAudio(it) }
        lastHitAudioPosition = burst.components[TransformComponent::class.java]?.position?.let {
            planeRoot.convertPositionFrom(it, fxRoot)
        }
        lastHitAudioValid = hitPlayer?.valid == true
        effectPlayers[burst] = hitPlayer
        Log.d(GameConfig.LOG_TAG, "Spatial hit audio: valid=${hitPlayer?.valid}")

        // Auto-cleanup after burst lifetime + small buffer.
        effectHandler.postDelayed({
            if (!effectPlayers.containsKey(burst)) return@postDelayed
            removeEffect(burst)
        }, 850L)
    }
}
