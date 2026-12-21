package com.example.spatialpaperplane.ecs.entities

import com.example.spatialpaperplane.data.PlaneType
import com.pico.spatial.core.ecs.Entity

/** AI Studio models are loaded once; respawns clone their real meshes and materials. */
internal object GeneratedPlaneModels {
    private val templates = HashMap<PlaneType, Entity>()
    private val groups = listOf("GeneratedBody", "PaperWingLeft", "PaperWingRight", "TailStabilizer", "TwinFinAirframe")

    private fun descendants(entity: Entity): List<Entity> =
        listOf(entity) + entity.getChildren().flatMap(::descendants)

    suspend fun prepare() {
        if (templates.size == PlaneType.entries.size) return
        release()
        try {
            for (type in PlaneType.entries) {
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
    }
}
