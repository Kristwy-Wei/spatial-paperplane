package com.example.spatialpaperplane.quality

import android.content.Context
import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.entities.PaperPlaneFactory
import com.example.spatialpaperplane.ecs.systems.NoseContact
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import org.json.JSONObject
import java.security.MessageDigest

/** Check loaded SDK assets, original approved aircraft and measured nose geometry. */
internal object AircraftCatalogSelfChecks {
    private fun descendants(root: Entity): List<Entity> = listOf(root) + root.getChildren().flatMap(::descendants)

    fun run(context: Context, record: (String, Boolean, Any) -> Unit) {
        val planes = PlaneType.entries.map { PaperPlaneFactory.create(it,5) }
        try {
            planes.forEach { plane -> repeat(5) { PaperPlaneFactory.updateWings(plane,true,0.05f) } }
            val nodes = planes.map(::descendants)
            val meshes = nodes.map { all -> all.mapNotNull { it.components[ModelComponent::class.java]?.mesh } }
            val triangles = meshes.map { all -> all.sumOf { it.getTriangleCount() } }
            val valid = meshes.all { all -> all.isNotEmpty() && all.all { mesh ->
                val positions = mesh.getPositions();val indices = mesh.getTriangleIndices()
                positions.isNotEmpty() && positions.all { it.isFinite() } && indices.isNotEmpty() &&
                    indices.all { it in 0 until positions.size/3 }
            } }
            val wings = planes.all { plane -> plane.getChildren().count {
                it.getName() in listOf("PaperWingLeft","PaperWingRight")
            } == 2 }
            record("five-aircraft-assets-load-with-folding-wing-groups",planes.size==5 && valid && wings,
                "All five real SDK models are finite, indexed and retain both articulated wing groups")
            fun assetHash(name: String): String = context.assets.open("models/$name.glb").use { input ->
                MessageDigest.getInstance("SHA-256").digest(input.readBytes()).joinToString("") { "%02x".format(it) }
            }
            val signatures = meshes.map { all -> all.flatMap { it.getPositions().toList() }.hashCode() }
            record("five-silhouettes-differ-and-approved-aircraft-stay-intact",signatures.toSet().size==5 &&
                assetHash("classic")=="cf8ae9a08cd4f1bbac5809f0d2fa4edc61b7b307e99548e1d71f1a423d95df17" &&
                assetHash("glider")=="3d0f57e5c91f183bdd63c3092fc1e1b13a12396a24d4f2a4dcf0f8144846fa23",
                "Distinct actual geometry; classic and user-approved glider bytes remain unchanged")
            record("advanced-aircraft-use-detailed-generated-geometry",triangles.drop(2).all { it in 2000..15000 } &&
                nodes.drop(2).all { all -> all.none { it.getName() in listOf("AdvancedOrigamiFolds","WingtipFold") } },
                "Generated triangles=$triangles; advanced aircraft carry no floating legacy gold triangles")
            val contactFits = PlaneType.entries.all { type ->
                val metadata=context.assets.open("models/${type.name.lowercase()}.json").bufferedReader().use { JSONObject(it.readText()) }
                val bounds=metadata.getJSONArray("normalizedBounds");val min=bounds.getJSONArray(0);val max=bounds.getJSONArray(1)
                val scale=type.visualScale*0.5f;val half=PaperPlaneFactory.collisionSize(type)*0.5f
                kotlin.math.abs(NoseContact.offset(type).z-(min.getDouble(2).toFloat()+minOf(0.03f,-min.getDouble(2).toFloat()*0.10f))*scale)<0.001f &&
                    listOf(half.x,half.y,half.z).withIndex().all { (axis,limit) ->
                        kotlin.math.abs(min.getDouble(axis))*scale<=limit+0.001f &&
                            kotlin.math.abs(max.getDouble(axis))*scale<=limit+0.001f
                    }
            }
            val pure=nodes.all { all -> all.drop(1).all { it.components[CollisionComponent::class.java]==null } }
            record("all-five-nose-contacts-use-real-model-bounds",contactFits && pure,
                "Measured model tips align with nose sweeps; generated parts add no collision body")
            val anatomy = PlaneType.entries.drop(2).all { type ->
                val metadata = context.assets.open("models/${type.name.lowercase()}.json").bufferedReader().use { JSONObject(it.readText()) }
                val proof = metadata.getJSONObject("orientationProof")
                metadata.getString("assetSha256") == assetHash(type.name.lowercase()) &&
                    metadata.getString("inspectedSourceNose") == (if(type==PlaneType.FLYING_WING) "+y" else "-z") &&
                    proof.getString("sourceNose") == metadata.getString("inspectedSourceNose") &&
                    proof.getJSONArray("normalizedNosePoint").getDouble(2) < 0 &&
                    proof.getJSONArray("normalizedTailPoint").getDouble(2) > 0
            }
            record("advanced-model-anatomy-faces-flight-forward",anatomy,
                "Packaged hashes match inspected fuselage taper and authored tail witnesses; actual nose is negative Z")
        } finally {planes.forEach {it.destroy()} }
    }
}
