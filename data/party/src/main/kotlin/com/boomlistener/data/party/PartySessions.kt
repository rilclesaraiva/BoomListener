// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.security.SecureRandom

const val SIGNAL_RETRY_MS = 3_000L
const val HOST_GIVE_UP_MS = 45_000L
const val GUEST_FIND_ROOM_MS = 60_000L
const val GUEST_CONNECT_MS = 30_000L
const val MAX_GUESTS = 4

internal fun randomGuestId(random: SecureRandom): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    return String(CharArray(8) { alphabet[random.nextInt(alphabet.length)] })
}

interface HostListener {
    fun onGuestConnected(guest: String)
    fun onGuestMessage(guest: String, data: ByteArray)
    /** O convidado saiu ou a conexão acabou depois de conectada. */
    fun onGuestLeft(guest: String)
    /** O convidado entrou na sala mas não chegou a conectar. */
    fun onGuestFailed(guest: String)

    /**
     * Alguém pediu para entrar e o anfitrião quer aprovar ("aceitar entradas
     * sozinho" desligado): chame [HostSession.approve] ou [HostSession.deny].
     */
    fun onJoinRequest(guest: String, name: String) {}

    /** [guest] foi aceito (sozinho ou por aprovação) e a conexão começou; [name] é o que ele mandou. */
    fun onJoinAdmitted(guest: String, name: String) {}

    /** O pedido pendente caducou (a pessoa desistiu ou não foi respondida a tempo). */
    fun onJoinExpired(guest: String) {}
}

/**
 * Lado do anfitrião: quando alguém entra na sala ("join"), cria uma conexão só
 * para aquele convidado, manda a oferta (repetindo a cada 3 s, pois o ponto de
 * encontro não garante entrega) e conecta quando a resposta chega. Aguenta
 * até [MAX_GUESTS] convidados.
 *
 * [open] recebe a função que o ponto de encontro chama a cada mensagem
 * recebida e devolve o canal para responder.
 */
