package com.example.remotedesk

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit

interface SignalListener {
    fun onRegistered(id: String) {}
    fun onIncoming(from: String) {}
    fun onAccepted(from: String) {}
    fun onRejected(from: String) {}
    fun onSignal(from: String, data: JSONObject) {}
    fun onHangup(from: String) {}
    fun onError(code: String) {}
    fun onClosed() {}
}

object Signaling {
    private val http = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<SignalListener>()
    private var ws: WebSocket? = null
    @Volatile var myId: String? = null
    @Volatile var connected = false

    fun add(l: SignalListener) { listeners.add(l) }
    fun remove(l: SignalListener) { listeners.remove(l) }

    fun disconnect() { ws?.close(1000, null); ws = null; connected = false; myId = null }

    fun connect(url: String, savedId: String?, password: String) {
        if (connected) return
        val req = try { Request.Builder().url(url.trim()).build() } catch (e: Exception) {
            main.post { listeners.forEach { it.onError("no_server") } }; return
        }
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected = true
                send(JSONObject().put("type", "register").put("id", savedId ?: "").put("password", password))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = try { JSONObject(text) } catch (e: Exception) { return }
                main.post { dispatch(m) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = closed()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = closed()
        })
    }

    private fun closed() {
        connected = false
        main.post { listeners.forEach { it.onClosed() } }
    }

    private fun dispatch(m: JSONObject) {
        val from = m.optString("from")
        for (l in listeners) when (m.optString("type")) {
            "registered" -> { myId = m.getString("id"); l.onRegistered(myId!!) }
            "incoming" -> l.onIncoming(from)
            "accepted" -> l.onAccepted(from)
            "rejected" -> l.onRejected(from)
            "signal" -> l.onSignal(from, m.getJSONObject("data"))
            "hangup" -> l.onHangup(from)
            "error" -> l.onError(m.optString("code"))
        }
    }

    fun send(o: JSONObject) { ws?.send(o.toString()) }
    fun signal(to: String, data: JSONObject) =
        send(JSONObject().put("type", "signal").put("to", to).put("data", data))
    fun hangup(to: String) = send(JSONObject().put("type", "hangup").put("to", to))
}
