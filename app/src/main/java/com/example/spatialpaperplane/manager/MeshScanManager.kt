package com.example.spatialpaperplane.manager

import android.util.Log
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.ecs.simulation.CollisionFilter
import com.pico.spatial.core.ecs.simulation.CollisionGroup
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.core.math.Vector3
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Subscribes to spatial mesh updates (scanned real-room geometry) and creates
 * a CollisionComponent-equipped Entity for every mesh anchor so paper planes
 * collide with furniture and walls instead of flying through them.
 *
 * Adapted from the official PICO Spatial Mesh sample.
 */
object MeshScanManager {
    val root = Entity().apply { setName("SpatialMeshRoot") }

    private val meshes = HashMap<UUID, Entity>()
    private val loadJobs = HashMap<UUID, Job>()
    private val requestIds = HashMap<UUID, Long>()
    private var nextRequestId = 0L
    private val roomEntityIds = HashSet<Long>()
    private val coverage = HashMap<UUID, RoomCoverageSnapshot>()
    private var subscription: Cancellable? = null
    private var scope: CoroutineScope? = null
    private data class Bounds(val min: Vector3, val max: Vector3)
    private var bounds: Bounds? = null
    private var onCoverageChanged: (() -> Unit)? = null
    var coverageRevision = 0L
        private set
    var loadingStage = "stopped"
        private set
    val trackingState: String get() = MeshTrackingManager.state.name
    var frozen = false
        private set

    /** Keep the loaded real geometry stable during play; the tracking provider stays alive. */
    fun freeze(): Boolean {
        if (frozen) return true
        if (!GameState.roomReady || meshes.isEmpty() || root.scene == null) return false
        frozen = true
        subscription?.cancel()
        subscription = null
        loadJobs.values.toList().forEach { it.cancel() }
        loadJobs.clear()
        requestIds.clear()
        loadingStage = "frozen:${meshes.size}"
        return true
    }

    fun isRoomMesh(entity: Entity): Boolean = entity.id in roomEntityIds
    fun setPreviewVisible(visible: Boolean) {
        GameState.showRoomMesh = visible
        meshes.values.forEach { it.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = visible }
    }
    fun boundsSummary(): String = bounds?.let {
        "min=${it.min.x},${it.min.y},${it.min.z} max=${it.max.x},${it.max.y},${it.max.z}"
    } ?: "empty"

    /** A downward intersection with the last committed real scan, without native-query timing. */
    fun contains(position: Vector3, referenceEntity: Entity = root): Boolean {
        val envelope = bounds ?: return false
        if (root.scene == null || coverage.isEmpty()) return false
        val point = if (referenceEntity.id == root.id) position else root.convertPositionFrom(position, referenceEntity)
        val inEnvelope = point.x in (envelope.min.x + 0.18f)..(envelope.max.x - 0.18f) &&
            // Keep the center above real geometry while allowing the thin plane to contact the scanned floor.
            point.y in envelope.min.y..(envelope.max.y - 0.05f) &&
            point.z in (envelope.min.z + 0.18f)..(envelope.max.z - 0.18f)
        if (!inEnvelope) return false
        return coverage.values.any { it.coversBelow(point) }
    }

    private fun publishCoverage() {
        bounds = if (coverage.isEmpty()) null else Bounds(
            Vector3(coverage.values.minOf { it.min.x }, coverage.values.minOf { it.min.y }, coverage.values.minOf { it.min.z }),
            Vector3(coverage.values.maxOf { it.max.x }, coverage.values.maxOf { it.max.y }, coverage.values.maxOf { it.max.z }),
        )
        GameState.meshCount = meshes.size
        loadingStage = "receiving-geometry:${meshes.size}"
        coverageRevision++
        onCoverageChanged?.invoke()
    }

