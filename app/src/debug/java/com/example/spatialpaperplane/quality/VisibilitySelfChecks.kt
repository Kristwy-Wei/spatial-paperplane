package com.example.spatialpaperplane.quality

import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.components.PaperPlaneComponent
import com.example.spatialpaperplane.ecs.systems.*
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

internal object VisibilitySelfChecks {
    suspend fun run(record:(String,Boolean,Any)->Unit) {
        val scales=listOf(0.3f,1f,1.4f,3f,5f,8f).map(AircraftVisibility::scale)
        record("far-visibility-scale-is-progressive-and-bounded", scales.take(3).all{it==1f} &&
            scales.zipWithNext().all{it.first<=it.second} && scales.last()==3f,"Near-size1, far-size at most3: $scales")
        GameplayManager.spawnPlane(forceRespawn=true)
        val plane=checkNotNull(GameplayManager.getCurrentPlane())
        val tx=checkNotNull(plane.components[TransformComponent::class.java])
        val comp=checkNotNull(plane.components[PaperPlaneComponent::class.java])
        val physicalScale=tx.scaleVector; val noseSize=NoseContact.size(comp.planeType)
        tx.position += Vector3(0f,0.5f,-3f)
        comp.isBeingHeld=false
        delay(150)
        val visible=plane.getChildren().first{it.getName()=="GeneratedBody"}.components[TransformComponent::class.java]!!
        record("far-plane-magnifies-only-model-children", visible.scaleVector.x>1.05f && tx.scaleVector==physicalScale &&
            NoseContact.size(comp.planeType)==noseSize,"Native child visual scale=${visible.scaleVector}; unchanged aircraft root=$physicalScale")
        comp.isBeingHeld=true; GameState.planeGrabbed=true
        delay(50)
        record("caught-aircraft-restores-normal-visible-size", visible.scaleVector==Vector3(1f,1f,1f) && tx.scaleVector==physicalScale,
            "Held aircraft returns to normal size; grasp and nose remain physical")
        GameState.planeGrabbed=false
        GameplayManager.spawnPlane(forceRespawn=true)
    }
}
