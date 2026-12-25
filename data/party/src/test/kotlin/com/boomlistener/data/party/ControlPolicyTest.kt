// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlPolicyTest {
    @Test
    fun comDuasPessoasQualquerUmFazTudo() {
        ControlAction.entries.forEach { assertEquals(ControlDecision.Do, controlDecision(it, 2)) }
    }

    @Test
    fun comTresOuMaisSoPularViraVotoERestoEhRecusado() {
        listOf(3, 4, 5).forEach { n ->
            assertEquals(ControlDecision.Vote, controlDecision(ControlAction.SKIP, n))
            listOf(ControlAction.PAUSE, ControlAction.RESUME, ControlAction.SEEK).forEach {
                assertEquals(ControlDecision.Reject, controlDecision(it, n))
            }
        }
    }

    @Test
    fun comOInterruptorDoAnfitriaoTodosFazemTudoEmQualquerTamanho() {
        listOf(2, 3, 5).forEach { n ->
            ControlAction.entries.forEach { assertEquals(ControlDecision.Do, controlDecision(it, n, guestControl = true)) }
        }
    }

    @Test
    fun maioriaEMaisDaMetade() {
        assertEquals(2, skipVotesNeeded(3))
        assertEquals(3, skipVotesNeeded(4))
        assertEquals(3, skipVotesNeeded(5))
    }

    @Test
    fun cadaPessoaVotaUmaVezESaiDoVoto() {
        val v = SkipVotes()
        assertEquals(1, v.add("a")); assertEquals(1, v.add("a")); assertEquals(2, v.add("b"))
        v.remove("a"); assertEquals(1, v.count)
        v.reset(); assertEquals(0, v.count)
    }
}