class HostSession(
    private val scope: CoroutineScope,
    private val peers: PartyPeerFactory,
    private val open: (onSignal: (SignalMessage) -> Unit) -> SignalChannel,
    private val listener: HostListener,
    private val maxGuests: Int = MAX_GUESTS,
) {
    private class Guest(val id: String) {
        lateinit var peer: PartyPeer
        var offer: String? = null
        var answered = false
        @Volatile var connected = false
        @Volatile var job: Job? = null

    }

    private val lock = Any()
    private val guests = mutableMapOf<String, Guest>()
    private val pending = mutableMapOf<String, String>() // id -> nome, esperando aprovação
    private val names = mutableMapOf<String, String>() // id -> nome informado no pedido
    private val admitted = mutableSetOf<String>() // quem já entrou: volta sem pedir de novo (queda e reconexão)
    private var channel: SignalChannel? = null
    private var stopped = false

    /**
     * Entrar sozinho (padrão): quem tem o código entra. Desligado, cada pedido
     * vira [HostListener.onJoinRequest] e só entra com [approve].
     */
    @Volatile var autoAccept: Boolean = true
        private set

    fun start() {
        channel = open(::onSignal)
    }

    /** Liga ou desliga o "aceitar sozinho". Ligar aceita quem estava esperando. */
    fun setAutoAccept(on: Boolean) {
        autoAccept = on
        if (!on) return
        val waiting = synchronized(lock) { pending.keys.toList().also { pending.clear() } }
        waiting.forEach { admit(it) }
    }

    /** O anfitrião aceitou o pedido de [guest]. */
    fun approve(guest: String) {
        val known = synchronized(lock) { pending.remove(guest) != null }
        if (known) admit(guest)
    }

    /** O anfitrião recusou: o convidado fica sabendo e para de tentar. */
    fun deny(guest: String) {
        val known = synchronized(lock) { pending.remove(guest) != null }
        if (known) channel?.send("deny", guest)
    }

    fun stop() {
        channel?.close()
        val all = synchronized(lock) { stopped = true; pending.clear(); guests.values.toList().also { guests.clear() } }
        for (g in all) { g.job?.cancel(); g.peer.close() }
    }

    /**
     * Tira um convidado da sala: fecha a conexão dele. Quem já estava na sala
     * continua. Sozinho isso não impede a volta (com o mesmo código ele entra de
     * novo): para isso, [rekey].
     */
    fun kick(guest: String) {
        val g = synchronized(lock) { admitted.remove(guest); guests.remove(guest) } ?: return
        g.job?.cancel()
        g.peer.close()
        if (g.connected) listener.onGuestLeft(guest) else listener.onGuestFailed(guest)
    }

    /**
     * Troca o ponto de encontro (código novo): o antigo é fechado e só quem
     * conhece o código novo consegue entrar. **Quem já está conectado fica**:
     * a conexão direta já existe e não depende mais do código. Quem estava no
     * meio da entrada com o código antigo falha por tempo.
     */
    fun rekey(newOpen: (onSignal: (SignalMessage) -> Unit) -> SignalChannel) {
        val old = channel
        channel = newOpen(::onSignal)
        old?.close()
    }

    /** Manda a todos os convidados conectados; devolve para quantos foi. */
    fun broadcast(data: ByteArray): Int {
        val connected = synchronized(lock) { guests.values.filter { it.connected } }
        return connected.count { it.peer.send(data) }
    }

    fun sendTo(guest: String, data: ByteArray): Boolean {
        val g = synchronized(lock) { guests[guest]?.takeIf { it.connected } } ?: return false
        return g.peer.send(data)
    }

    /** Bytes ainda na fila de envio do convidado mais atrasado (o ritmo do envio de áudio olha isto). */
    fun maxBufferedBytes(): Long = synchronized(lock) { guests.values.filter { it.connected }.maxOfOrNull { it.peer.bufferedBytes } ?: 0L }

    val connectedGuests: List<String> get() = synchronized(lock) { guests.values.filter { it.connected }.map { it.id } }

    private fun onSignal(message: SignalMessage) {
        if (message.from != "guest") return
        when (message.type) {
            "join" -> onJoinRequest(message.guest, message.sdp.orEmpty())
            "answer" -> message.sdp?.let { onAnswer(message.guest, it) }
        }
    }

    /** "join" leva o nome da pessoa no campo [SignalMessage.sdp] (não há SDP nele). */
    private fun onJoinRequest(id: String, name: String) {
        // Quem já estava conectado e pede de novo caiu e está voltando: a conexão velha (que ainda não percebemos
        // que morreu) sai e vale a nova.
        val stale = synchronized(lock) { guests[id]?.takeIf { it.connected }?.also { guests.remove(id) } }
        if (stale != null) {
            stale.job?.cancel(); stale.peer.close()
            listener.onGuestLeft(id)
        }
        synchronized(lock) { if (!guests.containsKey(id)) names[id] = name }
        if (autoAccept || synchronized(lock) { id in admitted }) { admit(id); return }
        val isNew = synchronized(lock) {
            if (stopped || guests.containsKey(id) || pending.containsKey(id)) return
            pending[id] = name
            true
        }
        if (!isNew) return
        listener.onJoinRequest(id, name)
        scope.launch {
            delay(GUEST_FIND_ROOM_MS)
            val expired = synchronized(lock) { pending.remove(id) != null }
            if (expired) listener.onJoinExpired(id)
        }
    }

    private fun admit(id: String) {
        val guest = synchronized(lock) {
            if (stopped || guests.containsKey(id)) return
            if (guests.size >= maxGuests) { channel?.send("deny", id); return }
            Guest(id).also { guests[id] = it }.also { admitted += id }
        }
        listener.onJoinAdmitted(id, synchronized(lock) { names.remove(id) }.orEmpty())
        guest.peer = try { peers.create(object : PartyPeerEvents {
            override fun onConnected() {
                val first = synchronized(lock) { if (guest.connected) false else { guest.connected = true; true } }
                if (first) listener.onGuestConnected(id)
            }

            override fun onMessage(data: ByteArray) = listener.onGuestMessage(id, data)

            override fun onDisconnected() {
                val (known, wasConnected) = synchronized(lock) { (guests[id] === guest).also { if (it) guests.remove(id) } to guest.connected }
                guest.job?.cancel()
                if (!known) return // já tratado (desistência ou parada da sala)
                if (wasConnected) listener.onGuestLeft(id) else listener.onGuestFailed(id)
            }
        }) } catch (e: Exception) {
            // modo offline ou WebRTC indisponível: a pessoa não entra, mas a sala continua de pé
            synchronized(lock) { guests.remove(id) }
            listener.onGuestFailed(id)
            return
        }
        guest.job = scope.launch {
            val sdp = try { guest.peer.createOffer() } catch (e: Exception) { giveUp(guest); return@launch }
            guest.offer = sdp
            var waited = 0L
            while (isActive && !guest.connected && waited < HOST_GIVE_UP_MS) {
                channel?.send("offer", id, sdp)
                delay(SIGNAL_RETRY_MS)
                waited += SIGNAL_RETRY_MS
            }
            if (!guest.connected) giveUp(guest)
        }
    }

    private fun giveUp(guest: Guest) {
        val removed = synchronized(lock) { (guests[guest.id] === guest).also { if (it) guests.remove(guest.id) } }
        guest.peer.close()
        if (removed) listener.onGuestFailed(guest.id)
    }

    private fun onAnswer(id: String, sdp: String) {
        val guest = synchronized(lock) {
            val g = guests[id] ?: return
            if (g.offer == null || g.answered) return
            g.answered = true
            g
        }
        scope.launch {
            try { guest.peer.acceptAnswer(sdp) } catch (e: Exception) { giveUp(guest) }
        }
    }
}

