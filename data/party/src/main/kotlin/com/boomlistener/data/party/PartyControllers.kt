// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

enum class AudioState { Idle, Buffering, Playing, Ended }

/** Folga entre o pedido de tocar e o começo marcado: tempo para a pré-carga (15 s de áudio) chegar. Medido no anfitrião: ~4,5 s. */
const val START_LEAD_MS = 6_000L

/** O que está tocando na sala e se está tocando ou pausado. */
data class NowPlaying(val ownerId: String, val trackKey: String, val playing: Boolean)

/** O que o convidado precisa do motor de áudio (o [GuestAudioPlayer]; trocado por um falso nos testes). */
interface PartyAudioOut {
    val state: AudioState
    fun startStream(id: Int, positionMs: Long)
    fun onPacket(bytes: ByteArray)
    fun positionMs(): Long
    fun skipBefore(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setPaused(paused: Boolean)

    /** Fim da sala: libera o motor de áudio. */
    fun release() {}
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
 * Cabeça do anfitrião: decide o que toca, guarda os catálogos de todos e a
 * fila, e avisa os convidados. A faixa pode ser de **qualquer pessoa da sala**:
 * se o dono é o anfitrião, ele mesmo transmite; se é um convidado, o anfitrião
 * manda o dono transmitir ([PartyMessage.Source]) e repassa o áudio dele a
 * todos (estrela: ninguém se conecta a ninguém além do anfitrião). A cada
 * faixa, pulo ou convidado novo começa um fluxo de áudio novo (número maior),
 * para o convidado nunca misturar áudio de duas posições. [now] é o relógio do
 * anfitrião, o que todos seguem.
 *
 * Quem toca no próprio aparelho o que vem de outro dono (inclusive o anfitrião,
 * quando o dono é um convidado) recebe o áudio pelo mesmo caminho dos
 * convidados: a tela liga um convidado "de volta para casa" ao anfitrião.
 */
class PartyHostController(
    private val selfId: String,
    private val now: () -> Long,
    private val transport: HostTransport,
    private val launcher: AudioStreamLauncher,
    private val onCatalogChanged: (List<CatalogEntry>) -> Unit = {},
    private val onQueueChanged: (List<QueueItem>) -> Unit = {},
    private val onNowPlaying: (NowPlaying?) -> Unit = {},
) {
    private val lock = Any()
    private var stream = 0
    private var trackKey: String? = null
    private var owner: String = selfId
    private var playing = false
    private var anchorPos = 0L
    private var anchorAt = 0L
    private var handle: AutoCloseable? = null

    private val present = mutableSetOf(selfId)
    private val catalogs = mutableMapOf<String, CatalogStore>()
    private val queue = mutableListOf<QueueItem>()
    private var roster: List<RosterEntry> = emptyList()
    private val skipVotes = SkipVotes()

    /** Onde o anfitrião está na faixa agora (o ritmo do envio acompanha isto). */
    fun positionMs(): Long = synchronized(lock) { expectedPositionMs(anchorPos, anchorAt, now(), playing) }

    // ---- catálogo e fila ----

    /** O que o próprio anfitrião oferece à sala. */
    fun setOwnCatalog(entries: List<CatalogEntry>) {
        synchronized(lock) {
            catalogs[selfId] = CatalogStore().also { st -> chunkCatalog(entries.map { it.copy(ownerId = selfId) }).forEach(st::apply) }
            publishCatalog()
        }
    }

    /** Todos os catálogos juntos (cada pessoa só aparece com as faixas dela). */
    fun allEntries(): List<CatalogEntry> = synchronized(lock) { catalogs.values.flatMap { it.entries } }

    fun queueItems(): List<QueueItem> = synchronized(lock) { queue.toList() }

    /** Pede uma faixa; toca já se não há nada tocando, senão entra no fim da fila. Recusa dono ausente ou faixa que o dono não oferece. */
    fun request(ownerId: String, key: String): Boolean = synchronized(lock) {
        if (ownerId !in present || catalogs[ownerId]?.entries?.any { it.trackKey == key } != true) return@synchronized false
        if (trackKey == null) {
            playFromLocked(ownerId, key, 0)
        } else {
            queue += QueueItem(ownerId, key)
            publishQueue()
        }
        true
    }

    /** A faixa acabou (quem toca avisa): passa para a próxima da fila, ou para. */
    fun onTrackEnded() {
        synchronized(lock) { advance() }
    }

    private fun advance() {
        while (queue.isNotEmpty()) {
            val next = queue.removeAt(0)
            if (next.ownerId in present && catalogs[next.ownerId]?.entries?.any { it.trackKey == next.trackKey } == true) {
                publishQueue()
                playFromLocked(next.ownerId, next.trackKey, 0)
                return
            }
        }
        publishQueue()
        stopLocked()
    }

    // ---- tocar ----

    /** Toca uma faixa do próprio anfitrião. */
    fun play(trackKey: String, positionMs: Long) {
        synchronized(lock) { playFromLocked(selfId, trackKey, positionMs) }
    }

    private fun playFromLocked(ownerId: String, key: String, positionMs: Long) {
        skipVotes.reset()
        this.trackKey = key
        owner = ownerId
        anchor(positionMs, true, START_LEAD_MS)
        restartStream(positionMs)
        sendPlay()
    }

    fun pause(positionMs: Long) {
        synchronized(lock) {
            if (trackKey == null) return
            anchor(positionMs, false)
            transport.broadcast(PartyMessage.Pause(positionMs, anchorAt).toJson().toByteArray())
            onNowPlaying(NowPlaying(owner, trackKey!!, false))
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
            anchor(positionMs, playing, if (playing) START_LEAD_MS else 0L)
            restartStream(positionMs)
            transport.broadcast(PartyMessage.Seek(positionMs, anchorAt, stream).toJson().toByteArray())
        }
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    private fun stopLocked() {
        skipVotes.reset()
        handle?.close(); handle = null
        trackKey = null; playing = false
        onNowPlaying(null)
    }

    // ---- gente ----

    /** Quem está na sala (nome de cada um); avisa todos e quem entrar depois. */
    fun setRoster(people: List<RosterEntry>) {
        synchronized(lock) {
            if (people == roster) return
            roster = people
            transport.broadcast(PartyMessage.Roster(people).toJson().toByteArray())
        }
    }

    /** Avisa quem está na sala do código novo (depois de [HostSession.rekey]). */
    fun announceCode(code: String) {
        transport.broadcast(PartyMessage.RoomCode(code).toJson().toByteArray())
    }

    fun onGuestConnected(guest: String) {
        synchronized(lock) {
            present += guest
            publishCatalog()
            publishQueue()
            if (roster.isNotEmpty()) transport.sendTo(guest, PartyMessage.Roster(roster).toJson().toByteArray())
            if (trackKey == null) return
            // um convidado novo precisa do fluxo desde a posição de agora; os outros refazem a pré-carga
            val pos = expectedPositionMs(anchorPos, anchorAt, now(), playing)
            anchor(pos, playing, if (playing) START_LEAD_MS else 0L)
            restartStream(pos)
            sendPlay()
            if (!playing) transport.broadcast(PartyMessage.Pause(pos, anchorAt).toJson().toByteArray())
        }
    }

    /** O convidado saiu: some o catálogo dele e as faixas dele da fila; se era ele que transmitia, passa para a próxima. */
    fun onGuestLeft(guest: String) {
        synchronized(lock) {
            if (!present.remove(guest)) return
            catalogs.remove(guest)
            queue.removeAll { it.ownerId == guest }
            skipVotes.remove(guest)
            publishCatalog()
            if (trackKey != null && owner == guest) { handle = null; advance() } else publishQueue()
        }
    }

    fun onGuestMessage(guest: String, data: ByteArray) {
        if (isAudioPacket(data)) { relay(guest, data); return }
        when (val message = parsePartyMessage(String(data, Charsets.UTF_8))) {
            is PartyMessage.Ping ->
                transport.sendTo(guest, PartyMessage.Pong(selfId, message.sentAt, now()).toJson().toByteArray())
            is PartyMessage.Catalog -> synchronized(lock) {
                if (guest !in present) return
                val store = catalogs.getOrPut(guest) { CatalogStore() }
                store.apply(message.copy(entries = message.entries.map { it.copy(ownerId = guest) }))
                publishCatalog()
            }
            is PartyMessage.Request -> request(message.ownerId, message.trackKey)
            is PartyMessage.Control -> onControl(guest, message)
            else -> Unit
        }
    }

    /** Pedido de controle de um convidado: vale pela regra de [controlDecision] (2 pessoas: tudo; 3+: só pular, por maioria). */
    private fun onControl(guest: String, m: PartyMessage.Control) {
        synchronized(lock) {
            if (guest !in present || trackKey == null) return
            when (controlDecision(m.action, present.size)) {
                ControlDecision.Reject -> Unit
                ControlDecision.Do -> when (m.action) {
                    ControlAction.PAUSE -> pause(positionMs())
                    ControlAction.RESUME -> resume(positionMs())
                    ControlAction.SEEK -> seek(m.positionMs.coerceAtLeast(0L))
                    ControlAction.SKIP -> advance()
                }
                ControlDecision.Vote -> if (skipVotes.add(guest) >= skipVotesNeeded(present.size)) advance()
            }
        }
    }

    /** Áudio da origem (o dono convidado) vai para todos, inclusive de volta a ele, que também ouve pelo mesmo caminho. */
    private fun relay(guest: String, data: ByteArray) {
        val ok = synchronized(lock) {
            trackKey != null && owner == guest && data.size > 4 && java.nio.ByteBuffer.wrap(data).getInt(1) == stream
        }
        if (ok) transport.broadcast(data)
    }

    // ---- internos (chamar com o lock) ----

    /**
     * [leadMs] adia o começo: a faixa só "anda" a partir de agora + [leadMs], dando tempo de a pré-carga
     * do áudio chegar antes (sem isso o começo da música já teria passado quando o som pudesse tocar).
     */
    private fun anchor(pos: Long, isPlaying: Boolean, leadMs: Long = 0L) {
        anchorPos = pos; anchorAt = now() + leadMs; playing = isPlaying
    }

    private fun restartStream(startMs: Long) {
        handle?.close()
        stream++
        val key = trackKey!!
        val who = owner
        handle = if (who == selfId) {
            launcher.launch(key, startMs, stream)
        } else {
            transport.sendTo(who, PartyMessage.Source(key, startMs, stream).toJson().toByteArray())
            AutoCloseable { transport.sendTo(who, PartyMessage.SourceStop.toJson().toByteArray()) }
        }
    }

    private fun sendPlay() {
        transport.broadcast(PartyMessage.Play(owner, trackKey!!, anchorPos, anchorAt, stream).toJson().toByteArray())
        onNowPlaying(NowPlaying(owner, trackKey!!, true))
    }

    private fun publishCatalog() {
        val all = catalogs.values.flatMap { it.entries }
        chunkCatalog(all).forEach { transport.broadcast(it.toJson().toByteArray()) }
        onCatalogChanged(all)
    }

    private fun publishQueue() {
        transport.broadcast(PartyMessage.Queue(queue.toList()).toJson().toByteArray())
        onQueueChanged(queue.toList())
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
    /** Como transmitir uma faixa minha quando o anfitrião pedir (o `sink` manda ao anfitrião). */
    private val launcher: AudioStreamLauncher? = null,
    private val onCatalog: (List<CatalogEntry>) -> Unit = {},
    private val onQueue: (List<QueueItem>) -> Unit = {},
    private val onRoomCode: (String) -> Unit = {},
    private val onNowPlaying: (NowPlaying?) -> Unit = {},
    private val onRoster: (List<RosterEntry>) -> Unit = {},
) {
    private val lock = Any()
    private val clock = ClockSync()
    private var nowOwner = ""
    private val roomCatalog = CatalogStore()
    private var sourceHandle: AutoCloseable? = null
    private var stream = -1
    private var trackKey: String? = null
    private var playing = false
    private var anchorPos = 0L
    private var anchorAtHost = 0L
    /** O áudio já está pronto, mas o começo marcado pelo anfitrião ainda não chegou: segura até lá. */
    private var holdingStart = false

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
                holdingStart = false
                audio.setPaused(true)
                trackKey?.let { onNowPlaying(NowPlaying(nowOwner, it, false)) }
            }
            is PartyMessage.Seek -> synchronized(lock) {
                anchorPos = m.positionMs; anchorAtHost = m.atHostMs
                holdingStart = false
                if (m.stream != stream) { stream = m.stream; audio.startStream(m.stream, m.positionMs) }
                audio.setPaused(!playing)
            }
            is PartyMessage.Catalog -> synchronized(lock) {
                roomCatalog.apply(m)
                onCatalog(roomCatalog.entries)
            }
            is PartyMessage.Queue -> onQueue(m.items)
            is PartyMessage.RoomCode -> onRoomCode(m.code)
            is PartyMessage.Roster -> onRoster(m.people)
            is PartyMessage.Source -> synchronized(lock) {
                sourceHandle?.close()
                sourceHandle = launcher?.launch(m.trackKey, m.startMs, m.stream)
            }
            PartyMessage.SourceStop -> synchronized(lock) { sourceHandle?.close(); sourceHandle = null }
            else -> Unit
        }
    }

    /** Oferece à sala as minhas faixas (só dados de catálogo, nunca o arquivo). */
    fun publishCatalog(entries: List<CatalogEntry>) {
        chunkCatalog(entries.map { it.copy(ownerId = selfId) }).forEach { send(it.toJson().toByteArray()) }
    }

    /** Pede ao anfitrião para pausar, retomar, mexer na barra ou pular (ele decide pela regra da sala). */
    fun control(action: ControlAction, positionMs: Long = 0L) {
        send(PartyMessage.Control(action, positionMs).toJson().toByteArray())
    }

    /** Pede uma faixa (minha ou de outra pessoa) para a fila da sala. */
    fun request(ownerId: String, trackKey: String) {
        send(PartyMessage.Request(ownerId, trackKey).toJson().toByteArray())
    }

    /** Onde o anfitrião está na faixa (o ritmo do meu envio, quando eu sou a origem, acompanha isto). */
    fun hostPositionMs(): Long = synchronized(lock) { expected() ?: 0L }

    /** Saí da sala ou caiu: para de transmitir. */
    fun close() {
        synchronized(lock) { sourceHandle?.close(); sourceHandle = null }
    }

    private fun onPlay(m: PartyMessage.Play) {
        synchronized(lock) {
            anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = true
            holdingStart = false
            if (m.stream != stream || m.trackKey != trackKey) {
                stream = m.stream; trackKey = m.trackKey
                audio.startStream(m.stream, m.positionMs)
            }
            nowOwner = m.ownerId
            audio.setPaused(false)
            onNowPlaying(NowPlaying(m.ownerId, m.trackKey, true))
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
            if (holdingStart) {
                if (clock.hostTime(now()) < anchorAtHost) return
                holdingStart = false
                audio.setPaused(false)
            }
            if (!playing || audio.state != AudioState.Playing) return
            val expected = expected() ?: return
            when (val action = correctDrift(audio.positionMs() - expected, expected)) {
                DriftAction.Keep -> audio.setSpeed(1f)
                is DriftAction.Rate -> audio.setSpeed(action.speed)
                is DriftAction.Seek -> {
                    com.boomlistener.core.common.DiagnosticLog.log("party", "controle: deriva grande, áudio=${audio.positionMs()} ms, esperado=$expected ms")
                    if (action.positionMs > audio.positionMs()) { audio.skipBefore(action.positionMs); audio.setSpeed(1f) }
                    else audio.setSpeed(1f - DRIFT_MAX_RATE) // adiantado demais: não dá para voltar, só esperar
                }
            }
        }
    }

    /** O motor de áudio começou a tocar (fim da pré-carga ou da recarga): pula o que o anfitrião já passou. */
    fun onAudioState(state: AudioState) {
        synchronized(lock) {
            if (state == AudioState.Playing && playing) {
                if (clock.hasEstimate && clock.hostTime(now()) < anchorAtHost) {
                    // pré-carga pronta antes da hora de começar: espera a hora, em vez de pular o começo
                    holdingStart = true
                    audio.setPaused(true)
                    com.boomlistener.core.common.DiagnosticLog.log("party", "controle: áudio pronto, segurando o começo por ${anchorAtHost - clock.hostTime(now())} ms")
                    return
                }
                val expected = expected()
                com.boomlistener.core.common.DiagnosticLog.log("party", "controle: o áudio começou; esperado=$expected ms, áudio na posição ${audio.positionMs()} ms")
                expected?.let { audio.skipBefore(it) }
            }
        }
    }
}
