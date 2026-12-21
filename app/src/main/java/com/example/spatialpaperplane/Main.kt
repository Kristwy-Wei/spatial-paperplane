package com.example.spatialpaperplane

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.spatialpaperplane.platform.UpgradeShopActivity
import com.example.spatialpaperplane.ui.MainStage
import com.example.spatialpaperplane.ui.UpgradeShopWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.resize.ContainerResizeType

const val SHOP_WINDOW = "paper_plane_shop"
const val SHOP_TAG = "upgrades"

fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultStage { PicoTheme { MainStage() } }
    WindowContainer(
        id = SHOP_WINDOW,
        form = Form.Planar,
        resizeType = ContainerResizeType.ContentSize,
        defaultSize = WindowContainerSize(420.dp, 560.dp),
        targetActivity = UpgradeShopActivity::class.java,
    ) {
        PicoTheme {
            Column(Modifier.windowConstraints(width = 420.dp, height = 560.dp).padding(16.dp)) {
                UpgradeShopWindow()
            }
        }
    }
}
