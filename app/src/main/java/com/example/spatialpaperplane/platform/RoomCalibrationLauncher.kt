package com.example.spatialpaperplane.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.spatialpaperplane.data.GameConfig
import com.example.spatialpaperplane.data.GameState

/** Opens the system calibration application; a return is not proof of saved room data. */
object RoomCalibrationLauncher {
    private const val ROOM_PACKAGE = "com.pvr.roomcapture"
    private const val ROOM_ACTION = "pui.action.roomcapture"

    fun open(context: Context) {
        if (GameState.roomCalibrationPending) return
        val intent = Intent(ROOM_ACTION).apply {
            setPackage(ROOM_PACKAGE)
            addCategory(Intent.CATEGORY_DEFAULT)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            GameState.roomCalibrationError = "没有找到系统房间标定，请从系统设置打开"
            return
        }
        try {
            GameState.calibrationOpened()
            GameState.roomCalibrationError = ""
            GameState.roomReadStatus = "正在打开系统房间标定…"
            context.startActivity(intent)
            Log.i(GameConfig.LOG_TAG, "Opened system room calibration")
        } catch (error: ActivityNotFoundException) {
            fail(error)
        } catch (error: SecurityException) {
            fail(error)
        }
    }

    private fun fail(error: RuntimeException) {
        GameState.roomCalibrationPending = false
        GameState.roomCalibrationError = "系统房间标定未能打开，请从系统设置打开"
        GameState.roomReadStatus = "请检查房间标定后重新读取"
        Log.e(GameConfig.LOG_TAG, "Cannot open system room calibration", error)
    }
}
