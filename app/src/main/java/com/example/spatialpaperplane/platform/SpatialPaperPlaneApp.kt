package com.example.spatialpaperplane.platform

import android.app.Application
import com.example.spatialpaperplane.mainApp
import com.example.spatialpaperplane.data.GameState
import com.pico.spatial.ui.foundation.dsl.launch

/** Entry point for the Spatial Paper Plane competition app. */
class SpatialPaperPlaneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        GameState.loadProgress(this)
        launch(::mainApp)
    }
}
