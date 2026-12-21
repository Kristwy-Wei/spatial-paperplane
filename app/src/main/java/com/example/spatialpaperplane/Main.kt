package com.example.spatialpaperplane

import com.example.spatialpaperplane.ui.MainStage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*

fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultStage { PicoTheme { MainStage() } }
}
