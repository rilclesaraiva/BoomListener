// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import androidx.lifecycle.ViewModel
import com.boomlistener.data.party.PartyRoom
import com.boomlistener.data.party.RoomState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class PartyTab { Create, Join }

/** O que a pessoa digitou na tela de entrada. */
internal data class PartyForm(
    val tab: PartyTab = PartyTab.Create,
    val name: String = "",
    val code: String = "",
)

/**
 * Tela da party: guarda só o formulário; a sala em si ([PartyRoom]) vive fora
 * da tela e continua quando a pessoa sai dela.
 */
internal class PartyViewModel(
    private val room: PartyRoom,
    /** Nome usado quando a pessoa não escreve um (o modelo do aparelho). */
    private val defaultName: String,
) : ViewModel() {
    val state: StateFlow<RoomState> = room.state

    private val _form = MutableStateFlow(PartyForm())
    val form: StateFlow<PartyForm> = _form.asStateFlow()

    fun selectTab(tab: PartyTab) = _form.update { it.copy(tab = tab) }

    fun setName(name: String) = _form.update { it.copy(name = name.take(MAX_NAME)) }

    fun setCode(code: String) = _form.update { it.copy(code = code.take(MAX_CODE_INPUT)) }

    /** Nome a mostrar aos outros: o digitado, ou o do aparelho. */
    fun effectiveName(): String = _form.value.name.trim().ifEmpty { defaultName }

    /** Cria a sala; o nome do anfitrião aparece para quem entrar. */
    fun create() { room.create() }

    fun join() = room.join(_form.value.code, effectiveName())

    /** Fecha o aviso de erro e volta para a entrada. */
    fun dismissFailure() { if (state.value is RoomState.Failed) room.leave() }

    fun leave() = room.leave()

    fun approve(id: String) = room.approve(id)

    fun deny(id: String) = room.deny(id)

    fun setAutoAccept(on: Boolean) = room.setAutoAccept(on)

    fun kick(id: String) = room.kick(id)

    fun resetCode() { room.resetCode() }

    private companion object {
        const val MAX_NAME = 24
        const val MAX_CODE_INPUT = 12
    }
}
