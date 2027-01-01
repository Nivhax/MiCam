package com.example.micam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.ResultReceiver
import androidx.core.app.ServiceCompat
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

class LinkService : Service() {
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION")
        val result = intent?.getParcelableExtra<ResultReceiver>("media_result")
        val mode = intent?.action
        val allowControl = mode == "arm" || (remoteControl && mode != "disarm")
        try {
            showForegroundNotification(mode == "mic" || allowControl, allowControl)
            remoteControl = allowControl
            result?.send(1, null)
        } catch (_: SecurityException) {
            result?.send(0, null)
            showForegroundNotification(false, false)
            remoteControl = false
        }
        acquireLocks()
        return START_NOT_STICKY
    }

    private var remoteControl = false

    private fun showForegroundNotification(microphone: Boolean, allowControl: Boolean) {
        val channel = "micam_connection"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(channel, "MiCam connection", NotificationManager.IMPORTANCE_LOW))
        }
        @Suppress("DEPRECATION")
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val content = notification.setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(when {
                allowControl -> "MiCam background control enabled"
                microphone -> "MiCam microphone is on"
                else -> "MiCam connection active"
            })
            .setContentText("Open MiCam to disconnect or change playback.")
            .setContentIntent(open).setOngoing(true).build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (microphone && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (allowControl && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        ServiceCompat.startForeground(this, 21, content, type)
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MiCam:ConnectedSession")
                .apply { acquire() }
        }
        if (wifiLock == null) {
            @Suppress("DEPRECATION")
            val mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(mode, "MiCam:ConnectedWifi")
                ?.apply { acquire() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
        super.onDestroy()
    }
}
