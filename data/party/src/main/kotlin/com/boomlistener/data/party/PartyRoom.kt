// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Alguém na sala, do ponto de vista do anfitrião. */
data class RoomPerson(val id: String, val name: String, val connected: Boolean)

/** Pedido de entrada esperando o anfitrião decidir. */
data class RoomRequest(val id: String, val name: String)

/** Quanto esperar entre avisar "você foi removido" e fechar a conexão, para o aviso chegar. */
private const val KICK_GRACE_MS = 300L

/** Tentativas de voltar à sala depois de uma queda. */
const val MAX_RECONNECTS = 5

/** Quanto cada tentativa de voltar procura a sala (curto: se o anfitrião sumiu, não adianta esperar um minuto). */
const val RECONNECT_FIND_ROOM_MS = 15_000L

/** Espera antes da tentativa [attempt] (1, 2, 4, 6, 8 s). */
internal fun reconnectDelayMs(attempt: Int): Long = when (attempt) { 1 -> 1_000L; 2 -> 2_000L; 3 -> 4_000L; else -> 2_000L * (attempt - 1) }

enum class RoomFailure {
    /** Nenhuma sala com esse código respondeu. */
    NotFound,

    /** O anfitrião recusou, ou a sala está cheia. */
    Denied,

    /** Achou a sala mas a conexão direta não abriu. */
    NoConnection,

    /** Caiu depois de entrar e não conseguiu voltar. */
    Dropped,

    /** O anfitrião removeu a pessoa da sala. */
    Removed,

    /** O código digitado não tem 6 símbolos válidos. */
    BadCode,
}

sealed interface RoomState {
    data object Idle : RoomState

    /**
     * Anfitrião. [suggestNewCode] fica ligado depois de remover alguém e some ao
     * redefinir o código: a tela recomenda a troca (quem foi removido volta com
     * o mesmo código).
     */
    data class Hosting(
        val code: String,
        val people: List<RoomPerson> = emptyList(),
        val requests: List<RoomRequest> = emptyList(),
        val autoAccept: Boolean = true,
        val suggestNewCode: Boolean = false,
    ) : RoomState

    /** Procurando a sala e conectando. */
    data class Joining(val code: String) : RoomState

    data class InRoom(val code: String) : RoomState

    /** A conexão caiu e o app tenta voltar à mesma sala sozinho ([attempt] de [max]). */
    data class Reconnecting(val code: String, val attempt: Int, val max: Int = MAX_RECONNECTS) : RoomState

    data class Failed(val reason: RoomFailure) : RoomState
}

/**
 * Uma sala de ouvir junto, vista pelo app: cria ou entra, mantém a lista de
 * gente e dos pedidos de entrada, remove alguém e redefine o código. Só a
 * conexão: o que toca e a fila ficam nos controladores (`PartyControllers`).
 *
 * Os retornos de chamada vêm de threads de rede; o estado é um fluxo seguro.
 * Nada conecta antes de [create] ou [join]; [leave] desfaz tudo.
 */
