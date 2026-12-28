// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyMessageTest {
    private fun roundTrip(m: PartyMessage) = assertEquals(m, parsePartyMessage(m.toJson()))

    @Test
    fun todasAsMensagensIdaEVolta() {
        roundTrip(PartyMessage.Hello("a1", "Zé"))
        roundTrip(PartyMessage.Ping("a1", 123))
        roundTrip(PartyMessage.Pong("a1", 123, 456))
        roundTrip(PartyMessage.Play("a1", "k9", 61_000, 999_000, 4))
        roundTrip(PartyMessage.Pause(61_000, 999_000))
        roundTrip(PartyMessage.Seek(10_000, 999_000, 5))
        roundTrip(PartyMessage.Control(ControlAction.SEEK, 42_000))
        roundTrip(PartyMessage.Control(ControlAction.SKIP))
        roundTrip(PartyMessage.Kicked)
        roundTrip(PartyMessage.Stop)
        roundTrip(PartyMessage.MoveQueued(2, 0))
        roundTrip(PartyMessage.RemoveQueued(3))
        roundTrip(PartyMessage.Settings(true))
        roundTrip(PartyMessage.SkipVotes(1, 2))
        roundTrip(PartyMessage.Settings(false))
        roundTrip(PartyMessage.NeedCover("content://x/1"))
        roundTrip(PartyMessage.WantCovers(listOf(QueueItem("ana", "a1"), QueueItem("bia", "content://x/2"))))
        roundTrip(PartyMessage.Cover("ana", "content://x/1", byteArrayOf(0, 1, 2, -1, 127)))
    }

    @Test
    fun catalogoComAcentosEAspas() {
        roundTrip(
            PartyMessage.Catalog(
                listOf(
                    CatalogEntry("a1", "k1", "Águas de Março", "Elis Regina & Tom Jobim", "Elis & Tom", 175_000),
                    CatalogEntry("a2", "k2", "\"Quote\" \\ feat. Björk", "Artist", "", 1),
                ),
            ),
        )
    }

    @Test
    fun listaDeNomes() = roundTrip(PartyMessage.Roster(listOf(RosterEntry("host", "Pixel 9"), RosterEntry("g1", "Ana"))))

    @Test
    fun codigoDaSala() = roundTrip(PartyMessage.RoomCode("K7M-2QX"))

    @Test
    fun catalogoVazio() = roundTrip(PartyMessage.Catalog(emptyList()))

    @Test
    fun tipoDesconhecidoEQuebradoViramNull() {
        assertNull(parsePartyMessage("""{"t":"futuro","x":1}"""))
        assertNull(parsePartyMessage("não é json"))
        assertNull(parsePartyMessage("""{"t":"play","o":"a"}"""))
        assertNull(parsePartyMessage(""))
    }
}
