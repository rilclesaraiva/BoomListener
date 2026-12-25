// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ajustes do ouvir junto (Ajustes → Compartilhamento): se quem tem o código
 * entra sozinho. Ficam nas preferências do app (entram no backup junto com os
 * demais ajustes). O nome na sala é o do perfil, não é guardado aqui.
 */
object PartyPrefs {
    private const val FILE = "party"
    private const val KEY_AUTO = "auto_accept"

    private val autoFlow = MutableStateFlow(true)

    @Volatile
    private var loaded = false

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            autoFlow.value = prefs.getBoolean(KEY_AUTO, true)
            loaded = true
        }
    }

    /** Aceitar entradas sozinho: ligado por padrão (a segurança é o código). */
    fun autoAccept(context: Context): StateFlow<Boolean> { load(context); return autoFlow.asStateFlow() }

    fun setAutoAccept(context: Context, on: Boolean) {
        load(context)
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, on).apply()
        autoFlow.value = on
    }
}
