package com.example.remotedesk

import android.content.Context
import org.json.JSONObject
import org.webrtc.*
import java.nio.ByteBuffer

object Rtc {
    val egl: EglBase by lazy { EglBase.create() }
    private var _factory: PeerConnectionFactory? = null

    fun factory(ctx: Context): PeerConnectionFactory {
        _factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext).createInitializationOptions()
        )
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory().also { _factory = it }
    }
}

private open class PcObserver : PeerConnection.Observer {
    override fun onSignalingChange(s: PeerConnection.SignalingState) {}
    override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
    override fun onIceConnectionReceivingChange(b: Boolean) {}
    override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
    override fun onIceCandidate(c: IceCandidate) {}
    override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
    override fun onAddStream(s: MediaStream) {}
    override fun onRemoveStream(s: MediaStream) {}
    override fun onDataChannel(d: DataChannel) {}
    override fun onRenegotiationNeeded() {}
    override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) {}
}

private open class SdpObs : SdpObserver {
    override fun onCreateSuccess(d: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(e: String) {}
    override fun onSetFailure(e: String) {}
}

/** Hem host hem viewer için tek bir bağlantı sınıfı. Host teklif (offer) verir. */
class RtcPeer(
    private val ctx: Context,
    private val peerId: String,
    private val isHost: Boolean,
) {
    var onVideo: ((VideoTrack) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null
    var onState: ((PeerConnection.IceConnectionState) -> Unit)? = null

    private var pc: PeerConnection? = null
    private var dc: DataChannel? = null
    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteSet = false

    fun start(localVideo: VideoTrack?) {
        val cfg = PeerConnection.RTCConfiguration(Config.iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val f = Rtc.factory(ctx)
        pc = f.createPeerConnection(cfg, object : PcObserver() {
            override fun onIceCandidate(c: IceCandidate) {
                Signaling.signal(peerId, JSONObject().put("kind", "ice")
                    .put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex).put("candidate", c.sdp))
            }
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) { onState?.invoke(s) }
            override fun onDataChannel(d: DataChannel) { attach(d) }
            override fun onTrack(t: RtpTransceiver) {
                (t.receiver.track() as? VideoTrack)?.let { onVideo?.invoke(it) }
            }
        })!!

        if (isHost) {
            localVideo?.let { pc!!.addTrack(it, listOf("screen")) }
            attach(pc!!.createDataChannel("ctl", DataChannel.Init()))
            pc!!.createOffer(object : SdpObs() {
                override fun onCreateSuccess(d: SessionDescription) {
                    pc!!.setLocalDescription(SdpObs(), d)
                    Signaling.signal(peerId, JSONObject().put("kind", "offer").put("sdp", d.description))
                }
            }, MediaConstraints())
        } else {
            pc!!.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )
        }
    }

    private fun attach(d: DataChannel) {
        dc = d
        d.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(p: Long) {}
            override fun onStateChange() {}
            override fun onMessage(b: DataChannel.Buffer) {
                val bytes = ByteArray(b.data.remaining()); b.data.get(bytes)
                onMessage?.invoke(String(bytes, Charsets.UTF_8))
            }
        })
    }

    fun handleSignal(d: JSONObject) {
        val p = pc ?: return
        when (d.optString("kind")) {
            "offer" -> if (!isHost) {
                p.setRemoteDescription(object : SdpObs() {
                    override fun onSetSuccess() {
                        remoteReady()
                        p.createAnswer(object : SdpObs() {
                            override fun onCreateSuccess(a: SessionDescription) {
                                p.setLocalDescription(SdpObs(), a)
                                Signaling.signal(peerId, JSONObject().put("kind", "answer").put("sdp", a.description))
                            }
                        }, MediaConstraints())
                    }
                }, SessionDescription(SessionDescription.Type.OFFER, d.getString("sdp")))
            }
            "answer" -> if (isHost) {
                p.setRemoteDescription(object : SdpObs() {
                    override fun onSetSuccess() { remoteReady() }
                }, SessionDescription(SessionDescription.Type.ANSWER, d.getString("sdp")))
            }
            "ice" -> {
                val c = IceCandidate(d.getString("sdpMid"), d.getInt("sdpMLineIndex"), d.getString("candidate"))
                if (remoteSet) p.addIceCandidate(c) else pendingIce.add(c)
            }
        }
    }

    private fun remoteReady() {
        remoteSet = true
        pendingIce.forEach { pc?.addIceCandidate(it) }
        pendingIce.clear()
    }

    fun send(text: String) {
        dc?.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8)), false))
    }

    fun close() {
        try { dc?.close() } catch (_: Exception) {}
        try { pc?.close() } catch (_: Exception) {}
        pc = null; dc = null
    }
}
