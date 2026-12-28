// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.PlaybackParams
import com.boomlistener.core.player.AudioVisualizer
import kotlin.math.max

/**
 * Lado do convidado: junta os quadros que chegam, espera a pré-carga, decodifica
 * o AAC e toca por um `AudioTrack` (sem Media3: aqui é preciso saber exatamente
 * quanto áudio há guardado, pausar e retomar sem refazer o fluxo e mudar a
 * velocidade em ±3 %). Nada é gravado em disco. Não usa microfone.
 *
 * [onPacket] pode ser chamado de qualquer thread. Quem organiza a sala (a
 * etapa C3) manda [startStream] a cada "tocar" ou "pular" do anfitrião.
 */
class GuestAudioPlayer(
    private val onStateChange: (AudioState) -> Unit = {},
    private val onError: (Throwable) -> Unit = {},
) : PartyAudioOut {
    private val lock = Any()
    private val buffer = StreamBuffer()
    private val gate = PrebufferGate()
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile override var state = AudioState.Idle
        private set

    private var baseMs = 0L // posição da faixa no começo do AudioTrack
    private var needFlush = false
    private var rebase = false
    private var headBase = 0L // cabeça de reprodução do AudioTrack quando baseMs valeu
    @Volatile private var paused = false
    private var pausedApplied = false
    private var pendingSpeed = 1f
    private var streamStartedAtNs = 0L // só para o registro temporário

    // só a thread do player mexe nestes
    private var track: AudioTrack? = null
    private var decoder: MediaCodec? = null
    private var rate = 0
    private var channels = 0

    fun start() {
        if (running) return
        running = true
        thread = Thread(::loop, "party-guest-audio").also { it.start() }
    }

    override fun release() = stop()

    fun stop() {
        running = false
        thread?.join(2_000)
        thread = null
        synchronized(lock) { buffer.startStream(-1); gate.reset() }
        setState(AudioState.Idle)
    }

    /** Começa um fluxo novo (faixa nova ou pulo): tudo o que estava guardado é descartado. */
    override fun startStream(id: Int, positionMs: Long) {
        synchronized(lock) {
            buffer.startStream(id)
            gate.reset()
            baseMs = positionMs
            rebase = true
            needFlush = true
            streamStartedAtNs = System.nanoTime()
        }
        com.boomlistener.core.common.DiagnosticLog.log("party", "áudio: fluxo $id começa em $positionMs ms")
        setState(AudioState.Buffering)
    }

    override fun onPacket(bytes: ByteArray) {
        when (val p = decodeAudioPacket(bytes)) {
            is AudioPacket.Frame -> synchronized(lock) { buffer.add(p) }
            is AudioPacket.End -> synchronized(lock) { buffer.end(p) }
            null -> Unit
        }
    }

    @Volatile private var inWrite = false // TEMPORÁRIO: a thread do áudio está dentro de AudioTrack.write

    /** TEMPORÁRIO (sai antes de qualquer release): retrato do motor para achar por que o áudio fica parado. */
    override fun diagnose(): String {
        val t = track
        val th = thread
        val head = try { t?.playbackHeadPosition?.toString() ?: "-" } catch (_: IllegalStateException) { "solto" }
        val playState = try { t?.playState?.toString() ?: "-" } catch (_: IllegalStateException) { "solto" }
        val under = try { t?.underrunCount?.toString() ?: "-" } catch (_: Throwable) { "?" }
        val (buf, ended, base, reload) = synchronized(lock) { listOf(buffer.buffered.toString(), buffer.ended.toString(), baseMs.toString(), rebase.toString()) }
        val where = th?.stackTrace?.take(3)?.joinToString(">") { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "-"
        return "motor: pausado=$paused aplicado=$pausedApplied portao=${gate.playing} estado=$state track=${if (t == null) "nulo" else "ok"} " +
            "playState=$playState(3=tocando,2=pausado) cabeca=$head sub=$under guardado=$buf fim=$ended base=$base recarga=$reload " +
            "noWrite=$inWrite thread=${th?.state ?: "-"} em=$where"
    }

    /** Posição da faixa que está saindo agora. */
    override fun positionMs(): Long {
        val t = track
        val (base, head0, reloading) = synchronized(lock) { Triple(baseMs, headBase, rebase) }
        // Faixa nova ou salto pedido, ainda sem som novo: a cabeça do AudioTrack é a do trecho anterior (por isso a barra
        // mostrava o ponto pedido + o tempo já tocado). Só vale de novo quando o primeiro quadro do trecho novo entra.
        if (t == null || rate == 0 || reloading) return base
        // A thread do áudio solta e recria o AudioTrack ao trocar de faixa, enquanto a principal pergunta a posição: o
        // AudioTrack solto lança IllegalStateException (provado pelo registro de crash de 25/12/2026). Sem cabeça valendo,
        // fica a base até o trecho novo começar.
        val head = try { t.playbackHeadPosition.toLong() } catch (_: IllegalStateException) { return base }
        return base + (head - head0) * 1000 / rate
    }

    /** Pausa e retoma sem perder o que está guardado. */
    override fun setPaused(paused: Boolean) { this.paused = paused }

    /** Áudio guardado à frente do que está tocando, em ms. */
    fun bufferedMs(): Long = synchronized(lock) { buffer.buffered }

    /** Descarta o que já ficou para trás de [positionMs] (alcançar o anfitrião depois de uma pausa). */
    override fun skipBefore(positionMs: Long) {
        synchronized(lock) {
            val dropped = buffer.dropBefore(positionMs)
            com.boomlistener.core.common.DiagnosticLog.log("party", "áudio: pulo até $positionMs ms descartou $dropped quadros")
            if (dropped > 0) {
                baseMs = buffer.nextPositionMs ?: positionMs
                rebase = true
                needFlush = true
            }
        }
    }

    /** Velocidade de 0,97 a 1,03 para a correção de deriva. */
    override fun setSpeed(speed: Float) {
        synchronized(lock) { pendingSpeed = speed.coerceIn(1f - DRIFT_MAX_RATE, 1f + DRIFT_MAX_RATE) }
    }

    private fun setState(s: AudioState) {
        if (state != s) { state = s; onStateChange(s) }
    }

    private fun loop() {
        // Antes (provado nos registros de 27/12/2026: "track=nulo thread=TERMINATED" com o estado ainda "Playing"), qualquer
        // exceção do codec ou do AudioTrack matava a thread em silêncio (onError não fazia nada) e o aparelho deixava de
        // tocar enquanto o resto da sala seguia. Agora o erro é registrado, o motor é refeito e o laço continua; só desiste
        // se o erro se repetir sem parar.
        var errors = 0
        var windowStartNs = 0L
        try {
            while (running) {
                try {
                    step()
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Throwable) {
                    val nowNs = System.nanoTime()
                    if (nowNs - windowStartNs > 10_000_000_000L) { windowStartNs = nowNs; errors = 0 }
                    errors++
                    com.boomlistener.core.common.DiagnosticLog.log(
                        "party",
                        "áudio: erro no laço (#$errors): ${e::class.java.simpleName}: ${e.message} em ${e.stackTrace.firstOrNull()}",
                    )
                    if (errors > 5) throw e
                    resetEngine()
                    Thread.sleep(100)
                }
            }
        } catch (e: InterruptedException) {
            // parou
        } catch (e: Throwable) {
            onError(e)
        } finally {
            AudioVisualizer.resetExternal(); AudioVisualizer.setExternalPosition(0L, false)
            runCatching { track?.stop() }; runCatching { track?.release() }
            runCatching { decoder?.stop() }; runCatching { decoder?.release() }
            track = null; decoder = null; rate = 0
        }
    }

    /** Solta o decodificador e o AudioTrack (o próximo quadro abre de novo) e marca a posição para ser tomada do quadro seguinte. */
    private fun resetEngine() {
        runCatching { track?.stop() }; runCatching { track?.release() }
        runCatching { decoder?.stop() }; runCatching { decoder?.release() }
        track = null; decoder = null; rate = 0
        synchronized(lock) { rebase = true }
    }

    private fun step() {
        // O visualizador da capa precisa saber onde a música está saindo agora e se está tocando.
        AudioVisualizer.setExternalPosition(positionMs() * 1000, gate.playing && !paused)
        if (paused) {
            if (!pausedApplied) { track?.pause(); pausedApplied = true }
            Thread.sleep(20)
            return
        } else if (pausedApplied) {
            pausedApplied = false
            if (gate.playing) track?.play()
        }
        val decision: GateDecision
        val speed: Float
        synchronized(lock) {
            speed = pendingSpeed
            decision = gate.update(buffer.buffered, buffer.ended)
        }
        when (decision) {
            GateDecision.Start -> {
                com.boomlistener.core.common.DiagnosticLog.log(
                    "party",
                    "áudio: pré-carga completa ${(System.nanoTime() - streamStartedAtNs) / 1_000_000} ms depois do começo do fluxo, guardado=${bufferedMs()} ms",
                )
                track?.play(); setState(AudioState.Playing) // pode chamar skipBefore (marca needFlush)
            }
            GateDecision.Stall -> { track?.pause(); setState(AudioState.Buffering) }
            GateDecision.Nothing -> Unit
        }
        // A troca de fluxo ou o pulo pede para esvaziar o que está no decodificador e no AudioTrack. Isto vem
        // **depois** da decisão acima (o pulo do começo da reprodução acontece nela) e **antes** de pegar o
        // quadro, para não tocar um quadro velho; e o AudioTrack volta a tocar, senão ficava mudo depois do
        // pulo (visto nos registros de 25/12/2026: posição do áudio parada até a próxima pré-carga).
        val flush = synchronized(lock) { needFlush.also { needFlush = false } }
        if (flush) {
            runCatching { decoder?.flush() }
            AudioVisualizer.resetExternal()
            track?.apply { pause(); flush() }
            if (gate.playing) track?.play()
        }
        val frame: AudioPacket.Frame? = synchronized(lock) { if (gate.playing) buffer.poll() else null }
        if (frame == null) {
            val done = synchronized(lock) { buffer.finished && buffer.stream >= 0 }
            if (done && state == AudioState.Playing) { drainAndEnd() }
            Thread.sleep(15)
            return
        }
        if (frame != null) {
            synchronized(lock) {
                if (rebase) {
                    baseMs = frame.positionMs
                    headBase = track?.playbackHeadPosition?.toLong() ?: 0L
                    rebase = false
                }
            }
        }
        play(frame, speed)
    }

    private fun drainAndEnd() {
        // espera o que ainda está no AudioTrack acabar de sair
        val t = track
        if (t != null && rate > 0) Thread.sleep(300)
        track?.pause()
        setState(AudioState.Ended)
    }

    private fun play(frame: AudioPacket.Frame, speed: Float) {
        val info = parseAdts(frame.data) ?: return
        if (decoder == null || info.sampleRate != rate || info.channels != channels) open(info)
        val dec = decoder!!
        val t = track!!
        applySpeed(t, speed)

        val payload = frame.data.copyOfRange(ADTS_HEADER_SIZE, frame.data.size)
        var queued = false
        while (running && !queued) {
            val idx = dec.dequeueInputBuffer(10_000)
            if (idx >= 0) {
                val buf = dec.getInputBuffer(idx)!!
                buf.clear(); buf.put(payload)
                dec.queueInputBuffer(idx, 0, payload.size, frame.positionMs * 1000, 0)
                queued = true
            }
            drain(dec, t)
        }
        drain(dec, t)
    }

    private var visualizerErrors = 0

    private fun drain(dec: MediaCodec, t: AudioTrack) {
        val bi = MediaCodec.BufferInfo()
        while (true) {
            val out = dec.dequeueOutputBuffer(bi, 0)
            if (out < 0) return
            if (bi.size > 0) {
                val pcm = ByteArray(bi.size)
                val buf = dec.getOutputBuffer(out)!!
                buf.position(bi.offset); buf.get(pcm)
                // Enfeite: se o visualizador falhar, o som segue (antes o erro dele derrubava o laço e o quadro se perdia).
                try { AudioVisualizer.feedPcm16(pcm, pcm.size, rate, channels, bi.presentationTimeUs) } catch (e: RuntimeException) {
                    // Temporário (sai antes de qualquer release): o conserto não pode esconder a falha; registra as 5 primeiras.
                    if (visualizerErrors++ < 5) com.boomlistener.core.common.DiagnosticLog.log("party", "áudio: erro do visualizador ignorado (#$visualizerErrors): ${e.javaClass.simpleName}: ${e.message}")
                }
                inWrite = true
                try { t.write(pcm, 0, pcm.size) } finally { inWrite = false } // bloqueia se o AudioTrack está cheio: é o que dá o ritmo
            }
            dec.releaseOutputBuffer(out, false)
        }
    }

    private fun applySpeed(t: AudioTrack, speed: Float) {
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) return
        runCatching {
            val current = t.playbackParams.speed
            if (current != speed) t.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f)
        }
    }

    private fun open(info: AdtsInfo) {
        runCatching { decoder?.stop() }; runCatching { decoder?.release() }
        runCatching { track?.stop() }; runCatching { track?.release() }
        rate = info.sampleRate; channels = info.channels

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_IS_ADTS, 0)
            setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(audioSpecificConfig(rate, channels)))
        }
        decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
            it.configure(format, null, null, 0)
            it.start()
        }
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(mask).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(min, rate * channels * 2 / 2)) // ~0,5 s
            .build()
        if (gate.playing) track?.play()
    }
}
