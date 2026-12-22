package com.example.spatialpaperplane.manager

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Immutable room geometry in SpatialMeshRoot coordinates; no per-query physics dependency. */
internal class RoomCoverageSnapshot private constructor(
    val min: Vector3,
    val max: Vector3,
    private val surfaces: List<Surface>,
) {
    private data class Surface(
        val origin: Vector3,
        val edge1: Vector3,
        val edge2: Vector3,
        val inverseArea: Float,
    ) {
        fun heightBelow(point: Vector3): Float? {
            val x = point.x - origin.x
            val z = point.z - origin.z
            val u = (x * edge2.z - edge2.x * z) * inverseArea
            val v = (edge1.x * z - x * edge1.z) * inverseArea
            // Float32 transforms can put an edge point a few ulps outside a triangle.
            if (u < -0.00001f || v < -0.00001f || u + v > 1.00001f) return null
            val y = origin.y + u * edge1.y + v * edge2.y
            return y.takeIf { it <= point.y + 0.001f }
        }
    }

    fun coversBelow(point: Vector3): Boolean =
        point.x >= min.x - 0.001f && point.x <= max.x + 0.001f &&
            point.z >= min.z - 0.001f && point.z <= max.z + 0.001f &&
            point.y >= min.y - 0.001f && surfaces.any { it.heightBelow(point) != null }

    fun highestBelow(point: Vector3, maxDistance: Float = 3f): Float? {
        if (point.x < min.x - 0.001f || point.x > max.x + 0.001f ||
            point.z < min.z - 0.001f || point.z > max.z + 0.001f || point.y < min.y - 0.001f) return null
        var highest: Float? = null
        for (surface in surfaces) {
            val y = surface.heightBelow(point) ?: continue
            if (point.y - y <= maxDistance && (highest == null || y > highest)) highest = y
        }
        return highest
    }

    companion object {
        fun create(positions: FloatArray, indices: IntArray, position: Vector3, rotation: Quat): RoomCoverageSnapshot {
            require(positions.isNotEmpty() && positions.size % 3 == 0 && positions.all { it.isFinite() })
            require(indices.isNotEmpty() && indices.size % 3 == 0)
            val vertices = List(positions.size / 3) { i ->
                position + rotation.rotateVector(Vector3(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2]))
            }
            require(vertices.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
            require(indices.all { it in vertices.indices })
            val surfaces = buildList {
                for (i in indices.indices step 3) {
                    val a = vertices[indices[i]]
                    val edge1 = vertices[indices[i + 1]] - a
                    val edge2 = vertices[indices[i + 2]] - a
                    val area = edge1.x * edge2.z - edge2.x * edge1.z
                    // A vertical surface has no downward-ray footprint.
                    if (abs(area) > 0.00000001f) add(Surface(a, edge1, edge2, 1f / area))
                }
            }
            return RoomCoverageSnapshot(
                Vector3(vertices.minOf { it.x }, vertices.minOf { it.y }, vertices.minOf { it.z }),
                Vector3(vertices.maxOf { it.x }, vertices.maxOf { it.y }, vertices.maxOf { it.z }),
                surfaces,
            )
        }
    }
}
