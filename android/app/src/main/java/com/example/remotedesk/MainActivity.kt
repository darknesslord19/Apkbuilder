package com.example.remotedesk

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity(), SignalListener {

    private lateinit var tvId: TextView
    private lateinit var tvPass: TextView
    private lateinit var tvStatus: TextView
    private var pendingViewer: String? = null

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val viewer = pendingViewer ?: return@registerForActivityResult
            if (r.resultCode == RESULT_OK && r.data != null) {
                Signaling.send(JSONObject().put("type", "accepted").put("to", viewer))
                val i = Intent(this, HostService::class.java)
                    .putExtra("peer", viewer).putExtra("projection", r.data)
                startForegroundService(i)
            } else {
                Signaling.send(JSONObject().put("type", "rejected").put("to", viewer))
            }
            pendingViewer = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvId = findViewById(R.id.tvId)
        tvPass = findViewById(R.id.tvPass)
        tvStatus = findViewById(R.id.tvStatus)
        tvPass.text = "Şifre: " + Prefs.password(this)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        val etServer = findViewById<EditText>(R.id.etServer)
        etServer.setText(Prefs.server(this))
        findViewById<Button>(R.id.btnSaveServer).setOnClickListener {
            Prefs.saveServer(this, etServer.text.toString())
            Signaling.disconnect()
            tvId.text = "ID: ..."
            connectSignal()
        }
        findViewById<Button>(R.id.btnA11y).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnNewPass).setOnClickListener {
            tvPass.text = "Şifre: " + Prefs.newPassword(this)
            Toast.makeText(this, "Yeni şifre için uygulamayı yeniden açın", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnConnect).setOnClickListener {
            val id = findViewById<EditText>(R.id.etRemoteId).text.toString().trim()
            val pw = findViewById<EditText>(R.id.etRemotePass).text.toString()
            if (id.length != 9 || pw.isEmpty()) {
                Toast.makeText(this, "9 haneli ID ve şifre girin", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            startActivity(Intent(this, ViewerActivity::class.java).putExtra("id", id).putExtra("pw", pw))
        }
    }

    override fun onStart() {
        super.onStart()
        Signaling.add(this)
        if (Signaling.connected) {
            tvId.text = "ID: " + (Signaling.myId ?: "...")
            tvStatus.text = "Çevrimiçi"
        } else {
            connectSignal()
        }
    }

    private fun connectSignal() {
        if (Prefs.server(this).isBlank()) { tvStatus.text = "Sunucu adresi girin"; return }
        tvStatus.text = "Bağlanıyor..."
        Signaling.connect(Prefs.server(this), Prefs.id(this), Prefs.password(this))
    }

    override fun onError(code: String) {
        if (code == "no_server") tvStatus.text = "Sunucu adresi geçersiz"
    }

    override fun onStop() { Signaling.remove(this); super.onStop() }

    override fun onRegistered(id: String) {
        Prefs.saveId(this, id)
        tvId.text = "ID: $id"
        tvStatus.text = "Çevrimiçi"
    }

    override fun onClosed() { tvStatus.text = "Bağlantı koptu"; }

    override fun onIncoming(from: String) {
        if (ControlService.instance == null) {
            Toast.makeText(this, "Not: Erişilebilirlik açık değil, yalnızca izleme yapılabilir", Toast.LENGTH_LONG).show()
        }
        AlertDialog.Builder(this)
            .setTitle("Bağlantı isteği")
            .setMessage("$from numaralı cihaz ekranınızı görmek ve kontrol etmek istiyor. İzin verilsin mi?")
            .setCancelable(false)
            .setPositiveButton("İzin ver") { _, _ ->
                pendingViewer = from
                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mpm.createScreenCaptureIntent())
            }
            .setNegativeButton("Reddet") { _, _ ->
                Signaling.send(JSONObject().put("type", "rejected").put("to", from))
            }
            .show()
    }
}
