package com.example.spatialpaperplane.ecs.systems

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Smooth inflated latex profile, gathered neck and thin curved cord; shared by all targets. */
internal object BalloonGeometry {
    private fun mesh(name: String, positions: List<Vector3>, normals: List<Vector3>,
        indices: List<Int>, colors: List<Color4>? = null): MeshResource = MeshResource.createWithMeshModel(
        MeshModel(positions, indices, normals = normals, colors = colors),
        BoundingBox(Vector3(0f, -0.13f, 0f), Vector3(0.20f, 0.40f, 0.20f)), name).also { it.toGlobal() }

    fun body(): MeshResource {
        val positions = ArrayList<Vector3>(); val normals = ArrayList<Vector3>()
        val colors = ArrayList<Color4>(); val indices = ArrayList<Int>()
        val rows = 32; val sides = 48
        for (row in 0..rows) {
            val theta = row * Math.PI.toFloat() / rows
            val c = cos(theta); val s = sin(theta)
            val radius = BalloonContact.RADIUS * s * (1f + 0.22f * c)
            val y = 0.18f * c - 0.025f * s * s
            val dr = BalloonContact.RADIUS * (c * (1f + 0.22f * c) - 0.22f * s * s)
            val dy = -0.18f * s - 0.05f * s * c
            val shade = 0.78f + 0.22f * (c + 1f) * 0.5f
            repeat(sides) { side ->
                val phi = side * 2f * Math.PI.toFloat() / sides
                positions.add(Vector3(radius * cos(phi), y, radius * sin(phi)))
                val normal = Vector3(-dy * cos(phi), dr, -dy * sin(phi))
                normals.add(normal / normal.length())
                colors.add(Color4(shade, shade, shade, 1f))
            }
        }
        for (row in 0 until rows) repeat(sides) { side ->
            val a = row * sides + side; val b = row * sides + (side + 1) % sides
            val d = a + sides; val e = b + sides
            indices.addAll(listOf(a,b,d,b,e,d))
        }
        return mesh("InflatedLatexBalloon", positions, normals, indices, colors)
    }

    fun knot(): MeshResource {
        val positions = ArrayList<Vector3>(); val normals = ArrayList<Vector3>(); val indices = ArrayList<Int>()
        val profile = listOf(-0.173f to 0.009f, -0.183f to 0.012f, -0.191f to 0.010f,
            -0.198f to 0.015f, -0.203f to 0.011f, -0.213f to 0.012f, -0.227f to 0.024f)
        val sides = 24
        profile.forEachIndexed { row, (y, r) -> repeat(sides) { side ->
            val phi = side * 2f * Math.PI.toFloat() / sides
            val folds = 1f + 0.12f * cos(phi * 5f) * row / (profile.size - 1)
            positions.add(Vector3(r * folds * cos(phi), y + if (row == profile.lastIndex) 0.002f * sin(phi * 5f) else 0f,
                r * folds * sin(phi)))
            normals.add(Vector3(cos(phi), 0.18f, sin(phi)) / 1.016f)
        } }
        for (row in 0 until profile.lastIndex) repeat(sides) { side ->
            val a=row*sides+side; val b=row*sides+(side+1)%sides
            indices.addAll(listOf(a,b,a+sides,b,b+sides,a+sides))
        }
        return mesh("GatheredLatexKnot",positions,normals,indices)
    }

    fun cord(): MeshResource {
        val positions=ArrayList<Vector3>(); val normals=ArrayList<Vector3>(); val indices=ArrayList<Int>()
        val rows=20; val sides=6
        for (row in 0..rows) {
            val t=row.toFloat()/rows
            val center=Vector3(0.018f*sin(t*Math.PI.toFloat()*1.4f), -0.21f-t*0.22f,
                0.008f*sin(t*Math.PI.toFloat()*2f))
            repeat(sides) { side ->
                val phi=side*2f*Math.PI.toFloat()/sides
                val normal=Vector3(cos(phi),0f,sin(phi))
                positions.add(center+normal*0.0009f); normals.add(normal)
            }
        }
        for (row in 0 until rows) repeat(sides) { side ->
            val a=row*sides+side;val b=row*sides+(side+1)%sides
            indices.addAll(listOf(a,b,a+sides,b,b+sides,a+sides))
        }
        return mesh("CurvedBalloonCord",positions,normals,indices)
    }
}
