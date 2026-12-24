// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSyncTest {
    @Test
    fun relogiosIguaisDaoDiferencaZero() {
        val s = ClockSample(sentAt = 1_000, remoteAt = 1_050, receivedAt = 1_100)
        assertEquals(100, s.roundTrip)
        assertEquals(0, s.offset)
    }

    @Test
    fun anfitriaoAdiantado() {
        // O anfitrião está 5 s à frente; ida e volta de 100 ms.
        val s = ClockSample(sentAt = 10_000, remoteAt = 15_050, receivedAt = 10_100)
        assertEquals(5_000, s.offset)
    }

    @Test
    fun confiaNaMedidaDeMenorIdaEVolta() {
        val sync = ClockSync()
        assertFalse(sync.hasEstimate)
        sync.add(ClockSample(0, 5_300, 600)) // ida e volta 600 (assimétrica), offset 5_000
        sync.add(ClockSample(1_000, 6_030, 1_060)) // ida e volta 60, offset 5_000
        sync.add(ClockSample(2_000, 7_400, 2_800)) // ida e volta 800
        assertTrue(sync.hasEstimate)
        assertEquals(60L, sync.roundTripMs)
        assertEquals(5_000, sync.hostTime(0))
        assertEquals(20_000, sync.localTime(25_000))
    }

    @Test
    fun descartaRelogioQueAndouParaTras() {
        val sync = ClockSync()
        sync.add(ClockSample(1_000, 1_000, 900))
        assertFalse(sync.hasEstimate)
    }

    @Test
    fun soGuardaAsUltimas() {
        val sync = ClockSync(keep = 2)
        sync.add(ClockSample(0, 5, 10)) // a melhor, vai sair
        sync.add(ClockSample(0, 50, 100))
        sync.add(ClockSample(0, 60, 120))
        assertEquals(100L, sync.roundTripMs)
    }

    @Test
    fun semMedidaNaoMudaOTempo() {
        val sync = ClockSync()
        assertEquals(1_234, sync.hostTime(1_234))
        assertEquals(1_234, sync.localTime(1_234))
    }
}