class PartyRoom(
    private val scope: CoroutineScope,
    private val peers: PartyPeerFactory,
    /** Abre o ponto de encontro: (código sem hífen, "host" ou "guest", onde entregar) → canal. */
    private val signaling: (code: String, role: String, onSignal: (SignalMessage) -> Unit) -> SignalChannel,
    private val newCode: () -> String = { generateRoomCode() },
    /** Mensagens do protocolo (depois de conectado). */
    private val onHostMessage: (guest: String, data: ByteArray) -> Unit = { _, _ -> },
    private val onGuestMessage: (data: ByteArray) -> Unit = {},
    private val onHostGuestConnected: (guest: String) -> Unit = {},
    private val onHostGuestLeft: (guest: String) -> Unit = {},
    private val onGuestConnected: () -> Unit = {},
    /** O convidado deixou de estar na sala (caiu, falhou ou foi recusado). */
    private val onGuestEnded: () -> Unit = {},
    /** A conexão do convidado caiu e o app vai tentar voltar sozinho. */
    private val onGuestDropped: () -> Unit = {},
) {
    private val _state = MutableStateFlow<RoomState>(RoomState.Idle)
    val state: StateFlow<RoomState> = _state.asStateFlow()

    private val lock = Any()
    private var host: HostSession? = null
    private var guest: GuestSession? = null
    private var hostCode = "" // sem hífen

    private class GuestInfo(val raw: String, val name: String, val id: String)
    private var guestInfo: GuestInfo? = null
    private var guestEpoch = 0
    private var reconnectAttempt = 0

    /** A sessão do anfitrião, para os controladores mandarem e receberem. */
    val hostSession: HostSession? get() = synchronized(lock) { host }
    val guestSession: GuestSession? get() = synchronized(lock) { guest }

    /** Cria a sala (ou recria, se já havia uma) e devolve o código na forma de tela. */
    fun create(autoAccept: Boolean = true): String {
        leave()
        val raw = normalizeRoomCode(newCode()) ?: error("código inválido")
        hostCode = raw
        val session = HostSession(scope, peers, { cb -> signaling(raw, "host", cb) }, HostEvents())
        session.setAutoAccept(autoAccept)
        synchronized(lock) { host = session }
        _state.value = RoomState.Hosting(formatRoomCode(raw), autoAccept = autoAccept)
        session.start()
        return formatRoomCode(raw)
    }

    /** Entra numa sala pelo código que a pessoa digitou ou colou. */
    fun join(input: String, name: String, id: String = randomGuestId(java.security.SecureRandom())) {
        leave()
        val raw = normalizeRoomCode(input)
        if (raw == null) { _state.value = RoomState.Failed(RoomFailure.BadCode); return }
        _state.value = RoomState.Joining(formatRoomCode(raw))
        synchronized(lock) { guestInfo = GuestInfo(raw, name, id); reconnectAttempt = 0 }
        com.boomlistener.core.common.DiagnosticLog.log("party", "room.join: código ok, criando sessão")
        startGuestSession(GUEST_FIND_ROOM_MS)
    }

    /** Abre uma sessão de convidado (a primeira ou uma reconexão: mesma pessoa, mesmo id). */
    private fun startGuestSession(findRoomMs: Long) {
        val (info, epoch) = synchronized(lock) { (guestInfo ?: return) to ++guestEpoch }
        val session = GuestSession(scope, peers, { cb -> signaling(info.raw, "guest", cb) }, GuestEvents(info.raw, epoch), id = info.id, name = info.name, findRoomMs = findRoomMs)
        synchronized(lock) { guest = session }
        com.boomlistener.core.common.DiagnosticLog.log("party", "room.join: antes de session.start")
        session.start()
        com.boomlistener.core.common.DiagnosticLog.log("party", "room.join: depois de session.start")
    }

    /** A conexão caiu (ou uma tentativa de voltar falhou): tenta de novo, até [MAX_RECONNECTS] vezes. */
    private fun reconnectOrGiveUp() {
        val (info, attempt) = synchronized(lock) {
            val info = guestInfo ?: return
            guestEpoch++ // o que a sessão velha ainda disser não vale mais
            val old = guest; guest = null
            old?.stop()
            info to ++reconnectAttempt
        }
        if (attempt > MAX_RECONNECTS) {
            _state.value = RoomState.Failed(RoomFailure.Dropped)
            onGuestEnded()
            return
        }
        if (attempt == 1) onGuestDropped()
        _state.value = RoomState.Reconnecting(formatRoomCode(info.raw), attempt)
        scope.launch {
            delay(reconnectDelayMs(attempt))
            val still = synchronized(lock) { guestInfo === info && guest == null } && _state.value is RoomState.Reconnecting
            if (still) startGuestSession(RECONNECT_FIND_ROOM_MS)
        }
    }

    fun approve(id: String) { host?.approve(id) }

    fun deny(id: String) {
        host?.deny(id)
        removeRequest(id)
    }

    fun setAutoAccept(on: Boolean) {
        host?.setAutoAccept(on)
        updateHosting { it.copy(autoAccept = on, requests = if (on) emptyList() else it.requests) }
    }

    /** Tira [id] da sala. Quem já está dentro continua; a tela recomenda [resetCode]. */
    fun kick(id: String) {
        val session = host
        // O aviso vai antes de fechar a conexão: quem é removido não tenta voltar sozinho.
        val warned = session?.sendTo(id, PartyMessage.Kicked.toJson().toByteArray()) ?: false
        if (warned) scope.launch { delay(KICK_GRACE_MS); session?.kick(id) } else session?.kick(id)
        updateHosting { it.copy(people = it.people.filterNot { p -> p.id == id }, suggestNewCode = true) }
    }

    /** Código novo: só quem o conhece entra; quem já está dentro fica e recebe o novo. */
    fun resetCode(): String? {
        val session = host ?: return null
        val raw = normalizeRoomCode(newCode()) ?: return null
        hostCode = raw
        session.rekey { cb -> signaling(raw, "host", cb) }
        updateHosting { it.copy(code = formatRoomCode(raw), suggestNewCode = false, requests = emptyList()) }
        return formatRoomCode(raw)
    }

    /** Quem está dentro soube do código novo (o anfitrião redefiniu). */
    fun updateCode(code: String) {
        val raw = normalizeRoomCode(code) ?: return
        _state.update { if (it is RoomState.InRoom) RoomState.InRoom(formatRoomCode(raw)) else it }
    }

    fun leave() {
        val (h, g) = synchronized(lock) { (host to guest).also { host = null; guest = null; guestInfo = null; guestEpoch++ } }
        h?.stop()
        g?.stop()
        _state.value = RoomState.Idle
    }

    private fun updateHosting(change: (RoomState.Hosting) -> RoomState.Hosting) {
        _state.update { if (it is RoomState.Hosting) change(it) else it }
    }

    private fun removeRequest(id: String) = updateHosting { it.copy(requests = it.requests.filterNot { r -> r.id == id }) }

    private inner class HostEvents : HostListener {
        override fun onJoinRequest(guest: String, name: String) =
            updateHosting { if (it.requests.any { r -> r.id == guest }) it else it.copy(requests = it.requests + RoomRequest(guest, name)) }

        override fun onJoinExpired(guest: String) = removeRequest(guest)

        override fun onJoinAdmitted(guest: String, name: String) {
            removeRequest(guest)
            updateHosting { it.copy(people = it.people.filterNot { p -> p.id == guest } + RoomPerson(guest, name, connected = false)) }
        }

        override fun onGuestConnected(guest: String) {
            updateHosting { it.copy(people = it.people.map { p -> if (p.id == guest) p.copy(connected = true) else p }) }
            onHostGuestConnected(guest)
        }

        override fun onGuestMessage(guest: String, data: ByteArray) = onHostMessage(guest, data)

        override fun onGuestLeft(guest: String) {
            updateHosting { it.copy(people = it.people.filterNot { p -> p.id == guest }) }
            onHostGuestLeft(guest)
        }

        override fun onGuestFailed(guest: String) {
            updateHosting { it.copy(people = it.people.filterNot { p -> p.id == guest }) }
        }
    }

    private inner class GuestEvents(private val raw: String, private val epoch: Int) : GuestListener {
        private fun current() = synchronized(lock) { epoch == guestEpoch }

        override fun onConnected() {
            if (!current()) return
            synchronized(lock) { reconnectAttempt = 0 }
            _state.value = RoomState.InRoom(formatRoomCode(raw))
            onGuestConnected()
        }

        override fun onMessage(data: ByteArray) {
            if (!current()) return
            if (!isAudioPacket(data) && parsePartyMessage(String(data, Charsets.UTF_8)) == PartyMessage.Kicked) {
                removed()
                return
            }
            onGuestMessage(data)
        }

        /** Caiu depois de estar na sala: tenta voltar. */
        override fun onDisconnected() { if (current()) reconnectOrGiveUp() }

        override fun onFailed(roomNotFound: Boolean) {
            if (!current()) return
            if (_state.value is RoomState.Reconnecting) { reconnectOrGiveUp(); return }
            _state.value = RoomState.Failed(if (roomNotFound) RoomFailure.NotFound else RoomFailure.NoConnection)
            onGuestEnded()
        }

        override fun onDenied() {
            if (!current()) return
            _state.value = RoomState.Failed(RoomFailure.Denied); onGuestEnded()
        }

        private fun removed() {
            val g = synchronized(lock) { guestInfo = null; guestEpoch++; guest.also { guest = null } }
            g?.stop()
            _state.value = RoomState.Failed(RoomFailure.Removed)
            onGuestEnded()
        }
    }
}
