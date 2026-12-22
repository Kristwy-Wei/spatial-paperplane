package com.example.spatialpaperplane.ecs.systems

import com.example.spatialpaperplane.data.PlaneType
import com.example.spatialpaperplane.ecs.entities.GeneratedPlaneModels
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** Only the small front tip is swept against furniture, in plane-root meters. */
internal object NoseContact {
    fun size(type: PlaneType): Vector3 {
        val lengthScale = (-GeneratedPlaneModels.nosePosition(type) / 0.30f).coerceIn(0.35f,1f)
        return Vector3(0.07f, 0.06f, 0.09f) * (lengthScale * type.visualScale * 0.5f)
    }

    fun offset(type: PlaneType): Vector3 = Vector3(0f, 0f,
        GeneratedPlaneModels.nosePosition(type) + minOf(0.03f,-GeneratedPlaneModels.nosePosition(type)*0.10f)) * (type.visualScale * 0.5f)

    fun position(center: Vector3, rotation: Quat, type: PlaneType): Vector3 =
        center + rotation.rotateVector(offset(type))
}
