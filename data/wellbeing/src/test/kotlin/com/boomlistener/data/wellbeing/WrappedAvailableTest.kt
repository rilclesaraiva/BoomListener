// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.wellbeing

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedAvailableTest {
    private val since = LocalDate.of(2026, 3, 1)

    @Test
    fun soApareceEmDezembroComTrintaDiasDeEscuta() {
        assertEquals(true, wrappedAvailable(LocalDate.of(2026, 12, 10), since))
        assertEquals(false, wrappedAvailable(LocalDate.of(2026, 11, 30), since))
        assertEquals(false, wrappedAvailable(LocalDate.of(2027, 1, 2), since))
        // Dezembro, mas só 10 dias de escuta: ainda não.
        assertEquals(false, wrappedAvailable(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1)))
        assertEquals(false, wrappedAvailable(LocalDate.of(2026, 12, 10), null))
    }

    @Test
    fun comODiagnosticoLigadoApareceSempre() {
        assertEquals(true, wrappedAvailable(LocalDate.of(2026, 6, 15), null, testing = true))
    }
}
