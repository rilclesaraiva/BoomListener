// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * A única sala do app. Nada conecta até a pessoa criar ou entrar numa sala; a
 * sala continua quando ela sai da tela e acaba em [PartyRoom.leave].
 */
object PartyData {
    @Volatile
    private var instance: PartyRoom? = null

    fun room(context: Context): PartyRoom =
        instance ?: synchronized(this) {
            instance ?: createRoom(context.applicationContext).also { instance = it }
        }

    private fun createRoom(context: Context): PartyRoom {
        val sockets = okHttpPartySocketFactory()
        return PartyRoom(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            peers = webRtcPartyPeerFactory(context),
            signaling = { code, role, onSignal ->
                RoomSignaling(code = code, role = role, sockets = sockets, onMessage = onSignal).also { it.start() }
            },
        )
    }
}
