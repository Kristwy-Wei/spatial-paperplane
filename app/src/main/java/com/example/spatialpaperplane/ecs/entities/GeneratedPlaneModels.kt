package com.example.spatialpaperplane.ecs.entities

import android.content.Context
import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject

/** AI Studio models are loaded once; respawns clone their real meshes and materials. */
internal object GeneratedPlaneModels {
    private val templates = HashMap<PlaneType, Entity>()
    private val noses = HashMap<PlaneType, Float>()
    private val grips = HashMap<PlaneType, Vector3>()
    private val groups = listOf("GeneratedBody", "PaperWingLeft", "PaperWingRight", "TailStabilizer", "TwinFinAirframe")

    private fun descendants(entity: Entity): List<Entity> =
        listOf(entity) + entity.getChildren().flatMap(::descendants)

    suspend fun prepare(context: Context) {
        if (templates.size == PlaneType.entries.size) return
        release()
        try {
            for (type in PlaneType.entries) {
                val metadata = context.assets.open("models/${type.name.lowercase()}.json").bufferedReader().use {
                    JSONObject(it.readText())
                }
                val nose = metadata.getJSONArray("normalizedBounds").getJSONArray(0).getDouble(2).toFloat()
                require(nose.isFinite() && nose < 0f) { "Invalid model nose: $type" }
                noses[type] = nose
                val point = metadata.getJSONArray("normalizedGripPoint")
                grips[type] = Vector3(point.getDouble(0).toFloat(), point.getDouble(1).toFloat(),
                    point.getDouble(2).toFloat()).also {
                    require(it.x.isFinite() && it.y.isFinite() && it.z.isFinite()) { "Invalid model grip: $type" }
                }
                val model = Entity.loadSuspend("asset://models/${type.name.lowercase()}.glb")
                templates[type] = model
                val nodes = descendants(model)
                for (name in groups.take(3)) {
                    require(nodes.count { it.getName() == name } == 1) { "Missing generated model group: $type/$name" }
                }
            }
        } catch (error: Throwable) {
            release()
            throw error
        }
    }

    fun nosePosition(type: PlaneType): Float = checkNotNull(noses[type]) { "Aircraft bounds must load before flight" }

    fun gripPosition(type: PlaneType): Vector3 = checkNotNull(grips[type]) { "Aircraft grip must load before grabbing" }

    fun attachTo(plane: Entity, type: PlaneType) {
        val template = checkNotNull(templates[type]) { "Generated models must load before gameplay" }
        val copy = checkNotNull(template.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true)))
        try {
            val nodes = descendants(copy)
            for (name in groups) {
                nodes.singleOrNull { it.getName() == name }?.let(plane::addChild)
            }
        } finally {
            // All model groups now belong to the gameplay root; discard only the import wrappers.
            copy.destroy()
        }
    }

    fun release() {
        templates.values.forEach { it.destroy() }
        templates.clear()
        noses.clear()
        grips.clear()
    }
}
