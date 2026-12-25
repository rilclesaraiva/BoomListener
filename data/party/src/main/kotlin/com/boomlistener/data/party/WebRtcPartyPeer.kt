// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.content.Context
import com.boomlistener.core.common.OfflineMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val CHANNEL_LABEL = "party"
private const val GATHER_TIMEOUT_MS = 6_000L
private const val SETTLE_MS = 400L

private val STUN_SERVERS = listOf(
    PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478")).createIceServer(),
)

/**
 * Fábrica de conexões WebRTC só com canal de dados (nada de áudio nem vídeo do
 * WebRTC: a música vai em pedaços AAC por esse canal). Usar os servidores STUN
 * públicos é uma chamada de rede, então o modo offline a bloqueia.
 */
fun webRtcPartyPeerFactory(context: Context): PartyPeerFactory {
    val appContext = context.applicationContext
    val factory by lazy {
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: initialize")
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions())
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: initialize ok, criando fábrica")
        PeerConnectionFactory.builder().createPeerConnectionFactory().also { com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: fábrica criada") }
    }
    return PartyPeerFactory { events ->
        OfflineMode.requireOnline()
        // só para o registro de teste: operadora em que o celular está registrado (não pede permissão)
        val operator = runCatching { appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.networkOperatorName }.getOrNull()
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: operadora=${operator?.ifBlank { "-" } ?: "?"}")
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: pedindo conexão")
        WebRtcPartyPeer(factory, events).also { com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: conexão criada") }
    }
}

internal class WebRtcPartyPeer(factory: PeerConnectionFactory, private val events: PartyPeerEvents) : PartyPeer {
    private val gathered = CompletableDeferred<Unit>()
    @Volatile private var channel: DataChannel? = null
    @Volatile private var closed = false
    private var connectedSent = false
    private var disconnectedSent = false
    @Volatile private var candidateCount = 0
    @Volatile private var lastCandidateAt = 0L

    private val connection: PeerConnection = factory.createPeerConnection(
        PeerConnection.RTCConfiguration(STUN_SERVERS).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        },
        object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) { com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: sinalização $state") }
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: ICE $state")
                when (state) {
                    // "Conectado" só quando o canal de dados abre (logo depois do ICE): mandar antes disso é perder a mensagem.
                    PeerConnection.IceConnectionState.FAILED, PeerConnection.IceConnectionState.CLOSED -> markDisconnected()
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: coleta $state")
                if (state == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit)
            }
            override fun onIceCandidate(candidate: IceCandidate) {
                candidateCount++
                lastCandidateAt = System.nanoTime() / 1_000_000
                // só o tipo (host/srflx/relay) e o protocolo, nunca o endereço
                val m = Regex(""" (udp|tcp) .* typ (\w+)""", RegexOption.IGNORE_CASE).find(candidate.sdp)
                com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: candidato local ${m?.groupValues?.get(2) ?: "?"} ${m?.groupValues?.get(1) ?: "?"} stun=${candidate.serverUrl.ifEmpty { "-" }}")
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(dc: DataChannel) = attach(dc)
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
        },
    ) ?: throw IllegalStateException("WebRTC: não foi possível criar a conexão")

    private fun markConnected() {
        val first = synchronized(this) { if (connectedSent || closed) false else { connectedSent = true; true } }
        if (first) events.onConnected()
    }

    private fun markDisconnected() {
        val first = synchronized(this) { if (disconnectedSent) false else { disconnectedSent = true; true } }
        if (first) events.onDisconnected()
    }

    private fun attach(dc: DataChannel) {
        channel = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() {
                com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: canal de dados ${dc.state()}")
                if (dc.state() == DataChannel.State.OPEN) markConnected()
                if (dc.state() == DataChannel.State.CLOSED) markDisconnected()
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                events.onMessage(bytes)
            }
        })
    }

    override suspend fun createOffer(): String {
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: createOffer")
        attach(connection.createDataChannel(CHANNEL_LABEL, DataChannel.Init().apply { ordered = true })!!)
        val offer = create { connection.createOffer(it, MediaConstraints()) }
        set { connection.setLocalDescription(it, offer) }
        return waitForCandidates()
    }

    override suspend fun acceptOffer(offerSdp: String): String {
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: acceptOffer")
        set { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offerSdp)) }
        val answer = create { connection.createAnswer(it, MediaConstraints()) }
        set { connection.setLocalDescription(it, answer) }
        return waitForCandidates()
    }

    override suspend fun acceptAnswer(answerSdp: String) {
        set { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answerSdp)) }
    }

    override fun send(data: ByteArray): Boolean {
        val dc = channel ?: return false
        if (dc.state() != DataChannel.State.OPEN) {
            com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: envio perdido, canal ${dc.state()}")
            return false
        }
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(data), true))
    }

    override val bufferedBytes: Long get() = channel?.bufferedAmount() ?: 0L

    override fun close() {
        synchronized(this) { if (closed) return; closed = true }
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: close")
        channel?.close()
        connection.close()
        markDisconnected()
    }

    /**
     * Espera a coleta de endereços (no máximo 6 s) e devolve o SDP com todos eles. O "coleta COMPLETE" pode
     * chegar **antes** dos candidatos (visto no registro de 25/12/2026: nas tentativas que falharam o COMPLETE
     * veio 4 ms depois do GATHERING e os candidatos só depois, e a conexão nunca saiu de CHECKING), então só vale
     * quando já há candidato e a chegada deles assentou.
     */
    private suspend fun waitForCandidates(): String {
        withTimeoutOrNull(GATHER_TIMEOUT_MS) {
            gathered.await()
            while (candidateCount == 0 || System.nanoTime() / 1_000_000 - lastCandidateAt < SETTLE_MS) delay(50)
        }
        val sdp = connection.localDescription.description
        com.boomlistener.core.common.DiagnosticLog.log("party", "webrtc: SDP com ${sdp.lines().count { it.startsWith("a=candidate") }} candidatos (recebidos $candidateCount)")
        return sdp
    }

    private suspend fun create(block: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { cont ->
        block(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = cont.resume(description)
            override fun onCreateFailure(error: String?) = cont.resumeWithException(IllegalStateException("WebRTC: $error"))
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        })
    }

    private suspend fun set(block: (SdpObserver) -> Unit) = suspendCancellableCoroutine<Unit> { cont ->
        block(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = Unit
            override fun onCreateFailure(error: String?) = Unit
            override fun onSetSuccess() = cont.resume(Unit)
            override fun onSetFailure(error: String?) = cont.resumeWithException(IllegalStateException("WebRTC: $error"))
        })
    }
}