interface GuestListener {
    fun onConnected()
    fun onMessage(data: ByteArray)
    /** Caiu depois de conectado. */
    fun onDisconnected()
    /** Não achou a sala ou não conseguiu conectar. */
    fun onFailed(roomNotFound: Boolean)

    /** O anfitrião recusou a entrada (ou a sala está cheia). */
    fun onDenied() { onFailed(roomNotFound = false) }
}

/**
 * Lado do convidado: pede para entrar ("join", repetindo a cada 3 s até a
 * oferta chegar), responde a oferta (repetindo até conectar) e fica ligado ao
 * anfitrião.
 */
class GuestSession(
    private val scope: CoroutineScope,
    private val peers: PartyPeerFactory,
    private val open: (onSignal: (SignalMessage) -> Unit) -> SignalChannel,
    private val listener: GuestListener,
    random: SecureRandom = SecureRandom(),
    val id: String = randomGuestId(random),
    /** Nome mostrado ao anfitrião no pedido de entrada. */
    private val name: String = "",
    /** Quanto tempo pedir para entrar antes de desistir ("sala não encontrada"); numa reconexão é curto. */
    private val findRoomMs: Long = GUEST_FIND_ROOM_MS,
) {
    private val lock = Any()
    private var channel: SignalChannel? = null
    private var peer: PartyPeer? = null
    @Volatile private var offerSdp: String? = null
    @Volatile private var connected = false
    @Volatile private var finished = false
    private var job: Job? = null

    fun start() {
        com.boomlistener.core.common.DiagnosticLog.log("party", "guest.start: criando conexão")
        val created = try { peers.create(object : PartyPeerEvents {
            override fun onConnected() {
                val first = synchronized(lock) { if (connected || finished) false else { connected = true; true } }
                if (first) listener.onConnected()
            }

            override fun onMessage(data: ByteArray) = listener.onMessage(data)

            override fun onDisconnected() {
                val (alreadyFinished, wasConnected) = synchronized(lock) { val done = finished; val was = connected; finished = true; done to was }
                job?.cancel()
                if (alreadyFinished) return // parada pedida ou falha já avisada
                if (wasConnected) listener.onDisconnected() else listener.onFailed(roomNotFound = false)
            }
        }) } catch (e: Exception) {
            // modo offline ou WebRTC indisponível
            synchronized(lock) { finished = true }
            listener.onFailed(roomNotFound = false)
            return
        }
        synchronized(lock) { peer = created }
        com.boomlistener.core.common.DiagnosticLog.log("party", "guest.start: conexão criada, abrindo ponto de encontro")
        channel = open(::onSignal)
        com.boomlistener.core.common.DiagnosticLog.log("party", "guest.start: ponto de encontro aberto")
        job = scope.launch {
            var waited = 0L
            while (isActive && offerSdp == null && waited < findRoomMs) {
                channel?.send("join", id, name)
                delay(SIGNAL_RETRY_MS)
                waited += SIGNAL_RETRY_MS
            }
            if (offerSdp == null) fail(roomNotFound = true)
        }
    }

    fun send(data: ByteArray): Boolean = peer?.send(data) ?: false

    val bufferedBytes: Long get() = peer?.bufferedBytes ?: 0L

    fun stop() {
        val p = synchronized(lock) { finished = true; peer }
        job?.cancel()
        p?.close()
    }

    private fun onSignal(message: SignalMessage) {
        if (message.from == "host" && message.type == "deny" && message.guest == id) { denied(); return }
        if (message.from != "host" || message.type != "offer" || message.guest != id) return
        val sdp = message.sdp ?: return
        val p = synchronized(lock) {
            if (offerSdp != null || finished) return
            offerSdp = sdp
            peer
        } ?: return
        job?.cancel() // para de pedir para entrar
        job = scope.launch {
            val answer = try { p.acceptOffer(sdp) } catch (e: Exception) { fail(roomNotFound = false); return@launch }
            var waited = 0L
            while (isActive && !connected && waited < GUEST_CONNECT_MS) {
                channel?.send("answer", id, answer)
                delay(SIGNAL_RETRY_MS)
                waited += SIGNAL_RETRY_MS
            }
            if (!connected) fail(roomNotFound = false)
        }
    }

    private fun denied() {
        val p = synchronized(lock) { if (finished || connected) return; finished = true; peer }
        job?.cancel()
        p?.close()
        listener.onDenied()
    }

    private fun fail(roomNotFound: Boolean) {
        val p = synchronized(lock) { if (finished) return; finished = true; peer }
        p?.close()
        listener.onFailed(roomNotFound)
    }
}