    fun start(onCoverageChanged: (() -> Unit)? = null) {
        if (scope != null || subscription != null) stop()
        this.onCoverageChanged = onCoverageChanged
        scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        val owner = checkNotNull(scope)
        loadingStage = "starting"
        val updatesDuringSnapshot = HashSet<UUID>()
        var snapshotPending = true
        subscription =
            MeshTrackingManager.subscribeAnchorUpdate { update ->
                if (scope !== owner || frozen) return@subscribeAnchorUpdate
                owner.launch {
                    if (scope !== owner || frozen) return@launch
                    val uuid = update.anchor.anchorUUID
                    if (snapshotPending && update.event != AnchorUpdate.Event.UNKNOWN) {
                        updatesDuringSnapshot.add(uuid)
                    }
                    when (update.event) {
                        AnchorUpdate.Event.ADDED, AnchorUpdate.Event.UPDATED,
                        AnchorUpdate.Event.LOADED -> scheduleLoad(update.anchor)
                        AnchorUpdate.Event.REMOVED -> handleRemoved(uuid)
                        AnchorUpdate.Event.UNKNOWN -> {}
                    }
                }
            }
        // Updates are deltas; startup must explicitly load the existing room snapshot.
        MeshTrackingManager.start()
        owner.launch {
            try {
                loadingStage = "waiting-running"
                withTimeout(10_000) {
                    while (MeshTrackingManager.state != TrackingState.RUNNING) delay(25)
                }
                loadingStage = "loading-anchors"
                val anchors = MeshTrackingManager.loadAllAnchors()
                if (scope !== owner || frozen || root.scene == null) return@launch
                // An empty initial query is valid; later deltas can supply the real room geometry.
                anchors.filterNot { it.anchorUUID in updatesDuringSnapshot }.forEach(::scheduleLoad)
                loadingStage = "receiving-geometry:${meshes.size}"
                onCoverageChanged?.invoke()
                Log.d(GameConfig.LOG_TAG, "Initial room snapshot: ${anchors.size} anchors")
            } catch (e: TimeoutCancellationException) {
                loadingStage = "timeout:$trackingState"
                GameState.roomReadStatus = "房间服务未就绪，请完成系统标定后重新读取"
                Log.e(GameConfig.LOG_TAG, "Room startup timed out: $trackingState", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadingStage = "failed:${e.javaClass.simpleName}"
                Log.e(GameConfig.LOG_TAG, "Initial room snapshot failed", e)
                if (scope === owner && meshes.isEmpty()) {
                    GameState.status = "房间读取失败，请重新打开应用"
                }
            } finally {
                snapshotPending = false
                updatesDuringSnapshot.clear()
            }
        }
        onCoverageChanged?.invoke()
    }

    fun stop() {
        frozen = false
        loadingStage = "stopped"
        subscription?.cancel()
        subscription = null
        scope?.cancel()
        scope = null
        onCoverageChanged = null
        loadJobs.values.toList().forEach { it.cancel() }
        loadJobs.clear()
        requestIds.clear()
        meshes.values.toList().forEach { it.destroy() }
        meshes.clear()
        roomEntityIds.clear()
        coverage.clear()
        bounds = null
        coverageRevision++
        GameState.meshCount = 0
        MeshTrackingManager.stop()
    }

    private fun scheduleLoad(anchor: MeshAnchor) {
        if (frozen) return
        val uuid = anchor.anchorUUID
        val s = scope ?: return
        val requestId = ++nextRequestId
        requestIds[uuid] = requestId
        val position = root.convertPositionFrom(anchor.transform.position, null)
        val rotation = root.convertRotationFrom(anchor.transform.rotation.toQuat(), null)
        loadJobs.remove(uuid)?.cancel()
        loadJobs[uuid] =
            s.launch(start = CoroutineStart.LAZY) {
                try {
                    val mesh = withContext(Dispatchers.IO) { MeshResource.loadFromMeshAnchor(uuid) }
                    if (scope !== s || frozen || requestIds[uuid] != requestId || root.scene == null) return@launch
                    val snapshot = RoomCoverageSnapshot.create(mesh.getPositions(), mesh.getTriangleIndices(), position, rotation)
                    val shape = ShapeResource.createStaticMesh(mesh)
                    val existing = meshes[uuid]
                    val entity = if (existing != null) {
                        existing.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.mesh = mesh
                        existing.components[CollisionComponent::class.java]?.collisionShape = listOf(shape)
                        existing
                    } else {
                        // Semi-transparent cyan so the scanned room mesh is clearly visible
                        // without fully obscuring the real world behind it.
                        val material = PhysicallyBasedMaterial.create().apply {
                            // Semi-transparent cyan overlay so the scanned room mesh is
                            // clearly visible without fully obscuring the real world.
                            setBlendingMode(BlendingMode.TRANSPARENT)
                            setBaseColor(Color4(0.20f, 0.70f, 0.95f, 0.12f))
                            setPolygonFillMode(PolygonFillMode.LINE)
                            setMetallic(0.0f)
                            setRoughness(0.9f)
                            // Emissive boost makes scan meshes pop in Mixed passthrough.
                            setEmissiveColor(Color4(0.10f, 0.35f, 0.50f, 1.0f))
                            setCullingMode(MaterialCullingMode.NONE)
                        }
                        ModelEntity(mesh, material).apply {
                            setName("RoomMesh_${uuid.toString().take(8)}")
                            components.set(
                                CollisionComponent(
                                    collisionShape = listOf(shape),
                                    physicsMaterial = PhysicsMaterialResource(),
                                    collisionFilter =
                                        CollisionFilter(
                                            group = CollisionGroup(GameConfig.GROUP_SPATIAL_MESH),
                                            mask = CollisionGroup(GameConfig.GROUP_PAPER_PLANE)
                                        )
                                )
                            )
                        }
                    }
                    entity.components[TransformComponent::class.java]?.apply {
                        this.position = position
                        quaternion = rotation
                    }
                    entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = GameState.showRoomMesh
                    if (existing == null) root.addChild(entity)
                    meshes[uuid] = entity
                    roomEntityIds.add(entity.id)
                    coverage[uuid] = snapshot
                    publishCoverage()
                    Log.d(GameConfig.LOG_TAG, "Mesh added: $uuid")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(GameConfig.LOG_TAG, "Room mesh load failed: $uuid", e)
                    if (scope === s && requestIds[uuid] == requestId && meshes.isEmpty()) {
                        GameState.status = "房间读取失败，请重新打开应用"
                    }
                } finally {
                    // A cancelled older load must not erase the newer load's handle.
                    if (loadJobs[uuid] === coroutineContext[Job]) loadJobs.remove(uuid)
                }
            }
        loadJobs.getValue(uuid).start()
    }

    private fun handleRemoved(uuid: UUID) {
        requestIds.remove(uuid)
        loadJobs.remove(uuid)?.cancel()
        meshes.remove(uuid)?.let {
            roomEntityIds.remove(it.id)
            it.destroy()
        }
        coverage.remove(uuid)
        publishCoverage()
    }
}
