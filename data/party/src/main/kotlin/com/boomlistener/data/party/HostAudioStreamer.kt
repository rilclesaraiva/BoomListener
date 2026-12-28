// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

const val PARTY_BITRATE = 128_000

/** Para onde vão os pacotes: o canal de dados de um ou de todos os convidados. */
interface AudioSink {
    /** Bytes ainda na fila de envio (o mais cheio entre os convidados). */
    fun queuedBytes(): Long
    fun send(packet: ByteArray)
}

/**
 * Lado do anfitrião: lê o arquivo da música (o mesmo que ele toca), decodifica,
 * recodifica em AAC-LC a [PARTY_BITRATE] e manda quadros ADTS. Não usa o
 * player nem o microfone e não grava nada em disco. Só cobre o que o encoder
 * de AAC do Android aceita (8 a 48 kHz, mono ou estéreo); outra coisa
 * (ex.: 96 kHz) lança [UnsupportedOperationException] e a feature avisa.
 *
 * [stream] é bloqueante: chamar de uma thread de fundo. Termina ao acabar a
 * faixa (manda [AudioPacket.End]) ou quando [isActive] vira `false`.
 */
class HostAudioStreamer(private val context: Context) {

    fun stream(
        uri: Uri,
        startMs: Long,
        streamId: Int,
        sink: AudioSink,
        playheadMs: () -> Long,
        isActive: () -> Boolean,
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw UnsupportedOperationException("sem faixa de áudio")
            extractor.selectTrack(track)
            if (startMs > 0) extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val inFormat = extractor.getTrackFormat(track)
            val dec = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder = dec
            dec.configure(inFormat, null, null, 0)
            dec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var rate = 0
            var channels = 0
            var baseMs = -1L
            var frames = 0
            var pcmSamples = 0L // amostras por canal já entregues ao encoder

            fun pace(frameIndex: Int) {
                val end = aacFramePositionMs(baseMs, frameIndex + 1, rate)
                while (isActive() && !canSendFrame(sink.queuedBytes(), end, playheadMs())) Thread.sleep(SEND_WAIT_MS)
            }

            fun drainEncoder(enc: MediaCodec, untilEnd: Boolean) {
                val ei = MediaCodec.BufferInfo()
                while (isActive()) {
                    val out = enc.dequeueOutputBuffer(ei, if (untilEnd) 10_000 else 0)
                    if (out >= 0) {
                        val isConfig = ei.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && ei.size > 0) {
                            val buf = enc.getOutputBuffer(out)!!
                            val payload = ByteArray(ei.size)
                            buf.position(ei.offset); buf.get(payload)
                            val data = adtsHeader(payload.size, rate, channels) + payload
                            pace(frames)
                            if (!isActive()) { enc.releaseOutputBuffer(out, false); return }
                            sink.send(
                                AudioPacket.Frame(streamId, frames, aacFramePositionMs(baseMs, frames, rate), aacFrameMs(rate), data).encode(),
                            )
                            frames++
                        }
                        enc.releaseOutputBuffer(out, false)
                        if (ei.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    } else if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!untilEnd) return
                    }
                }
            }

            fun feedEncoder(enc: MediaCodec, pcm: ByteArray, eos: Boolean) {
                var offset = 0
                do {
                    val idx = enc.dequeueInputBuffer(10_000)
                    if (idx < 0) { if (!isActive()) return; drainEncoder(enc, false); continue }
                    val buf = enc.getInputBuffer(idx)!!
                    buf.clear()
                    val n = minOf(buf.remaining(), pcm.size - offset)
                    buf.put(pcm, offset, n)
                    offset += n
                    val last = eos && offset >= pcm.size
                    val ptsUs = pcmSamples * 1_000_000L / rate
                    pcmSamples += n / (2 * channels)
                    enc.queueInputBuffer(idx, 0, n, ptsUs, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    drainEncoder(enc, false)
                } while (offset < pcm.size && isActive())
            }

            while (isActive() && !decoderDone) {
                if (!inputDone) {
                    val idx = dec.dequeueInputBuffer(0)
                    if (idx >= 0) {
                        val buf = dec.getInputBuffer(idx)!!
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(idx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = dec.dequeueOutputBuffer(info, 10_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = dec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) {
                            throw UnsupportedOperationException("PCM que não é de 16 bits")
                        }
                        val r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val c = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (sampleRateIndex(r) < 0 || r < 8000 || r > 48000 || c !in 1..2) {
                            throw UnsupportedOperationException("formato sem suporte: ${r} Hz, $c canais")
                        }
                        if (encoder == null) {
                            rate = r; channels = c
                            val ef = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, r, c).apply {
                                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                                setInteger(MediaFormat.KEY_BIT_RATE, PARTY_BITRATE)
                                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                            }
                            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                            encoder = enc
                            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                            enc.start()
                        } else if (r != rate || c != channels) {
                            throw UnsupportedOperationException("o formato mudou no meio da faixa")
                        }
                    }
                    out >= 0 -> {
                        val enc = encoder
                        if (enc != null && info.size > 0) {
                            if (baseMs < 0) baseMs = info.presentationTimeUs / 1000
                            val buf = dec.getOutputBuffer(out)!!
                            val pcm = ByteArray(info.size)
                            buf.position(info.offset); buf.get(pcm)
                            feedEncoder(enc, pcm, false)
                        }
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        dec.releaseOutputBuffer(out, false)
                        if (eos) decoderDone = true
                    }
                }
            }
            val enc = encoder
            if (enc != null && isActive()) {
                feedEncoder(enc, ByteArray(0), true)
                drainEncoder(enc, true)
                // TEMPORÁRIO (sai antes de qualquer release): o fim do envio, para achar por que o aviso de fim se perde.
                com.boomlistener.core.common.DiagnosticLog.log("party", "origem: fim do envio fluxo=$streamId quadros=$frames ativo=${isActive()} decoderDone=$decoderDone")
                if (isActive()) sink.send(AudioPacket.End(streamId, frames).encode())
            } else {
                com.boomlistener.core.common.DiagnosticLog.log("party", "origem: envio parou antes do fim fluxo=$streamId quadros=$frames ativo=${isActive()} decoderDone=$decoderDone")
            }
        } finally {
            runCatching { decoder?.stop() }; runCatching { decoder?.release() }
            runCatching { encoder?.stop() }; runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }
}
