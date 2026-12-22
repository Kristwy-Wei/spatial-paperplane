package com.example.spatialpaperplane.quality

import android.content.Context
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.json.JSONArray
import org.json.JSONObject

/** Capture actual SDK mesh data without publishing any real room pose or geometry. */
internal object PlaneVisualSelfChecks {
    private fun children(root: Entity): List<Entity> = listOf(root) + root.getChildren().flatMap(::children)
    private fun geometry(root: Entity): JSONArray {
        val meshes = JSONArray()
        fun visit(entity: Entity, position: Vector3, rotation: Quat, scale: Float) {
            val tx = checkNotNull(entity.components[TransformComponent::class.java])
            val p = position + rotation.rotateVector(tx.position * scale)
            val q = rotation * tx.quaternion
            val s = scale * tx.scaleVector.x
            entity.components[ModelComponent::class.java]?.mesh?.let { mesh ->
                val raw = mesh.getPositions()
                val points = JSONArray()
                for (i in raw.indices step 3) {
                    val point = p + q.rotateVector(Vector3(raw[i],raw[i+1],raw[i+2]) * s)
                    points.put(JSONArray(listOf(point.x,point.y,point.z)))
                }
                meshes.put(JSONObject().put("name",entity.getName()).put("vertices",points)
                    .put("indices",JSONArray(mesh.getTriangleIndices().toList())))
            }
            entity.getChildren().forEach { visit(it,p,q,s) }
        }
        visit(root,Vector3.ZERO,Quat.identity(),1f)
        return meshes
    }

    fun run(context: Context, record: (String, Boolean, Any) -> Unit) {
        val variants = PlaneType.entries.mapIndexed { index,type -> type to index } + (PlaneType.CRUISER to 5)
        val planes = variants.map { (type,tier) -> PaperPlaneFactory.create(type,tier) }
        try {
            planes.forEach { plane -> repeat(5) { PaperPlaneFactory.updateWings(plane,true,0.05f) } }
            val all = planes.map(::children)
            fun meshPositions(root: Entity): List<Float> = children(root).flatMap {
                it.components[ModelComponent::class.java]?.mesh?.getPositions()?.toList() ?: emptyList()
            }
            val wings = planes.take(5).map { plane -> plane.getChildren().filter { it.getName() in listOf("PaperWingLeft", "PaperWingRight") } }
            val fingerprints = wings.map { pair -> meshPositions(pair.single { it.getName() == "PaperWingLeft" }).hashCode() }
            val valid = all.take(5).all { nodes -> nodes.all { node ->
                node.components[ModelComponent::class.java]?.mesh?.let { mesh ->
                    val positions = mesh.getPositions(); val indices = mesh.getTriangleIndices()
                    positions.all { it.isFinite() } && indices.isNotEmpty() && indices.all { it in 0 until positions.size / 3 }
                } ?: true
            } }
            record("five-aircraft-have-distinct-silhouettes", fingerprints.toSet().size == 5 && valid && wings.all { it.size == 2 },
                "Actual generated GLB wing geometry differs; complete finite meshes and both hinge groups")
            fun span(pair: List<Entity>): Float = pair.flatMap(::meshPositions).filterIndexed { i, _ -> i % 3 == 0 }.maxOf { kotlin.math.abs(it) }
            val gliderTail = all[1].single { it.getName() == "TailStabilizer" }
            record("glider-has-long-wings-and-tail", span(wings[1]) > span(wings[0]) * 1.35f && meshPositions(gliderTail).isNotEmpty(),
                "Generated glider wings are wider than classic; actual separate tail geometry")
            val jetWing = meshPositions(wings[2].single { it.getName() == "PaperWingLeft" })
            val body = all[2].single { it.getName() == "GeneratedBody" }
            val fins = meshPositions(body).chunked(3).filter { it.size==3 && it[1]>0.025f && it[2]>0.06f }.flatten()
            record("jet-has-swept-delta-wing-and-twin-fins", jetWing.filterIndexed { i, _ -> i % 3 == 2 }.any { it > 0.08f } &&
                fins.filterIndexed { i, _ -> i % 3 == 0 }.any { it < -0.02f } &&
                fins.filterIndexed { i, _ -> i % 3 == 0 }.any { it > 0.02f },
                "Generated rear wing extent and real raised fins on both sides")
            val advanced = all.slice(2..4).map { nodes -> nodes.flatMap { it.components[ModelComponent::class.java]?.mesh?.getPositions()?.toList() ?: emptyList() } }
            record("late-aircraft-upgrades-have-distinct-generated-geometry", advanced.map {it.hashCode()}.toSet().size==3 &&
                advanced.all {it.size>3000}, "Jet, flying wing and cruiser use detailed independent geometry")
            val pure = all.all { nodes -> nodes.drop(1).all { it.components[CollisionComponent::class.java] == null } }
            val within = planes.zip(variants).all { (plane,variant) ->
                val half = PaperPlaneFactory.collisionSize(variant.first) * 0.5f
                val meshes = geometry(plane)
                (0 until meshes.length()).all { i ->
                    val points = meshes.getJSONObject(i).getJSONArray("vertices")
                    (0 until points.length()).all { j -> val v = points.getJSONArray(j)
                        kotlin.math.abs(v.getDouble(0)) <= half.x + 0.001 &&
                            kotlin.math.abs(v.getDouble(1)) <= half.y + 0.001 &&
                            kotlin.math.abs(v.getDouble(2)) <= half.z + 0.001 }
                }
            }
            record("visual-upgrades-fit-existing-flight-collider", pure && within,
                "Unfolded parts fit the current collider; decorative children add no collider")
            val export = JSONArray()
            planes.zip(variants).forEach { (plane,variant) -> export.put(JSONObject()
                .put("type",variant.first.name).put("tier",variant.second).put("meshes",geometry(plane))) }
            context.filesDir.resolve("plane-visuals.json").writeText(JSONObject().put("models",export)
                .put("scope","Actual SDK local model vertices; no room coordinates; geometry view, not headset appearance proof").toString(2))
        } finally { planes.forEach { it.destroy() } }
    }
}
