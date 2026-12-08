package com.restream.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import com.pedro.common.ConnectChecker
import com.pedro.library.rtmp.RtmpDisplay

/**
 * Foreground service that owns the real capture + hardware-encode + RTMP pipeline
 * (RootEncoder: MediaProjection -> MediaCodec -> RTMP/RTMPS).
 * Status is published through SharedPreferences so the UI never touches the encoder.
 */
class StreamService : Service(), ConnectChecker {
    private var display: RtmpDisplay? = null

    private fun setStatus(s: String) =
        getSharedPreferences("rs", MODE_PRIVATE).edit().putString("status", s).apply()
    private fun setBitrate(b: Long) =
        getSharedPreferences("rs", MODE_PRIVATE).edit().putLong("bitrate", b).apply()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAll(); return START_NOT_STICKY }
        val url = intent?.getStringExtra("url")
        val data = intent?.getParcelableExtra<Intent>("data")
        val code = intent?.getIntExtra("code", 0) ?: 0
        if (url == null || data == null) { stopAll(); return START_NOT_STICKY }

        startForegroundCompat()
        setStatus("Connecting…")
        try {
            val d = RtmpDisplay(this, false, this)
            d.setIntentResult(code, data)
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
            // Stream at ~720p on the long side, keeping the device aspect ratio (even numbers).
            val landscape = dm.widthPixels > dm.heightPixels
            val long = 1280
            val short = ((long * minOf(dm.widthPixels, dm.heightPixels) / maxOf(dm.widthPixels, dm.heightPixels)) / 2) * 2
            val w = if (landscape) long else short
            val h = if (landscape) short else long
            val ok = d.prepareVideo(w, h, 30, 2_500_000, 0, dm.densityDpi) && d.prepareAudio()
            if (!ok) { setStatus("Error: encoder/audio not supported on this device"); stopAll(); return START_NOT_STICKY }
            display = d
            d.startStream(url)
        } catch (e: Exception) {
            setStatus("Error: ${e.message}")
            stopAll()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel("live", "Live stream", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1,
            Intent(this, StreamService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "live") else Notification.Builder(this)
        val n = b.setContentTitle("RESTREAM is live")
            .setContentText("Tap Stop to end the broadcast")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
    }

    private fun stopAll() {
        try { display?.let { if (it.isStreaming) it.stopStream() } } catch (_: Exception) {}
        display = null
        if (getSharedPreferences("rs", MODE_PRIVATE).getString("status", "")?.startsWith("Error") != true)
            setStatus("Offline")
        setBitrate(0)
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() { stopAll(); super.onDestroy() }

    // ---- ConnectChecker (real connection events from the RTMP client) ----
    override fun onConnectionStarted(url: String) { setStatus("Connecting…") }
    override fun onConnectionSuccess() { setStatus("LIVE") }
    override fun onConnectionFailed(reason: String) { setStatus("Error: $reason"); stopAll() }
    override fun onNewBitrate(bitrate: Long) { setBitrate(bitrate) }
    override fun onDisconnect() { setStatus("Offline") }
    override fun onAuthError() { setStatus("Error: stream key rejected"); stopAll() }
    override fun onAuthSuccess() {}

    companion object { const val ACTION_STOP = "com.restream.app.STOP" }
}
