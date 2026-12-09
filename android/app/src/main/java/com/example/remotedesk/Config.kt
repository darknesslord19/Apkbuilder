package com.example.remotedesk

import android.content.Context
import org.webrtc.PeerConnection
import java.security.SecureRandom

object Config {
    // NAT arkasındaki cihazlar için kendi TURN (coturn) sunucunuzu ekleyin.
    fun iceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        // PeerConnection.IceServer.builder("turn:turn.example.com:3478")
        //     .setUsername("user").setPassword("pass").createIceServer()
    )
}

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("rd", Context.MODE_PRIVATE)

    fun server(c: Context): String = sp(c).getString("srv", "") ?: ""
    fun saveServer(c: Context, url: String) = sp(c).edit().putString("srv", url.trim()).apply()

    fun id(c: Context): String? = sp(c).getString("id", null)
    fun saveId(c: Context, id: String) = sp(c).edit().putString("id", id).apply()

    fun password(c: Context): String =
        sp(c).getString("pw", null) ?: newPassword(c)

    fun newPassword(c: Context): String {
        val r = SecureRandom()
        val pw = (0 until 8).map { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }.joinToString("")
        sp(c).edit().putString("pw", pw).apply()
        return pw
    }
}
