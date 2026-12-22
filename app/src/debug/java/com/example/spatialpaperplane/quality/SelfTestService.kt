package com.example.spatialpaperplane.quality

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Debug-only entry when the Spatial process's manifest broadcasts are deferred by the OS. */
class SelfTestService : Service() {
    private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || running) return START_NOT_STICKY
        running = true
        SelfTestReceiver().execute(applicationContext, intent) {
            running = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
