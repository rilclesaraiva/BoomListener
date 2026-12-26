// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/** O que um convidado pode pedir ao anfitrião pelo player. */
enum class ControlAction { PAUSE, RESUME, SEEK, SKIP, MOVE, REMOVE, JUMP }

sealed interface ControlDecision {
    /** Faz na hora. */
    data object Do : ControlDecision

    /** Conta como um voto (só pular, com 3 pessoas ou mais). */
    data object Vote : ControlDecision

    data object Reject : ControlDecision
}

/**
 * Quem manda na sala (decisão de 25/12/2026): com **2 pessoas** qualquer uma
 * pausa, retoma, pula e mexe na barra; com **3 ou mais**, pular precisa de
 * maioria e pausar, retomar, mexer na barra e saltar para uma música distante da fila ficam só com o anfitrião.
 * [people] conta o anfitrião e quem está conectado. Com [guestControl] (interruptor do anfitrião, como o
 * "deixar os outros mudarem o que toca" da Jam do Spotify) todos fazem tudo, seja qual for o tamanho da sala.
 */
fun controlDecision(action: ControlAction, people: Int, guestControl: Boolean = false): ControlDecision = when {
    guestControl || people <= 2 -> ControlDecision.Do
    action == ControlAction.SKIP -> ControlDecision.Vote
    else -> ControlDecision.Reject
}

/** Votos para pular: mais da metade da sala (quem pediu conta como um voto). */
fun skipVotesNeeded(people: Int): Int = people / 2 + 1

/** Votação em curso para pular a faixa: [count] votos de [needed]. */
data class SkipVoteStatus(val count: Int, val needed: Int)

/** Votos de pular a faixa atual; zera a cada faixa nova. Cada pessoa conta uma vez. */
class SkipVotes {
    private val voters = mutableSetOf<String>()

    /** Registra o voto e devolve quantos há. */
    fun add(id: String): Int { voters += id; return voters.size }

    fun remove(id: String) { voters -= id }

    fun reset() = voters.clear()

    val count: Int get() = voters.size
}
