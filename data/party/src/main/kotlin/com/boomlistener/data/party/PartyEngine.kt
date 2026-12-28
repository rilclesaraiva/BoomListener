// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val HOST_ID = "host"
private const val LOCAL_ID = "host-local"
private const val TICK_MS = 500L
private const val FAST_PING_MS = 2_000L
private const val SLOW_PING_MS = 10_000L
private const val FAST_PINGS = 5

/**
 * Tudo da party junto: a sala ([PartyRoom]), os controladores de quem toca e de
 * quem segue, o áudio e a biblioteca misturada. A tela só olha os fluxos e
 * chama os métodos.
 *
 * **O anfitrião também ouve pelo caminho dos convidados** (um convidado "de
 * volta para casa", [LOCAL_ID]): o áudio que ele manda a todos também entra no
 * próprio motor de áudio, então todos, inclusive ele, ouvem o mesmo fluxo e
 * no mesmo compasso. O player normal do app não toca enquanto a sala toca.
 *
 * Quem controla segue [controlDecision] (2 pessoas: qualquer uma; 3+: pular por maioria, o resto só o anfitrião); qualquer um pede músicas
 * para a fila. O catálogo que cada pessoa oferece é o que [ownCatalog] devolve.
 */
class PartyEngine(
    private val scope: CoroutineScope,
    peers: PartyPeerFactory,
    signaling: (code: String, role: String, onSignal: (SignalMessage) -> Unit) -> SignalChannel,
    newCode: () -> String = { generateRoomCode() },
    /** As músicas que esta pessoa oferece à sala (só dados, nunca arquivo). */
    private val ownCatalog: () -> List<CatalogEntry>,
    /** Cria o motor de áudio já ligado; [onState] avisa Buffering/Playing/Ended. */
    private val audioFactory: (onState: (AudioState) -> Unit) -> PartyAudioOut,
    /** Como transmitir uma faixa minha: lê o arquivo e manda quadros para o [AudioSink], no ritmo de [playheadMs]. */
    private val launcherFactory: (sink: AudioSink, playheadMs: () -> Long) -> AudioStreamLauncher,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Lê e comprime (JPEG pequeno) a capa de uma música desta pessoa; `null` se não tem. */
    private val coverProvider: suspend (trackKey: String) -> ByteArray? = { null },
    /** A foto de perfil desta pessoa (JPEG pequeno); `null` se não tem. */
    private val photoProvider: suspend () -> ByteArray? = { null },
) {
    private val room: PartyRoom = PartyRoom(
        scope = scope,
        peers = peers,
        signaling = signaling,
        newCode = newCode,
        onHostMessage = { guest, data -> host?.onGuestMessage(guest, data) },
        onGuestMessage = { data -> guest?.onMessage(data) },
        onHostGuestConnected = { id -> host?.onGuestConnected(id) },
        onHostGuestLeft = { id -> host?.onGuestLeft(id) },
        onGuestConnected = ::onGuestConnected,
        onGuestEnded = ::endGuest,
        onGuestDropped = ::onGuestDropped,
    )

    val state: StateFlow<RoomState> get() = room.state

    private val _catalog = MutableStateFlow<List<CatalogEntry>>(emptyList())
    /** Todas as músicas da sala (de todos), com o dono de cada uma. */
    val catalog: StateFlow<List<CatalogEntry>> = _catalog.asStateFlow()

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val _photos = MutableStateFlow<Map<String, ByteArray>>(emptyMap())
    /** Foto de perfil de quem mandou uma, pelo mesmo id do [roster]. Sem foto, a bolinha mostra a inicial. */
    val photos: StateFlow<Map<String, ByteArray>> = _photos.asStateFlow()

    private val _roster = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Nome de cada pessoa da sala, pelo mesmo id que aparece como dono das músicas. */
    val roster: StateFlow<Map<String, String>> = _roster.asStateFlow()

    private val _skipVotes = MutableStateFlow(SkipVoteStatus(0, 0))

    /** Votação para pular a faixa que toca (0 votos = não há votação). */
    val skipVotes: StateFlow<SkipVoteStatus> = _skipVotes.asStateFlow()

    private val _waiting = MutableStateFlow(false)

    /**
     * O som desta pessoa ainda não está tocando de verdade: carregando (pré-carga ou recarga) ou segurando o começo
     * até os outros terem o áudio. O player mostra "carregando" e a barra espera, em vez de correr sem som.
     */
    val waiting: StateFlow<Boolean> = _waiting.asStateFlow()

    @Volatile private var audioBuffering = false
    @Volatile private var holding = false

    private fun updateWaiting() { _waiting.value = audioBuffering || holding }

    private fun onHolding(on: Boolean) { holding = on; updateWaiting() }

    private val _guestControl = MutableStateFlow(false)

    /** Todos controlam a sala (interruptor do anfitrião); o convidado fica sabendo pelo anfitrião. */
    val guestControl: StateFlow<Boolean> = _guestControl.asStateFlow()

    @Volatile private var myId: String = HOST_ID
    /** O id desta pessoa na sala ("host" para o anfitrião). */
    val selfId: String get() = myId

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    @Volatile private var host: PartyHostController? = null
    @Volatile private var local: PartyGuestController? = null
    @Volatile private var guest: PartyGuestController? = null
    @Volatile private var audio: PartyAudioOut? = null
    private var loops: Job? = null
    private var rosterJob: Job? = null

    // ---- sala ----

    /** Cria a sala e devolve o código na forma de tela. */
    fun create(autoAccept: Boolean = true, name: String = ""): String {
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.create: começo")
        reset()
        myId = HOST_ID
        val player = audioFactory(::onHostAudioState)
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.create: áudio criado")
        audio = player
        val transport = object : HostTransport {
            override fun broadcast(data: ByteArray): Int {
                val sent = room.hostSession?.broadcast(data) ?: 0
                local?.onMessage(data)
                return sent
            }

            override fun sendTo(guest: String, data: ByteArray): Boolean = room.hostSession?.sendTo(guest, data) ?: false
        }
        val sink = object : AudioSink {
            override fun queuedBytes(): Long = room.hostSession?.maxBufferedBytes() ?: 0L
            override fun send(packet: ByteArray) { transport.broadcast(packet) }
        }
        lateinit var controller: PartyHostController
        controller = PartyHostController(
            selfId = HOST_ID,
            now = now,
            transport = transport,
            launcher = launcherFactory(sink) { controller.positionMs() },
            onCatalogChanged = { _catalog.value = it },
            onQueueChanged = { _queue.value = it },
            onNowPlaying = { _nowPlaying.value = it },
            localGuestId = LOCAL_ID,
            onNeedOwnCover = { key -> scope.launch { host?.onOwnCover(key, coverProvider(key) ?: ByteArray(0)) } }, // vazio = sem capa
            onCover = ::onCoverReceived,
            onPhoto = ::onPhotoReceived,
        )
        scope.launch { photoProvider()?.let { data -> _photos.value = _photos.value + (selfId to data); host?.setOwnPhoto(data) } }
        // O que o convidado "de volta para casa" fala (hoje só o "pronto") vai direto ao anfitrião.
        val loopback = PartyGuestController(LOCAL_ID, "", now, send = { data -> host?.onGuestMessage(LOCAL_ID, data); true }, audio = player,
            onSkipVotes = { count, needed -> _skipVotes.value = SkipVoteStatus(count, needed) }, onHolding = ::onHolding)
        // O relógio do anfitrião é o próprio: uma medida com ida e volta zero basta.
        val t = now()
        loopback.onMessage(PartyMessage.Pong(HOST_ID, t, t).toJson().toByteArray())
        host = controller
        local = loopback
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.create: antes de room.create")
        val code = room.create(autoAccept)
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.create: sala criada")
        controller.setOwnCatalog(ownCatalog())
        loops = scope.launch {
            var lastMemoryLog = 0L
            while (isActive) {
                loopback.tick(); controller.tick(); controller.endIfStuck(audioBuffering)
                // Temporário (sai antes de qualquer release): OutOfMemory no Moto G20 ao receber um Mix de ~300 faixas.
                val nowMs = System.nanoTime() / 1_000_000
                if (nowMs - lastMemoryLog >= 3_000) {
                    lastMemoryLog = nowMs
                    val rt = Runtime.getRuntime()
                    val (covers, coverKb) = com.boomlistener.core.common.RoomArtwork.usage()
                    val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
                    // Acima de 100 MB, força uma coleta e mede de novo: separa lixo ainda não coletado de memória que
                    // algo segura de verdade (só neste registro temporário; sai antes de qualquer release).
                    val afterGc = if (usedMb > 100) { System.gc(); "; depois da coleta=${(rt.totalMemory() - rt.freeMemory()) / 1_048_576}MB" } else ""
                    com.boomlistener.core.common.DiagnosticLog.log("party", "memória: heap=${usedMb}MB de ${rt.maxMemory() / 1_048_576}MB$afterGc, capas da sala=$covers (${coverKb}KB), threads=${Thread.activeCount()}; sistema: ${com.boomlistener.core.common.DiagnosticLog.memorySummary()}")
                }
                delay(TICK_MS)
            }
        }
        rosterJob = scope.launch {
            room.state.collect { st ->
                if (st !is RoomState.Hosting) return@collect
                val people = listOf(RosterEntry(HOST_ID, name)) + st.people.filter { it.connected }.map { RosterEntry(it.id, it.name) }
                _roster.value = people.associate { it.id to it.name }
                controller.setRoster(people)
            }
        }
        return code
    }

    /** Entra numa sala pelo código digitado. */
    fun join(input: String, name: String) {
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.join: começo")
        reset()
        val player = audioFactory(::onGuestAudioState)
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.join: áudio criado")
        audio = player
        lateinit var controller: PartyGuestController
        val guestId = randomGuestId(java.security.SecureRandom())
        myId = guestId
        val sink = object : AudioSink {
            override fun queuedBytes(): Long = room.guestSession?.bufferedBytes ?: 0L
            override fun send(packet: ByteArray) { room.guestSession?.send(packet) }
        }
        controller = PartyGuestController(
            selfId = guestId,
            name = name,
            now = now,
            send = { room.guestSession?.send(it) ?: false },
            audio = player,
            launcher = launcherFactory(sink) { controller.hostPositionMs() },
            onCatalog = { _catalog.value = it },
            onQueue = { _queue.value = it },
            onRoomCode = room::updateCode,
            onNowPlaying = { _nowPlaying.value = it },
            onRoster = { people -> _roster.value = people.associate { it.id to it.name } },
            onSettings = { _guestControl.value = it },
            onSkipVotes = { count, needed -> _skipVotes.value = SkipVoteStatus(count, needed) },
            onHolding = ::onHolding,
            onNeedCover = { key -> scope.launch { guest?.sendCover(key, coverProvider(key) ?: ByteArray(0)) } }, // vazio = sem capa
            onCover = ::onCoverReceived,
            onPhoto = ::onPhotoReceived,
        )
        guest = controller
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.join: antes de room.join")
        room.join(input, name, guestId)
        com.boomlistener.core.common.DiagnosticLog.log("party", "engine.join: depois de room.join, estado=${room.state.value::class.simpleName}")
        if (room.state.value is RoomState.Failed) reset() // código inválido: nada a manter
    }

    private fun onPhotoReceived(ownerId: String, data: ByteArray) {
        _photos.value = _photos.value + (ownerId to data)
    }

    /** Chegou a capa de uma faixa de outra pessoa: o player a lê pelo endereço da faixa. */
    private fun onCoverReceived(ownerId: String, key: String, data: ByteArray) {
        com.boomlistener.core.common.RoomArtwork.put(com.boomlistener.core.common.RoomArtwork.uri(ownerId, key), data)
    }

    /** Sai da sala (ou desiste de entrar) e solta tudo. */
    fun leave() {
        reset()
        room.leave()
    }

    private fun onGuestConnected() {
        val controller = guest ?: return
        controller.onConnected()
        controller.publishCatalog(ownCatalog())
        scope.launch { photoProvider()?.let { data -> _photos.value = _photos.value + (selfId to data); guest?.sendPhoto(data) } }
        loops?.cancel() // volta de uma queda: o laço antigo sai
        loops = scope.launch {
            var pings = 0
            var nextPing = 0L
            while (isActive) {
                controller.tick()
                if (now() >= nextPing) {
                    controller.ping()
                    pings++
                    nextPing = now() + if (pings < FAST_PINGS) FAST_PING_MS else SLOW_PING_MS
                }
                delay(TICK_MS)
            }
        }
    }

    /** A conexão caiu: o laço de ping para e o áudio espera; o anfitrião manda o estado de novo quando a volta der certo. */
    private fun onGuestDropped() {
        loops?.cancel(); loops = null
        guest?.dropped()
    }

    /** A conexão do convidado acabou (caiu, falhou ou foi recusado): para de transmitir e solta o áudio. */
    private fun endGuest() {
        reset()
    }

    private fun reset() {
        loops?.cancel(); loops = null
        rosterJob?.cancel(); rosterJob = null
        host?.stop(); host = null
        local = null
        guest?.close(); guest = null
        audio?.release(); audio = null
        _catalog.value = emptyList(); _queue.value = emptyList(); _nowPlaying.value = null; _roster.value = emptyMap(); _photos.value = emptyMap()
        _localPaused.value = false; audioBuffering = false; holding = false; _waiting.value = false; _guestControl.value = false; _skipVotes.value = SkipVoteStatus(0, 0)
        com.boomlistener.core.common.RoomArtwork.clear()
    }

    private fun onHostAudioState(state: AudioState) {
        audioBuffering = state == AudioState.Buffering; updateWaiting()
        when (state) {
            AudioState.Playing -> local?.onAudioState(state)
            AudioState.Ended -> host?.onTrackEnded()
            else -> Unit
        }
    }

    private fun onGuestAudioState(state: AudioState) {
        audioBuffering = state == AudioState.Buffering; updateWaiting()
        guest?.onAudioState(state)
    }

    // ---- moderação (anfitrião) ----

    fun approve(id: String) = room.approve(id)
    fun deny(id: String) = room.deny(id)
    fun setAutoAccept(on: Boolean) = room.setAutoAccept(on)
    fun kick(id: String) = room.kick(id)

    /** Código novo; quem está dentro recebe o novo. */
    fun resetCode(): String? {
        val code = room.resetCode() ?: return null
        host?.announceCode(code)
        return code
    }

    /** Anfitrião: todos controlam a sala (pausar, pular, barra e fila) ou só pela regra de sempre. */
    fun setGuestControl(on: Boolean) {
        val h = host ?: return
        h.setGuestControl(on)
        _guestControl.value = on
    }

    // ---- ouvir ----

    /** Pede uma música à fila (de qualquer dono presente). */
    fun request(ownerId: String, trackKey: String, position: Int = -1) {
        host?.let { it.request(ownerId, trackKey, position); return }
        guest?.request(ownerId, trackKey, position)
    }

    /** Pede as capas das faixas [items] (de outras bibliotecas) que a pessoa está olhando em "Explorar bibliotecas". */
    fun requestCovers(items: List<QueueItem>) {
        host?.let { it.wantBrowseCovers(selfId, items); return }
        guest?.wantCovers(items)
    }

    /** Onde a música da sala está agora, pelo áudio que esta pessoa ouve. */
    fun positionMs(): Long = audio?.positionMs() ?: 0L

    private val _localPaused = MutableStateFlow(false)

    /** Este aparelho pausou só para si (convidado); a sala segue tocando para os outros. */
    val localPaused: StateFlow<Boolean> = _localPaused.asStateFlow()

    /**
     * O botão de tocar/pausar do player. O anfitrião pausa e retoma para todos; o convidado, quando a regra da sala
     * deixa (2 pessoas), também; quando não deixa (3 ou mais), pausa só para si e ao voltar entra na posição da sala.
     */
    fun setPlaying(play: Boolean) {
        if (play && _localPaused.value) { setLocalPaused(false); return } // estava pausado só aqui (ligação, outro app): volta só aqui
        if (host != null || pausesForEveryone()) { if (play) resume() else pause(); return }
        val g = guest ?: return
        if (play) g.resumeLocal() else g.pauseLocal()
        _localPaused.value = !play
    }

    /**
     * Pausa ou retoma só o som deste aparelho, a sala segue (o anfitrião também: os outros continuam ouvindo). Usado
     * quando o Android tira o foco de áudio (ligação, outro app). Quem pausou a sala toda não passa por aqui.
     */
    fun setLocalPaused(paused: Boolean) {
        val g = guest ?: local ?: return
        if (paused) g.pauseLocal() else g.resumeLocal()
        _localPaused.value = paused
    }

    /** Neste aparelho, pausar mexe na sala toda? */
    fun pausesForEveryone(): Boolean = host != null || controlDecision(ControlAction.PAUSE, _roster.value.size, _guestControl.value) == ControlDecision.Do

    /** Pausa para todos (convidado pede ao anfitrião; ver [controlDecision]). */
    fun pause() { host?.pause(audio?.positionMs() ?: 0L) ?: guest?.control(ControlAction.PAUSE) }

    fun resume() { host?.resume(audio?.positionMs() ?: 0L) ?: guest?.control(ControlAction.RESUME) }

    fun seek(positionMs: Long) { host?.seek(positionMs) ?: guest?.control(ControlAction.SEEK, positionMs) }

    /** Pula para a próxima da fila: o anfitrião na hora; convidado pede (2 pessoas: vale; 3+: precisa de maioria). */
    fun skip() { host?.skip() ?: guest?.control(ControlAction.SKIP) }

    /** Toca a música [count] posições à frente na fila (1 = a próxima) de uma vez, sem passar pelas do meio. */
    fun jumpTo(count: Int) { host?.jumpTo(count) ?: guest?.jump(count) }

    /** Muda a ordem da fila (a música na posição [from] da fila, sem contar a que toca, vai para [to]). */
    fun moveQueued(from: Int, to: Int) { host?.moveQueued(from, to) ?: guest?.moveQueued(from, to) }

    /** Remove da fila a música na posição [index] (sem contar a que toca). */
    fun removeQueued(index: Int) { host?.removeQueued(index) ?: guest?.removeQueued(index) }

    /** Oferece de novo as músicas desta pessoa (a biblioteca mudou). */
    fun refreshLibrary() {
        host?.setOwnCatalog(ownCatalog())
        guest?.publishCatalog(ownCatalog())
    }

    /** Para as telas: o anfitrião ou o convidado pedem pausar etc.? */
    val isHost: Boolean get() = host != null
}
