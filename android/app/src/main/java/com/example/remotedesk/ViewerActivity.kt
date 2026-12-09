package com.example.remotedesk

import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Uzak cihazın ekranını gösterir, dokunuşları normalize koordinatla geri yollar. */
class ViewerActivity : AppCompatActivity(), SignalListener {

    private lateinit var renderer: SurfaceViewRenderer
    private lateinit var tvState: TextView
    private var peer: RtcPeer? = null
    private var track: VideoTrack? = null
    private lateinit var remoteId: String

    @Volatile private var frameW = 0
    @Volatile private var frameH = 0

    private var downX = 0f; private var downY = 0f; private var downT = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_viewer)
        remoteId = intent.getStringExtra("id")!!
        val pw = intent.getStringExtra("pw")!!

        tvState = findViewById(R.id.tvState)
        renderer = findViewById(R.id.renderer)
        renderer.init(Rtc.egl.eglBaseContext, object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() { runOnUiThread { tvState.text = "" } }
            override fun onFrameResolutionChanged(w: Int, h: Int, rotation: Int) { frameW = w; frameH = h }
        })
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        renderer.setEnableHardwareScaler(true)

        peer = RtcPeer(this, remoteId, isHost = false).also {
            it.onVideo = { t -> runOnUiThread { track = t; t.addSink(renderer) } }
            it.start(null)
        }

        Signaling.add(this)
        if (Signaling.connected) sendConnect(pw) else {
            tvState.text = "Sunucuya bağlanılıyor..."
            Signaling.connect(Prefs.server(this), Prefs.id(this), Prefs.password(this))
            pendingPw = pw
        }

        renderer.setOnTouchListener { _, e -> onTouch(e); true }
        findViewById<android.view.View>(R.id.btnBack).setOnClickListener { key("back") }
        findViewById<android.view.View>(R.id.btnHome).setOnClickListener { key("home") }
        findViewById<android.view.View>(R.id.btnRecents).setOnClickListener { key("recents") }
        findViewById<android.view.View>(R.id.btnEnd).setOnClickListener { finish() }
        findViewById<android.view.View>(R.id.btnText).setOnClickListener {
            val et = EditText(this)
            AlertDialog.Builder(this).setTitle("Uzak cihaza yaz").setView(et)
                .setPositiveButton("Gönder") { _, _ ->
                    peer?.send(JSONObject().put("t", "text").put("s", et.text.toString()).toString())
                }.setNegativeButton("İptal", null).show()
        }
    }

    private var pendingPw: String? = null

    private fun sendConnect(pw: String) {
        tvState.text = "Onay bekleniyor..."
        Signaling.send(JSONObject().put("type", "connect").put("to", remoteId).put("password", pw))
    }

    private fun key(k: String) { peer?.send(JSONObject().put("t", "key").put("k", k).toString()) }

    /** View koordinatını, letterbox payını düşerek 0..1 videoya çevirir. */
    private fun norm(x: Float, y: Float): Pair<Float, Float>? {
        val fw = frameW.toFloat(); val fh = frameH.toFloat()
        if (fw <= 0 || fh <= 0) return null
        val vw = renderer.width.toFloat(); val vh = renderer.height.toFloat()
        val s = min(vw / fw, vh / fh)
        val cw = fw * s; val ch = fh * s
        val ox = (vw - cw) / 2; val oy = (vh - ch) / 2
        return Pair(((x - ox) / cw).coerceIn(0f, 1f), ((y - oy) / ch).coerceIn(0f, 1f))
    }

    private fun onTouch(e: MotionEvent) {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; downT = SystemClock.uptimeMillis() }
            MotionEvent.ACTION_UP -> {
                val a = norm(downX, downY) ?: return
                val dur = SystemClock.uptimeMillis() - downT
                val moved = max(abs(e.x - downX), abs(e.y - downY)) > 20
                val m = JSONObject()
                if (!moved && dur < 400) {
                    m.put("t", "tap").put("x", a.first).put("y", a.second)
                } else {
                    val b = norm(e.x, e.y) ?: return
                    m.put("t", "swipe").put("x1", a.first).put("y1", a.second)
                        .put("x2", b.first).put("y2", b.second).put("d", max(dur, 100L))
                }
                peer?.send(m.toString())
            }
        }
    }

    // ---- Sinyal olayları ----
    override fun onRegistered(id: String) { pendingPw?.let { sendConnect(it); pendingPw = null } }
    override fun onRejected(from: String) { tvState.text = "Bağlantı reddedildi" }
    override fun onAccepted(from: String) { tvState.text = "Bağlanıyor..." }
    override fun onSignal(from: String, data: JSONObject) { if (from == remoteId) peer?.handleSignal(data) }
    override fun onHangup(from: String) { if (from == remoteId) { tvState.text = "Oturum bitti"; finish() } }
    override fun onError(code: String) {
        tvState.text = when (code) {
            "not_found" -> "Bu ID çevrimiçi değil"
            "bad_password" -> "Şifre yanlış"
            "blocked" -> "Çok fazla hatalı deneme"
            "no_server" -> "Sunucu adresi geçersiz"
            else -> "Hata: $code"
        }
    }

    override fun onDestroy() {
        Signaling.remove(this)
        Signaling.hangup(remoteId)
        track?.removeSink(renderer)
        peer?.close()
        renderer.release()
        super.onDestroy()
    }
}
