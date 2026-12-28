// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

enum class AudioState { Idle, Buffering, Playing, Ended }

/** "Ainda não há hora de começar": o convidado segura o som até chegar a mensagem [PartyMessage.Start]. */
const val HOLD_AT = Long.MAX_VALUE

/** Folga entre "todos prontos" e a hora de começar, para a mensagem chegar a todos antes. */
const val GO_LEAD_MS = 400L

/** Capa maior que isso (JPEG, em bytes) não é aceita: o canal de dados tem limite por mensagem. */
const val MAX_COVER_BYTES = 60_000

/** Quanto o anfitrião espera pelos "prontos" antes de começar sem quem demorou. */
const val READY_TIMEOUT_MS = 6_000L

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

    /** TEMPORÁRIO (sai antes de qualquer release): retrato do motor de áudio para o registro de diagnóstico. */
    fun diagnose(): String = ""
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
    /** O "convidado de volta para casa" do próprio anfitrião (ouve pelo mesmo caminho), que também avisa quando está pronto. */
    private val localGuestId: String? = null,
    /** A capa de uma faixa minha foi pedida: o app lê e devolve por [onOwnCover]. */
    private val onNeedOwnCover: (trackKey: String) -> Unit = {},
    /** Chegou a capa de uma faixa de outra pessoa (o app guarda para o player). */
    private val onCover: (ownerId: String, trackKey: String, data: ByteArray) -> Unit = { _, _, _ -> },
    /** Chegou a foto de perfil de uma pessoa (de outra, nunca a minha). */
    private val onPhoto: (ownerId: String, data: ByteArray) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private var stream = 0
    private var trackKey: String? = null
    private var owner: String = selfId
    private var playing = false
    private var anchorPos = 0L
    private var anchorAt = 0L
    private var handle: AutoCloseable? = null

    /** Esperando os "prontos" de [expectedReady] para marcar a hora de começar. */
    private var starting = false
    private val readyFrom = mutableSetOf<String>()
    private var startDeadline = 0L

    private val present = mutableSetOf(selfId)
    private val catalogs = mutableMapOf<String, CatalogStore>()
    private val queue = mutableListOf<QueueItem>()
    private var roster: List<RosterEntry> = emptyList()
    private val skipVotes = SkipVotes()
    private var votesShown = 0

    /** Interruptor do anfitrião: todos controlam a sala (ver [controlDecision]). */
    @Volatile private var guestControl = false

    /** Capas da faixa que toca e das da fila (pequenas): [coverId] → bytes. Só essas ficam guardadas. */
    private val covers = mutableMapOf<String, ByteArray>()
    /** Foto de perfil de cada pessoa (JPEG pequeno), para repassar a quem entra depois. */
    private val photos = mutableMapOf<String, ByteArray>()
    private val coverAsked = mutableSetOf<String>()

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
    fun request(ownerId: String, key: String, position: Int = -1): Boolean = synchronized(lock) {
        // TEMPORÁRIO (sai antes de qualquer release): o que o anfitrião fez com um pedido de faixa (toca já ou vai para a fila).
        com.boomlistener.core.common.DiagnosticLog.log("party", "pedido: dono=$ownerId posição=$position tocandoAgora=${trackKey != null} fila=${queue.size} presente=${ownerId in present} noCatalogo=${catalogs[ownerId]?.entries?.any { it.trackKey == key }}")
        if (ownerId !in present || catalogs[ownerId]?.entries?.any { it.trackKey == key } != true) return@synchronized false
        if (trackKey == null) {
            playFromLocked(ownerId, key, 0)
        } else {
            // [position] >= 0 entra nessa posição (0 = a próxima); -1 no fim.
            if (position >= 0) queue.add(position.coerceAtMost(queue.size), QueueItem(ownerId, key)) else queue += QueueItem(ownerId, key)
            publishQueue()
        }
        true
    }

    /** A faixa acabou (quem toca avisa): passa para a próxima da fila, ou para. */
    fun onTrackEnded() {
        // TEMPORÁRIO (sai antes de qualquer release): quem mandou avançar, e onde a faixa estava (perto de 0 = fim falso).
        synchronized(lock) {
            com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: fim da faixa avisado pelo áudio fluxo=$stream pos=${expectedPositionMs(anchorPos, anchorAt, now(), playing)} fila=${queue.size}")
            advance()
        }
    }

    private fun hasPlayableNext(): Boolean = queue.any { next ->
        next.ownerId in present && catalogs[next.ownerId]?.entries?.any { it.trackKey == next.trackKey } == true
    }

    /** Pular por pedido (botão de próxima): sem outra música na fila não faz nada, como no player solo. */
    fun skip() {
        synchronized(lock) {
            com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: pedido de pular (botão) fila=${queue.size}")
            if (hasPlayableNext()) advance()
        }
    }

    /**
     * Toca a música que está [count] posições à frente na fila (1 = a próxima), de uma vez: as do meio saem da fila
     * sem começar a tocar, uma só faixa nova e uma só fila enviada. Antes era [count] pulos seguidos, cada um
     * começando uma faixa e reenviando a fila inteira (visto nos registros de 25/12/2026: ~130 pulos em 1 s).
     */
    fun jumpTo(count: Int) {
        synchronized(lock) {
            if (count < 1 || count > queue.size) return
            com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: salto de $count na fila=${queue.size}")
            repeat(count - 1) { queue.removeAt(0) }
            advance()
        }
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
        skipVotes.reset(); publishVotes()
        this.trackKey = key
        owner = ownerId
        beginStart(positionMs)
        restartStream(positionMs)
        sendPlay()
        maybeStart()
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
            val key = trackKey ?: return
            // Pulo para o fim exato (ou além) da faixa: não há áudio a mandar, e esperar o fluxo deixava a sala ~8 s
            // "carregando" até o fim por tempo (registros de 27/12/2026). Passa direto para a próxima da fila, ou para.
            val duration = catalogs[owner]?.entries?.firstOrNull { it.trackKey == key }?.durationMs ?: 0L
            if (duration > 0 && positionMs >= duration) { advance(); return }
            if (playing) beginStart(positionMs) else anchor(positionMs, false)
            restartStream(positionMs)
            transport.broadcast(PartyMessage.Seek(positionMs, anchorAt, stream).toJson().toByteArray())
            maybeStart()
        }
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    private fun stopLocked() {
        skipVotes.reset(); publishVotes()
        // Avisa a sala antes de fechar o fluxo: sem isto o convidado seguia com a última faixa "tocando" depois do fim
        // (visto nos registros de 27/12/2026: o anfitrião zerava e o convidado nunca recebia nada).
        if (trackKey != null) transport.broadcast(PartyMessage.Stop.toJson().toByteArray())
        starting = false
        handle?.close(); handle = null
        trackKey = null; playing = false
        onNowPlaying(null)
        wantCovers()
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

    /** Liga ou desliga o controle de todos e avisa a sala. */
    fun setGuestControl(on: Boolean) {
        synchronized(lock) {
            if (on == guestControl) return
            guestControl = on
            transport.broadcast(PartyMessage.Settings(on).toJson().toByteArray())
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
            for ((id, data) in covers) {
                if (data.isEmpty()) continue
                val (who, key) = id.split('\u0000', limit = 2)
                transport.sendTo(guest, PartyMessage.Cover(who, key, data).toJson().toByteArray())
            }
            for ((who, data) in photos) transport.sendTo(guest, PartyMessage.Photo(who, data).toJson().toByteArray())
            if (roster.isNotEmpty()) transport.sendTo(guest, PartyMessage.Roster(roster).toJson().toByteArray())
            if (guestControl) transport.sendTo(guest, PartyMessage.Settings(true).toJson().toByteArray())
            if (trackKey == null) return
            // um convidado novo precisa do fluxo desde a posição de agora; os outros refazem a pré-carga
            val pos = expectedPositionMs(anchorPos, anchorAt, now(), playing)
            if (playing) beginStart(pos) else anchor(pos, false)
            restartStream(pos)
            sendPlay()
            if (!playing) transport.broadcast(PartyMessage.Pause(pos, anchorAt).toJson().toByteArray())
            maybeStart()
        }
    }

    /** O convidado saiu: some o catálogo dele e as faixas dele da fila; se era ele que transmitia, passa para a próxima. */
    fun onGuestLeft(guest: String) {
        synchronized(lock) {
            if (!present.remove(guest)) return
            catalogs.remove(guest)
            photos.remove(guest)
            queue.removeAll { it.ownerId == guest }
            skipVotes.remove(guest); publishVotes()
            readyFrom.remove(guest)
            publishCatalog()
            if (trackKey != null && owner == guest) { handle = null; advance() } else publishQueue()
            maybeStart() // quem saiu não é mais esperado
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
            is PartyMessage.Request -> synchronized(lock) {
                // Pedir "numa posição" é mexer na ordem: segue a regra do MOVE; sem permissão, entra no fim.
                val canPlace = guest in present && controlDecision(ControlAction.MOVE, present.size, guestControl) == ControlDecision.Do
                request(message.ownerId, message.trackKey, if (canPlace) message.position else -1)
            }
            is PartyMessage.WantCovers -> wantBrowseCovers(guest, message.items)
            is PartyMessage.Photo -> storePhoto(guest, message.data)
            is PartyMessage.Cover -> storeCover(guest, message.trackKey, message.data) // o dono vem da conexão, nunca do que ele escreve
            is PartyMessage.MoveQueued -> synchronized(lock) {
                if (guest in present && controlDecision(ControlAction.MOVE, present.size, guestControl) == ControlDecision.Do) moveQueued(message.from, message.to)
            }
            is PartyMessage.RemoveQueued -> synchronized(lock) {
                if (guest in present && controlDecision(ControlAction.REMOVE, present.size, guestControl) == ControlDecision.Do) removeQueued(message.index)
            }
            is PartyMessage.Control -> onControl(guest, message)
            is PartyMessage.Ready -> synchronized(lock) {
                if (starting && message.stream == stream) { readyFrom += guest; maybeStart() }
            }
            else -> Unit
        }
    }

    /** Pedido de controle de um convidado: vale pela regra de [controlDecision] (2 pessoas: tudo; 3+: só pular, por maioria). */
    private fun onControl(guest: String, m: PartyMessage.Control) {
        synchronized(lock) {
            if (guest !in present || trackKey == null) return
            when (controlDecision(m.action, present.size, guestControl)) {
                ControlDecision.Reject -> Unit
                ControlDecision.Do -> when (m.action) {
                    ControlAction.PAUSE -> pause(positionMs())
                    ControlAction.RESUME -> resume(positionMs())
                    ControlAction.SEEK -> seek(m.positionMs.coerceAtLeast(0L))
                    ControlAction.SKIP -> if (hasPlayableNext()) {
                        com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: convidado $guest pediu pular fila=${queue.size}")
                        advance()
                    }
                    ControlAction.JUMP -> jumpTo(m.positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
                    ControlAction.MOVE, ControlAction.REMOVE -> Unit // a fila vem em MoveQueued e RemoveQueued
                }
                ControlDecision.Vote -> if (skipVotes.add(guest) >= skipVotesNeeded(present.size)) { com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: votação de pular fechou"); advance() } else publishVotes()
            }
        }
    }

    /** Avisa a sala quando o número de votos para pular muda (o convidado mostra "1/2"). */
    private fun publishVotes() {
        val count = skipVotes.count
        if (count == votesShown) return
        votesShown = count
        transport.broadcast(PartyMessage.SkipVotes(count, if (count == 0) 0 else skipVotesNeeded(present.size)).toJson().toByteArray())
    }

    /** Muda a ordem da fila: a música na posição [from] (sem contar a que toca) vai para [to]. */
    fun moveQueued(from: Int, to: Int) {
        synchronized(lock) {
            if (from !in queue.indices || to !in queue.indices || from == to) return
            queue.add(to, queue.removeAt(from))
            publishQueue()
        }
    }

    /** Remove da fila a música na posição [index] (sem contar a que toca). */
    fun removeQueued(index: Int) {
        synchronized(lock) {
            if (index !in queue.indices) return
            com.boomlistener.core.common.DiagnosticLog.log("party", "fila: removeQueued($index) restam=${queue.size - 1}")
            queue.removeAt(index)
            publishQueue()
        }
    }

    /** Áudio da origem (o dono convidado) vai para todos, inclusive de volta a ele, que também ouve pelo mesmo caminho. */
    private fun relay(guest: String, data: ByteArray) {
        val ok = synchronized(lock) {
            trackKey != null && owner == guest && data.size > 4 && java.nio.ByteBuffer.wrap(data).getInt(1) == stream
        }
        // TEMPORÁRIO (sai antes de qualquer release): o aviso de fim passando (ou não) pelo anfitrião.
        if (data[0] == AUDIO_END) com.boomlistener.core.common.DiagnosticLog.log("party", "repasse: fim do fluxo ${java.nio.ByteBuffer.wrap(data).getInt(1)} de $guest, repassado=$ok (fluxo atual=$stream)")
        if (ok) transport.broadcast(data)
    }

    // ---- internos (chamar com o lock) ----

    private fun anchor(pos: Long, isPlaying: Boolean) {
        starting = false
        anchorPos = pos; anchorAt = now(); playing = isPlaying
    }

    /**
     * Faixa nova ou recomeço do fluxo: a faixa fica parada em [pos] ([HOLD_AT]) até todos avisarem que o áudio
     * está pronto; aí [maybeStart] marca a hora. Sem isso o começo passaria enquanto o áudio ainda carrega.
     */
    private fun beginStart(pos: Long) {
        anchorPos = pos; anchorAt = HOLD_AT; playing = true
        starting = true; readyFrom.clear(); startDeadline = now() + READY_TIMEOUT_MS
    }

    private fun expectedReady(): Set<String> = (present - selfId) + listOfNotNull(localGuestId)

    private fun maybeStart() {
        if (!starting) return
        if (!readyFrom.containsAll(expectedReady()) && now() < startDeadline) return
        starting = false
        anchorAt = now() + GO_LEAD_MS
        com.boomlistener.core.common.DiagnosticLog.log("party", "âncora: anfitrião manda Start fluxo=$stream pos=$anchorPos prontos=${readyFrom.size}/${expectedReady().size}")
        transport.broadcast(PartyMessage.Start(anchorPos, anchorAt, stream).toJson().toByteArray())
    }

    /** Chame de tempos em tempos: acaba a espera pelos "prontos" quando o limite passa. */
    fun tick() {
        synchronized(lock) { maybeStart() }
    }

    /**
     * Rede de segurança (27/12/2026, registros: o aviso de fim da faixa não chegou, o áudio ficou "carregando" nos
     * últimos décimos de segundo e a sala nunca passou adiante): se a hora da sala já passou do fim declarado da faixa
     * e o áudio daqui está esperando mais quadros, dá a faixa por acabada. Não conserta por que o fim se perdeu.
     */
    fun endIfStuck(audioWaiting: Boolean) {
        synchronized(lock) {
            val key = trackKey ?: return
            if (!audioWaiting || !playing || starting) return
            val duration = catalogs[owner]?.entries?.firstOrNull { it.trackKey == key }?.durationMs ?: return
            if (duration <= 0) return
            val position = expectedPositionMs(anchorPos, anchorAt, now(), playing)
            if (position < duration + STUCK_END_GRACE_MS) return
            com.boomlistener.core.common.DiagnosticLog.log("party", "avançar: fim por tempo (o aviso de fim não chegou) fluxo=$stream pos=$position duração=$duration fila=${queue.size}")
            advance()
        }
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
        wantCovers()
    }

    private fun publishCatalog() {
        val all = catalogs.values.flatMap { it.entries }
        chunkCatalog(all).forEach { transport.broadcast(it.toJson().toByteArray()) }
        onCatalogChanged(all)
    }

    private fun publishQueue() {
        transport.broadcast(PartyMessage.Queue(queue.toList()).toJson().toByteArray())
        onQueueChanged(queue.toList())
        wantCovers()
    }

    /** Capas de músicas que alguém está olhando em "Explorar bibliotecas" (as mais recentes pedidas; as da fila têm prioridade). */
    private val browseWanted = LinkedHashSet<Pair<String, String>>()

    /**
     * [from] (um convidado, ou o próprio anfitrião) olha as músicas [items] de outras bibliotecas: as capas que o
     * anfitrião já tem vão direto a quem pediu; as que faltam são pedidas aos donos pelo mesmo caminho das da fila,
     * e a resposta é repassada a todos.
     */
    fun wantBrowseCovers(from: String, items: List<QueueItem>) {
        synchronized(lock) {
            if (from != selfId && from !in present) return
            for (item in items.take(MAX_BROWSE_COVERS)) {
                val who = item.ownerId
                if (who != selfId && who !in present) continue
                val have = covers[coverId(who, item.trackKey)]
                if (have != null) {
                    if (have.isNotEmpty()) {
                        if (from == selfId) { if (who != selfId) onCover(who, item.trackKey, have) }
                        else transport.sendTo(from, PartyMessage.Cover(who, item.trackKey, have).toJson().toByteArray())
                    }
                    continue
                }
                val pair = who to item.trackKey
                browseWanted.remove(pair); browseWanted.add(pair)
                while (browseWanted.size > MAX_BROWSE_COVERS) browseWanted.remove(browseWanted.first())
            }
            wantCovers()
        }
    }

    private fun coverId(ownerId: String, key: String) = "$ownerId\u0000$key"

    /** Pede aos donos as capas que faltam (faixa atual e fila) e esquece as de faixas que saíram. */
    private fun wantCovers() {
        val wanted = buildList {
            trackKey?.let { add(owner to it) }
            queue.forEach { add(it.ownerId to it.trackKey) }
            addAll(browseWanted)
        }.distinct()
        val ids = wanted.map { coverId(it.first, it.second) }.toSet()
        covers.keys.retainAll(ids)
        coverAsked.retainAll(ids)
        // A fila toda tem capa, mas aos poucos (no máximo COVER_IN_FLIGHT pedidos sem resposta, na ordem da fila): um Mix
        // com centenas de músicas pedia tudo de uma vez e entupia o canal. Cada capa que chega pede as seguintes.
        var inFlight = coverAsked.count { it !in covers }
        for ((who, key) in wanted) {
            val id = coverId(who, key)
            if (id in covers || id in coverAsked) continue
            if (inFlight >= COVER_IN_FLIGHT) break
            coverAsked.add(id); inFlight++
            if (who == selfId) onNeedOwnCover(key)
            else transport.sendTo(who, PartyMessage.NeedCover(key).toJson().toByteArray())
        }
    }

    /** O app leu a capa de uma faixa minha: guarda e manda a todos. */
    fun onOwnCover(key: String, data: ByteArray) = storeCover(selfId, key, data)

    /** A foto de perfil do anfitrião (a dele vai a todos como a dos outros). */
    fun setOwnPhoto(data: ByteArray) = storePhoto(selfId, data)

    private fun storePhoto(ownerId: String, data: ByteArray) {
        synchronized(lock) {
            if (ownerId != selfId && ownerId !in present) return
            if (data.isEmpty() || data.size > MAX_PHOTO_BYTES) return
            photos[ownerId] = data
            transport.broadcast(PartyMessage.Photo(ownerId, data).toJson().toByteArray())
            if (ownerId != selfId) onPhoto(ownerId, data)
        }
    }

    private fun storeCover(ownerId: String, key: String, data: ByteArray) {
        synchronized(lock) {
            val id = coverId(ownerId, key)
            if (id !in coverAsked || data.size > MAX_COVER_BYTES) return // ninguém pediu essa, ou grande demais
            covers[id] = data
            if (data.isEmpty()) { wantCovers(); return } // "esta música não tem capa": resposta, mas nada a mostrar; pede as seguintes
            transport.broadcast(PartyMessage.Cover(ownerId, key, data).toJson().toByteArray())
            if (ownerId != selfId) onCover(ownerId, key, data)
            wantCovers() // uma resposta liberou vaga: pede as próximas capas da fila
        }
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
    /** O anfitrião mudou se todos controlam a sala. */
    private val onSettings: (guestControl: Boolean) -> Unit = {},
    /** Votos para pular a faixa: [count] de [needed] (0 = nenhuma votação). */
    private val onSkipVotes: (count: Int, needed: Int) -> Unit = { _, _ -> },
    /** Segurando o começo (áudio pronto, esperando a hora marcada ou os outros): a barra do player fica parada. */
    private val onHolding: (Boolean) -> Unit = {},
    /** O anfitrião pediu a capa de uma faixa minha: o app lê e devolve por [sendCover]. */
    private val onNeedCover: (trackKey: String) -> Unit = {},
    /** Chegou a capa de uma faixa de outra pessoa. */
    private val onCover: (ownerId: String, trackKey: String, data: ByteArray) -> Unit = { _, _, _ -> },
    /** Chegou a foto de perfil de uma pessoa (de outra, nunca a minha). */
    private val onPhoto: (ownerId: String, data: ByteArray) -> Unit = { _, _ -> },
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
        set(value) { if (field != value) { field = value; onHolding(value) } }

    /** Pausei só para mim: a sala segue, e ao voltar eu pulo para onde ela está. */
    private var localPaused = false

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
            is PartyMessage.Start -> synchronized(lock) {
                com.boomlistener.core.common.DiagnosticLog.log("party", "âncora: Start fluxo=${m.stream} (meu=$stream) pos=${m.positionMs} hora=${m.atHostMs}")
                if (m.stream == stream) { anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = true }
            }
            is PartyMessage.Pause -> synchronized(lock) {
                anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = false
                holdingStart = false
                audio.setPaused(true)
                trackKey?.let { onNowPlaying(NowPlaying(nowOwner, it, false)) }
            }
            is PartyMessage.Seek -> synchronized(lock) {
                com.boomlistener.core.common.DiagnosticLog.log("party", "âncora: Seek fluxo=${m.stream} (meu=$stream) pos=${m.positionMs} hora=${if (m.atHostMs == HOLD_AT) "SEGURA" else m.atHostMs.toString()}")
                anchorPos = m.positionMs; anchorAtHost = m.atHostMs
                holdingStart = false
                if (m.stream != stream) { stream = m.stream; audio.startStream(m.stream, m.positionMs) }
                audio.setPaused(!playing || localPaused)
            }
            is PartyMessage.Catalog -> synchronized(lock) {
                roomCatalog.apply(m)
                onCatalog(roomCatalog.entries)
            }
            is PartyMessage.Queue -> onQueue(m.items)
            is PartyMessage.NeedCover -> onNeedCover(m.trackKey)
            is PartyMessage.Cover -> if (m.ownerId != selfId) onCover(m.ownerId, m.trackKey, m.data)
            is PartyMessage.Photo -> if (m.ownerId != selfId) onPhoto(m.ownerId, m.data)
            is PartyMessage.RoomCode -> onRoomCode(m.code)
            is PartyMessage.Roster -> onRoster(m.people)
            is PartyMessage.Settings -> onSettings(m.guestControl)
            is PartyMessage.SkipVotes -> onSkipVotes(m.count, m.needed)
            is PartyMessage.Source -> synchronized(lock) {
                sourceHandle?.close()
                sourceHandle = launcher?.launch(m.trackKey, m.startMs, m.stream)
            }
            PartyMessage.SourceStop -> synchronized(lock) { sourceHandle?.close(); sourceHandle = null }
            PartyMessage.Stop -> synchronized(lock) {
                // A fila acabou: nada toca. Zera a faixa e o fluxo (o próximo Play começa um fluxo novo) e segura o som.
                trackKey = null; stream = -1; playing = false; holdingStart = false
                audio.setPaused(true)
                onNowPlaying(null)
            }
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

    /** Devolve ao anfitrião a capa de uma faixa minha. */
    /** Manda minha foto de perfil ao anfitrião (que a repassa a todos). */
    fun sendPhoto(data: ByteArray) {
        if (data.isEmpty() || data.size > MAX_PHOTO_BYTES) return
        send(PartyMessage.Photo(selfId, data).toJson().toByteArray())
    }

    /** Pede ao anfitrião as capas das faixas [items] (de outras bibliotecas) que estou olhando. */
    fun wantCovers(items: List<QueueItem>) {
        if (items.isEmpty()) return
        send(PartyMessage.WantCovers(items.take(MAX_BROWSE_COVERS)).toJson().toByteArray())
    }

    fun sendCover(key: String, data: ByteArray) {
        send(PartyMessage.Cover(selfId, key, data).toJson().toByteArray())
    }

    /** Pede ao anfitrião para mudar a ordem da fila (ele decide pela regra da sala). */
    /** Pede para tocar a música [count] posições à frente na fila (só vale para quem pode controlar a sala). */
    fun jump(count: Int) = control(ControlAction.JUMP, count.toLong())

    fun removeQueued(index: Int) {
        send(PartyMessage.RemoveQueued(index).toJson().toByteArray())
    }

    fun moveQueued(from: Int, to: Int) {
        send(PartyMessage.MoveQueued(from, to).toJson().toByteArray())
    }

    /** Pede uma faixa (minha ou de outra pessoa) para a fila da sala. */
    fun request(ownerId: String, trackKey: String, position: Int = -1) {
        send(PartyMessage.Request(ownerId, trackKey, position).toJson().toByteArray())
    }

    /** Onde o anfitrião está na faixa (o ritmo do meu envio, quando eu sou a origem, acompanha isto). */
    fun hostPositionMs(): Long = synchronized(lock) { expected() ?: 0L }

    /** Pausa só para esta pessoa (a sala não é afetada). */
    fun pauseLocal() {
        synchronized(lock) { localPaused = true; audio.setPaused(true) }
    }

    /** Volta a ouvir na posição em que a sala está agora, não onde parei. */
    fun resumeLocal() {
        synchronized(lock) {
            localPaused = false
            if (!playing || holdingStart) return // o começo marcado solta o som (tick)
            audio.setPaused(false)
            expected()?.let { if (it > audio.positionMs()) audio.skipBefore(it) }
            audio.setSpeed(1f)
        }
    }

    val isLocallyPaused: Boolean get() = synchronized(lock) { localPaused }

    /** A conexão caiu e vou tentar voltar: para de transmitir e segura o áudio até o anfitrião mandar de novo. */
    fun dropped() {
        synchronized(lock) { sourceHandle?.close(); sourceHandle = null; holdingStart = false; audio.setPaused(true) }
    }

    /** Saí da sala ou caiu: para de transmitir. */
    fun close() {
        synchronized(lock) { sourceHandle?.close(); sourceHandle = null }
    }

    private fun onPlay(m: PartyMessage.Play) {
        synchronized(lock) {
            anchorPos = m.positionMs; anchorAtHost = m.atHostMs; playing = true
            holdingStart = false
            com.boomlistener.core.common.DiagnosticLog.log("party", "âncora: Play fluxo=${m.stream} pos=${m.positionMs} hora=${if (m.atHostMs == HOLD_AT) "SEGURA" else m.atHostMs.toString()}")
            if (m.stream != stream || m.trackKey != trackKey) {
                stream = m.stream; trackKey = m.trackKey
                audio.startStream(m.stream, m.positionMs)
            }
            nowOwner = m.ownerId
            audio.setPaused(localPaused)
            onNowPlaying(NowPlaying(m.ownerId, m.trackKey, true))
        }
    }

    /** Onde o anfitrião deve estar agora, ou `null` sem relógio comum ou sem nada tocando. */
    private fun expected(): Long? {
        if (!clock.hasEstimate || stream < 0) return null
        return expectedPositionMs(anchorPos, anchorAtHost, clock.hostTime(now()), playing)
    }

    /** Alinha com o anfitrião: velocidade para diferença pequena, salto para grande. */
    private var lastTickReason = ""

    /** TEMPORÁRIO (sai antes de qualquer release): registra por que o ajuste de sincronia não agiu, só quando o motivo muda. */
    private fun tickReason(reason: String) {
        if (reason == lastTickReason) return
        lastTickReason = reason
        com.boomlistener.core.common.DiagnosticLog.log(
            "party",
            "controle: tick $reason; fluxo=$stream segurando=$holdingStart tocando=$playing pausadoAqui=$localPaused " +
                "relogio=${clock.hasEstimate} horaMarcada=$anchorAtHost horaAgora=${clock.hostTime(now())} | ${audio.diagnose()}",
        )
    }

    fun tick() {
        synchronized(lock) {
            if (holdingStart) {
                if (clock.hostTime(now()) < anchorAtHost) { tickReason("espera a hora marcada"); return }
                holdingStart = false
                audio.setPaused(localPaused)
                tickReason("soltou o começo")
            }
            if (!playing || localPaused || audio.state != AudioState.Playing) {
                tickReason("parado: tocando=$playing pausadoAqui=$localPaused audio=${audio.state}")
                return
            }
            val expected = expected() ?: run { tickReason("sem relógio comum"); return }
            tickReason("ajustando")
            when (val action = correctDrift(audio.positionMs() - expected, expected)) {
                DriftAction.Keep -> audio.setSpeed(1f)
                is DriftAction.Rate -> audio.setSpeed(action.speed)
                is DriftAction.Seek -> {
                    com.boomlistener.core.common.DiagnosticLog.log("party", "controle: deriva grande, áudio=${audio.positionMs()} ms, esperado=$expected ms | ${audio.diagnose()}")
                    if (action.positionMs > audio.positionMs()) { audio.skipBefore(action.positionMs); audio.setSpeed(1f) }
                    else audio.setSpeed(1f - DRIFT_MAX_RATE) // adiantado demais: não dá para voltar, só esperar
                }
            }
        }
    }

    /** O motor de áudio começou a tocar (fim da pré-carga ou da recarga): pula o que o anfitrião já passou. */
    fun onAudioState(state: AudioState) {
        // O "pronto" é enviado fora do trava: no anfitrião ele volta direto para o controlador dele, que também
        // trava para falar com este (travas em ordem trocada travariam os dois).
        var readyStream: Int? = null
        synchronized(lock) {
            if (state == AudioState.Playing && playing) {
                val held = anchorAtHost == HOLD_AT
                if (held || (clock.hasEstimate && clock.hostTime(now()) < anchorAtHost)) {
                    // pré-carga pronta antes da hora de começar: espera a hora, em vez de pular o começo
                    holdingStart = true
                    audio.setPaused(true)
                    if (held) readyStream = stream
                    com.boomlistener.core.common.DiagnosticLog.log("party", if (held) "controle: áudio pronto, avisei o anfitrião" else "controle: áudio pronto, segurando o começo por ${anchorAtHost - clock.hostTime(now())} ms")
                } else {
                    val expected = expected()
                    com.boomlistener.core.common.DiagnosticLog.log("party", "controle: o áudio começou; esperado=$expected ms, áudio na posição ${audio.positionMs()} ms")
                    expected?.let { audio.skipBefore(it) }
                }
            }
        }
        readyStream?.let { send(PartyMessage.Ready(it).toJson().toByteArray()) }
    }
}

/** Quanto a hora da sala pode passar do fim declarado da faixa, com o áudio esperando quadros, antes de dá-la por acabada. */
const val STUCK_END_GRACE_MS = 1_500L

/** Quantas capas podem estar pedidas e ainda sem resposta ao mesmo tempo. */
const val COVER_IN_FLIGHT = 12

/** Quantas capas de "Explorar bibliotecas" o anfitrião segura de uma vez. */
const val MAX_BROWSE_COVERS = 60

/** Foto de perfil maior que isto não vai à sala (o cartão é de 128 px, uns poucos KB). */
const val MAX_PHOTO_BYTES = 40_000
