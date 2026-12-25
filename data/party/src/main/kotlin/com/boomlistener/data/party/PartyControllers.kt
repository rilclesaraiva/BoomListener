// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

enum class AudioState { Idle, Buffering, Playing, Ended }

/** O que o convidado precisa do motor de áudio (o [GuestAudioPlayer]; trocado por um falso nos testes). */
interface PartyAudioOut {
    val state: AudioState
    fun startStream(id: Int, positionMs: Long)
    fun onPacket(bytes: ByteArray)
    fun positionMs(): Long
    fun skipBefore(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setPaused(paused: Boolean)
}

/** Como o anfitrião fala com os convidados. */
interface HostTransport {
    fun broadcast(data: ByteArray): Int
    fun sendTo(guest: String, data: ByteArray): Boolean
}

/** Liga o envio de áudio de uma faixa a partir de [startMs]; fechar o resultado para o envio. */
fun interface AudioStreamLauncher {
    fun launch(trackKey: String, startMs: Long, streamId: Int): AutoCloseable
}

/**
 * Cabeça do anfitrião: decide o que toca e avisa os convidados. A cada faixa
 * nova, pulo ou convidado novo começa um fluxo de áudio novo (número maior),
 * para o convidado nunca misturar áudio de duas posições. [now] é o relógio do
 * anfitrião, o que todos os convidados seguem.
 */
class PartyHostController(
    private val selfId: String,
    private val now: () -> Long,
    private val transport: HostTransport,
    private val launcher: AudioStreamLauncher,
) {
    private val lock = Any()
    private var stream = 0
    private var trackKey: String? = null
    private var playing = false
    private var anchorPos = 0L
    private var anchorAt = 0L
    private var handle: AutoCloseable? = null

    /** Onde o anfitrião está na faixa agora (o ritmo do envio acompanha isto). */
    fun positionMs(): Long = synchronized(lock) { expectedPositionMs(anchorPos, anchorAt, now(), playing) }

    fun play(trackKey: String, positionMs: Long) {
        synchronized(lock) {
            this.trackKey = trackKey
            anchor(positionMs, true)
            restartStream(positionMs)
            sendPlay()
        }
    }

    fun pause(positionMs: Long) {
        synchronized(lock) {
            if (trackKey == null) return
            anchor(positionMs, false)
            transport.broadcast(PartyMessage.Pause(positionMs, anchorAt).toJson().toByteArray())
        }
    }

    /** Continua a mesma faixa (mesmo fluxo de áudio). */
    fun resume(positionMs: Long) {
        synchronized(lock) {
            if (trackKey == null) return
            anchor(positionMs, true)
            sendPlay()
        }
    }

    fun seek(positionMs: Long) {
        synchronized(lock) {
            if (trackKey == null) return
            anchor(positionMs, playing)
            restartStream(positionMs)
            transport.broadcast(PartyMessage.Seek(positionMs, anchorAt, stream).toJson().toByteArray())
        }
    }

    fun stop() {
        synchronized(lock) {
            handle?.close(); handle = null
            trackKey = null; playing = false
        }
    }

    fun onGuestConnected(guest: String) {
        synchronized(lock) {
            if (trackKey == null) return
            // um convidado novo precisa do fluxo desde a posição de agora; os outros refazem a pré-carga
            val pos = expectedPositionMs(anchorPos, anchorAt, now(), playing)
            anchor(pos, playing)
            restartStream(pos)
            sendPlay()
            if (!playing) transport.broadcast(PartyMessage.Pause(pos, anchorAt).toJson().toByteArray())
        }
    }

    fun onGuestMessage(guest: String, data: ByteArray) {
        if (isAudioPacket(data)) return
        val message = parsePartyMessage(String(data, Charsets.UTF_8)) ?: return
        if (message is PartyMessage.Ping) {
            transport.sendTo(guest, PartyMessage.Pong(selfId, message.sentAt, now()).toJson().toByteArray())
        }
    }

    private fun anchor(pos: Long, isPlaying: Boolean) {
        anchorPos = pos; anchorAt = now(); playing = isPlaying
    }

    private fun restartStream(startMs: Long) {
        handle?.close()
        stream++
        handle = launcher.launch(trackKey!!, startMs, stream)
    }

    private fun sendPlay() {
        transport.broadcast(PartyMessage.Play(selfId, trackKey!!, anchorPos, anchorAt, stream).toJson().toByteArray())
    }
}

/**
 * Cabeça do convidado: segue o anfitrião. Chamar [ping] de tempos em tempos
 * (a cada ~2 s no começo e ~10 s depois) e [tick] umas 2 vezes por segundo.
 */
class PartyGuestController(
    private val selfId: String,
    private val name: String,
    private val now: () -> Long,
    private val send: (ByteArray) -> Boolean,
    private val audio: PartyAudioOut,
) {
    private val lock = Any()
    private val clock = ClockSync()
    private var stream = -1
    private var trackKey: String? = null
    private var playing = false
    private var anchorPos = 0L
    private var anchorAtHost = 0L

    fun onConnected() {
        send(PartyMessage.Hello(selfId, name).toJson().toByteArray())
        ping()
    }

    fun ping() {
        send(PartyMessage.Ping(selfId, now()).toJson().toByteArray())
    }

    val hasClock: Boolean get() = synchronized(lock) { clock.hasEstimate }

    fun onMessage(data: ByteArray) {
        if (isAudioPacket(data)) { audio.onPacket(data); return }
        when (val m = parsePartyMessage(String(data, Charsets.UTF_8))) {
            is PartyMessage.Pong -> if (m.id != selfId) synchronized(lock) { clock.add(ClockSample(m.sentAt, m.remoteAt, now())) }
            is PartyMessage.Play -> onPlay(m)
            is PartyMessage.Pause -> synchronized(lock) {
                anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = false
                audio.setPaused(true)
            }
            is PartyMessage.Seek -> synchronized(lock) {
                anchorPos = m.positionMs; anchorAtHost = m.atHostMs
                if (m.stream != stream) { stream = m.stream; audio.startStream(m.stream, m.positionMs) }
                audio.setPaused(!playing)
            }
            else -> Unit
        }
    }

    private fun onPlay(m: PartyMessage.Play) {
        synchronized(lock) {
            anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = true
            if (m.stream != stream || m.trackKey != trackKey) {
                stream = m.stream; trackKey = m.trackKey
                audio.startStream(m.stream, m.positionMs)
            }
            audio.setPaused(false)
        }
    }

    /** Onde o anfitrião deve estar agora, ou `null` sem relógio comum ou sem nada tocando. */
    private fun expected(): Long? {
        if (!clock.hasEstimate || stream < 0) return null
        return expectedPositionMs(anchorPos, anchorAtHost, clock.hostTime(now()), playing)
    }

    /** Alinha com o anfitrião: velocidade para diferença pequena, salto para grande. */
    fun tick() {
        synchronized(lock) {
            if (!playing || audio.state != AudioState.Playing) return
            val expected = expected() ?: return
            when (val action = correctDrift(audio.positionMs() - expected, expected)) {
                DriftAction.Keep -> audio.setSpeed(1f)
                is DriftAction.Rate -> audio.setSpeed(action.speed)
                is DriftAction.Seek -> {
                    if (action.positionMs > audio.positionMs()) { audio.skipBefore(action.positionMs); audio.setSpeed(1f) }
                    else audio.setSpeed(1f - DRIFT_MAX_RATE) // adiantado demais: não dá para voltar, só esperar
                }
            }
        }
    }

    /** O motor de áudio começou a tocar (fim da pré-carga ou da recarga): pula o que o anfitrião já passou. */
    fun onAudioState(state: AudioState) {
        synchronized(lock) {
            if (state == AudioState.Playing && playing) expected()?.let { audio.skipBefore(it) }
        }
    }
}
