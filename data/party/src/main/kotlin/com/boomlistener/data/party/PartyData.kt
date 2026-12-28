// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Uma música do aparelho que pode ir para o catálogo da sala. [key] é o endereço dela; só o aparelho dono o conhece. */
data class PartyTrack(val key: String, val title: String, val artist: String, val album: String, val durationMs: Long)

/**
 * A única sala do app. Nada conecta até a pessoa criar ou entrar numa sala; a
 * sala continua quando ela sai da tela e acaba em [PartyEngine.leave].
 */
object PartyData {
    @Volatile
    private var instance: PartyEngine? = null

    @Volatile
    private var tracks: Map<String, PartyTrack> = emptyMap()

    @Volatile
    private var coverReader: (suspend (String) -> ByteArray?)? = null
    private var photoReader: (suspend () -> ByteArray?)? = null

    private val _active = MutableStateFlow(false)

    /** Há uma sala aberta (criada, entrando ou dentro): a barra de cima mostra um aviso. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    /** As músicas que esta pessoa oferece à sala. Chame antes de criar ou entrar (e de novo quando mudar). */
    fun setTracks(list: List<PartyTrack>) {
        tracks = list.associateBy { it.key }
    }

    /** Como ler a capa (JPEG pequeno) de uma música do aparelho pelo endereço dela; dado pela tela, que enxerga a biblioteca. */
    fun setCoverReader(reader: suspend (String) -> ByteArray?) {
        coverReader = reader
    }

    /** Como ler a foto de perfil (JPEG pequeno) desta pessoa, que vai à sala para a bolinha dela; dado pela tela, que enxerga o perfil. */
    fun setPhotoReader(reader: suspend () -> ByteArray?) {
        photoReader = reader
    }

    /** A capa (JPEG pequeno) de uma música desta pessoa, para a notificação da sala; `null` se não tem ou ainda não há leitor. */
    suspend fun readOwnCover(uri: String): ByteArray? = coverReader?.invoke(uri)

    fun engine(context: Context): PartyEngine =
        instance ?: synchronized(this) {
            instance ?: createEngine(context.applicationContext).also { instance = it }
        }

    private fun createEngine(context: Context): PartyEngine {
        val sockets = okHttpPartySocketFactory()
        val streamer = HostAudioStreamer(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        return PartyEngine(
            scope = scope,
            peers = webRtcPartyPeerFactory(context),
            // elapsedRealtime conta o tempo com a tela apagada; nanoTime para no sono e desalinhava os relógios dos dois celulares
            now = { android.os.SystemClock.elapsedRealtime() },
            signaling = { code, role, onSignal ->
                RoomSignaling(code = code, role = role, sockets = sockets, onMessage = onSignal).also { it.start() }
            },
            photoProvider = { photoReader?.invoke() },
            coverProvider = { key -> if (tracks.containsKey(key)) coverReader?.invoke(key) else null },
            ownCatalog = { tracks.values.map { CatalogEntry("", it.key, it.title, it.artist, it.album, it.durationMs) } },
            audioFactory = { onState -> GuestAudioPlayer(onStateChange = onState).also { it.start() } },
            launcherFactory = { sink, playhead ->
                AudioStreamLauncher { key, startMs, streamId ->
                    val active = AtomicBoolean(true)
                    if (tracks.containsKey(key)) {
                        thread(name = "party-send") {
                            try {
                                streamer.stream(Uri.parse(key), startMs, streamId, sink, playhead) { active.get() }
                            } catch (e: Exception) {
                                // formato que o codificador não aceita ou arquivo sumiu: a faixa fica muda
                                // TEMPORÁRIO (sai antes de qualquer release): antes o erro sumia sem deixar rastro.
                                com.boomlistener.core.common.DiagnosticLog.log("party", "origem: erro no envio fluxo=$streamId: ${e::class.simpleName}: ${e.message?.take(80)}")
                            }
                        }
                    }
                    AutoCloseable { active.set(false) }
                }
            },
        ).also { engine ->
            scope.launch { engine.state.collect { _active.value = it is RoomState.Hosting || it is RoomState.Joining || it is RoomState.InRoom || it is RoomState.Reconnecting } }
        }
    }
}
