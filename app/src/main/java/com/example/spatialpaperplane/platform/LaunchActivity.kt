package com.example.spatialpaperplane.platform

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.example.spatialpaperplane.data.GameState

/** Activity host; PICO Spatial UI framework boots the stage from metadata. */
class LaunchActivity : SpatialLaunchActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestRuntimePermissions()
    }

    private fun requestRuntimePermissions() {
        val permsToAsk = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, HAND_TRACKING_PERM) != PackageManager.PERMISSION_GRANTED) {
            permsToAsk.add(HAND_TRACKING_PERM)
        }
        // CAMERA is normal Android permission — also ask at runtime on API 35
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permsToAsk.add(Manifest.permission.CAMERA)
        }
        // SPATIAL_DATA needs runtime request too
        if (ContextCompat.checkSelfPermission(this, SPATIAL_DATA_PERM) != PackageManager.PERMISSION_GRANTED) {
            permsToAsk.add(SPATIAL_DATA_PERM)
        }

        if (permsToAsk.isNotEmpty()) {
            Log.d("SpatialPaperPlane", "### Requesting permissions: $permsToAsk")
            ActivityCompat.requestPermissions(
                this,
                permsToAsk.toTypedArray(),
                REQUEST_CODE_PERMS
            )
        } else {
            Log.d("SpatialPaperPlane", "### All permissions already granted")
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMS) {
            permissions.forEachIndexed { idx, perm ->
                val granted = idx < grantResults.size && grantResults[idx] == PackageManager.PERMISSION_GRANTED
                Log.d("SpatialPaperPlane", "### Permission $perm granted=$granted")
            }
            if (ContextCompat.checkSelfPermission(this, SPATIAL_DATA_PERM) == PackageManager.PERMISSION_GRANTED) {
                GameState.roomReadRevision++
            } else {
                GameState.roomReadStatus = "空间数据权限未允许，请在系统应用设置中允许后重新读取"
            }
        }
    }

    companion object {
        private const val REQUEST_CODE_PERMS = 1001
        private const val HAND_TRACKING_PERM = "com.picovr.permission.HAND_TRACKING"
        private const val SPATIAL_DATA_PERM = "com.picovr.permission.SPATIAL_DATA"
    }
}
