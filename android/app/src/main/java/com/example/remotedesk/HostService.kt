package com.example.remotedesk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.json.JSONException

/** Ekranı yakalayıp bağlı kişiye yayınlayan ön plan servisi. */
class HostService : Service(), SignalListener {

    private var peer: RtcPeer? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var helper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var peerId: String? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSession(notify = true); return START_NOT_STICKY }
        val id = intent?.getStringExtra("peer") ?: return START_NOT_STICKY
        val data = intent.getParcelableExtra<Intent>("projection") ?: return START_NOT_STICKY

        startForegroundCompat(id)
        peerId = id
        Signaling.add(this)

        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = 720 / 2 * 2
        val h = (dm.heightPixels * w.toFloat() / dm.widthPixels).toInt() / 2 * 2

        val f = Rtc.factory(this)
        helper = SurfaceTextureHelper.create("capture", Rtc.egl.eglBaseContext)
        source = f.createVideoSource(true)
        capturer = ScreenCapturerAndroid(data, object : MediaProjection.Callback() {
            override fun onStop() { stopSession(notify = true) }
        })
        capturer!!.initialize(helper, this, source!!.capturerObserver)
        capturer!!.startCapture(w, h, 30)
        track = f.createVideoTrack("screen", source)

        peer = RtcPeer(this, id, isHost = true).also {
            it.onMessage = ::handleControl
            it.onState = { s ->
                if (s.name == "DISCONNECTED" || s.name == "FAILED" || s.name == "CLOSED") stopSession(notify = false)
            }
            it.start(track)
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(peer: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rd", "Uzak oturum", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, HostService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, "rd")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("Ekranınız paylaşılıyor")
            .setContentText("Bağlı cihaz: $peer")
            .setOngoing(true)
            .addAction(0, "Durdur", stop)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    /** Viewer'dan gelen kontrol mesajları. Koordinatlar 0..1 aralığındadır. */
    private fun handleControl(text: String) {
        val svc = ControlService.instance ?: return
        val dm = resources.displayMetrics
        try {
            val m = JSONObject(text)
            fun px(k: String) = m.getDouble(k).toFloat().coerceIn(0f, 1f) * dm.widthPixels
            fun py(k: String) = m.getDouble(k).toFloat().coerceIn(0f, 1f) * dm.heightPixels
            when (m.getString("t")) {
                "tap" -> svc.gesture(px("x"), py("y"), px("x"), py("y"), 50)
                "swipe" -> svc.gesture(px("x1"), py("y1"), px("x2"), py("y2"), m.optLong("d", 300))
                "key" -> svc.global(m.getString("k"))
                "text" -> svc.appendText(m.getString("s"))
            }
        } catch (_: JSONException) {}
    }

    override fun onSignal(from: String, data: JSONObject) {
        if (from == peerId) peer?.handleSignal(data)
    }
    override fun onHangup(from: String) { if (from == peerId) stopSession(notify = false) }
    override fun onClosed() { stopSession(notify = false) }

    private fun stopSession(notify: Boolean) {
        if (notify) peerId?.let { Signaling.hangup(it) }
        Signaling.remove(this)
        peer?.close(); peer = null
        try { capturer?.stopCapture() } catch (_: Exception) {}
        capturer?.dispose(); capturer = null
        track?.dispose(); track = null
        source?.dispose(); source = null
        helper?.dispose(); helper = null
        peerId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { stopSession(notify = false); super.onDestroy() }
}
