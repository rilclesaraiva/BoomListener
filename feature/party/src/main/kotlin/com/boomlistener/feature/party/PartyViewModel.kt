// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boomlistener.data.party.CatalogEntry
import com.boomlistener.data.party.CommonTrack
import com.boomlistener.data.party.commonTracks
import com.boomlistener.data.party.PartyEngine
import com.boomlistener.data.party.QueueItem
import com.boomlistener.data.party.RoomState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O que a pessoa digitou na tela de entrada e na busca das músicas da sala. */
internal data class PartyForm(
    val code: String = "",
    val search: String = "",
)

/**
 * Tela da party: guarda só o formulário; a sala em si ([PartyEngine]) vive fora
 * da tela e continua quando a pessoa sai dela.
 */
internal class PartyViewModel(
    private val engine: PartyEngine,
    /** Nome usado quando o perfil está sem nome (o modelo do aparelho). */
    private val defaultName: String,
    /** Entrega ao motor as músicas do aparelho antes de criar ou entrar. */
    private val prepare: suspend () -> Unit = {},
    /** O nome do perfil (lido na hora de criar ou entrar; vazio = usar [defaultName]). */
    private val profileName: () -> String = { "" },
    /** Aceitar entradas sozinho, como está em Ajustes. */
    private val autoAccept: () -> Boolean = { true },
) : ViewModel() {
    val state: StateFlow<RoomState> = engine.state
    val catalog: StateFlow<List<CatalogEntry>> = engine.catalog
    val queue: StateFlow<List<QueueItem>> = engine.queue
    val roster: StateFlow<Map<String, String>> = engine.roster
    val guestControl: StateFlow<Boolean> = engine.guestControl

    /** O id desta pessoa na sala, para a lista dizer "você" nas músicas dela. */
    val selfId: String get() = engine.selfId

    private val _form = MutableStateFlow(PartyForm())
    val form: StateFlow<PartyForm> = _form.asStateFlow()

    fun setCode(code: String) = _form.update { it.copy(code = code.uppercase().filter(Char::isLetterOrDigit).take(MAX_CODE_INPUT)) }

    fun setSearch(text: String) = _form.update { it.copy(search = text) }

    /** Nome a mostrar aos outros: o do perfil, ou o modelo do aparelho se o perfil não tem nome. */
    fun effectiveName(): String = profileName().trim().take(MAX_NAME).ifEmpty { defaultName }

    /** Cria a sala; antes, entrega as músicas do aparelho ao motor. */
    fun create() {
        viewModelScope.launch {
            prepare()
            engine.create(autoAccept = autoAccept(), name = effectiveName())
        }
    }

    fun join() {
        viewModelScope.launch {
            prepare()
            engine.join(_form.value.code, effectiveName())
        }
    }

    /**
     * Abriu um link ou QR de convite: entra na sala do código, se a pessoa não
     * está em outra. Dentro de uma sala (ou entrando em uma) o link é ignorado,
     * para um toque sem querer não derrubar a sala atual.
     */
    fun joinFromInvite(code: String) {
        val current = state.value
        if (current !is RoomState.Idle && current !is RoomState.Failed) return
        _form.update { it.copy(code = code.uppercase().filter(Char::isLetterOrDigit).take(MAX_CODE_INPUT)) }
        join()
    }

    /** Fecha o aviso de erro e volta para a entrada. */
    fun dismissFailure() { if (state.value is RoomState.Failed) engine.leave() }

    fun leave() = engine.leave()

    fun approve(id: String) = engine.approve(id)

    fun deny(id: String) = engine.deny(id)

    fun setAutoAccept(on: Boolean) = engine.setAutoAccept(on)

    fun setGuestControl(on: Boolean) = engine.setGuestControl(on)

    fun kick(id: String) = engine.kick(id)

    fun resetCode() { engine.resetCode() }

    /** Põe a música na fila da sala. */
    fun request(entry: CatalogEntry) = engine.request(entry.ownerId, entry.trackKey)

    /** Músicas que duas ou mais pessoas da sala têm (ver [commonTracks]). */
    fun common(all: List<CatalogEntry>): List<CommonTrack> = commonTracks(all, selfId).take(MAX_COMMON)

    /** Músicas da sala que combinam com a busca (limitadas, para a lista não pesar). */
    fun matches(all: List<CatalogEntry>, query: String): List<CatalogEntry> {
        val q = query.trim().lowercase()
        val found = if (q.isEmpty()) all else all.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
        return found.take(MAX_LISTED)
    }

    private companion object {
        const val MAX_NAME = 24
        const val MAX_CODE_INPUT = 6
        const val MAX_LISTED = 60
        const val MAX_COMMON = 12
    }
}
