// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class Clock(var t: Long = 1_000_000L) { fun now() = t }

private class FakeTransport : HostTransport {
    val broadcasts = mutableListOf<PartyMessage>()
    val direct = mutableListOf<Pair<String, PartyMessage>>()
    override fun broadcast(data: ByteArray): Int { parsePartyMessage(String(data))?.let { broadcasts += it }; return 1 }
    override fun sendTo(guest: String, data: ByteArray): Boolean { parsePartyMessage(String(data))?.let { direct += guest to it }; return true }
}

private class Launch(val track: String, val start: Long, val stream: Int) : AutoCloseable {
    var closed = false
    override fun close() { closed = true }
}

private class FakeAudio : PartyAudioOut {
    override var state = AudioState.Idle
    var position = 0L
    val streams = mutableListOf<Pair<Int, Long>>()
    val packets = mutableListOf<ByteArray>()
    val skips = mutableListOf<Long>()
    val speeds = mutableListOf<Float>()
    var pausedNow = false
    override fun startStream(id: Int, positionMs: Long) { streams += id to positionMs }
    override fun onPacket(bytes: ByteArray) { packets += bytes }
    override fun positionMs() = position
    override fun skipBefore(positionMs: Long) { skips += positionMs }
    override fun setSpeed(speed: Float) { speeds += speed }
    override fun setPaused(paused: Boolean) { pausedNow = paused }
}

class PartyControllersTest {
    private fun host(clock: Clock, transport: FakeTransport, launches: MutableList<Launch>) =
        PartyHostController("host", clock::now, transport, launcher = { k, s, id -> Launch(k, s, id).also { launches += it } })

    // ---- anfitrião ----

    private fun ctl(h: PartyHostController, who: String, a: ControlAction, pos: Long = 0) =
        h.onGuestMessage(who, PartyMessage.Control(a, pos).toJson().toByteArray())

    @Test
    fun comDuasPessoasOConvidadoPausaERetoma() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.play("k1", 0)
        h.onGuestMessage("g1", PartyMessage.Ready(1).toJson().toByteArray())
        c.t += 10_000
        ctl(h, "g1", ControlAction.PAUSE)
        assertTrue(tr.broadcasts.last() is PartyMessage.Pause)
        ctl(h, "g1", ControlAction.RESUME)
        assertTrue(tr.broadcasts.last() is PartyMessage.Play)
        ctl(h, "g1", ControlAction.SEEK, 50_000)
        assertEquals(50_000L, (tr.broadcasts.last() as PartyMessage.Seek).positionMs)
    }

    @Test
    fun pularNaUltimaMusicaDaFilaNaoFazNada() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.play("k1", 0)
        h.skip()
        assertTrue(!ls[0].closed)
        ctl(h, "g1", ControlAction.SKIP) // 2 pessoas: o pedido vale, mas não há próxima
        assertTrue(!ls[0].closed)
    }

    @Test
    fun comTresPessoasPausarEhRecusadoEPularPedeMaioria() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.onGuestConnected("g2"); h.play("k1", 0)
        val before = tr.broadcasts.size
        ctl(h, "g1", ControlAction.PAUSE)
        assertEquals(before, tr.broadcasts.size)
        ctl(h, "g1", ControlAction.SKIP); ctl(h, "g1", ControlAction.SKIP) // o mesmo voto não conta duas vezes
        assertTrue(!ls[0].closed)
        ctl(h, "g2", ControlAction.SKIP) // 2 de 3: maioria
        assertTrue(ls[0].closed)
    }

    @Test
    fun votoDeQuemSaiNaoContaEPedidoDeForaDaSalaEhIgnorado() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.onGuestConnected("g2"); h.onGuestConnected("g3"); h.play("k1", 0)
        ctl(h, "g1", ControlAction.SKIP)
        h.onGuestLeft("g1")
        ctl(h, "g2", ControlAction.SKIP) // 3 pessoas: precisa de 2, e o voto de g1 saiu junto
        assertTrue(!ls[0].closed)
        ctl(h, "intruso", ControlAction.SKIP)
        assertTrue(!ls[0].closed)
        ctl(h, "g3", ControlAction.SKIP)
        assertTrue(ls[0].closed)
    }

    @Test
    fun tocarComecaFluxoEAvisa() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.play("k1", 5_000)
        assertEquals(1, ls.size); assertEquals(Triple("k1", 5_000L, 1), Triple(ls[0].track, ls[0].start, ls[0].stream))
        // sem ninguém para esperar, o começo é marcado na hora (com uma folga curta); antes vai o "espere"
        assertEquals(PartyMessage.Play("host", "k1", 5_000, HOLD_AT, 1), tr.broadcasts[0])
        assertEquals(PartyMessage.Start(5_000, c.t + GO_LEAD_MS, 1), tr.broadcasts[1])
        assertEquals(5_000L, h.positionMs()) // ainda não começou
        c.t += GO_LEAD_MS + 2_000
        assertEquals(7_000L, h.positionMs())
    }

    @Test
    fun pausarParaARelogioERetomarNaoReiniciaOFluxo() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.play("k1", 0)
        c.t += 3_000; h.pause(3_000)
        c.t += 10_000
        assertEquals(3_000L, h.positionMs())
        assertTrue(tr.broadcasts.last() is PartyMessage.Pause)
        h.resume(3_000)
        assertEquals(1, ls.size) // o mesmo fluxo
        assertEquals(1, (tr.broadcasts.last() as PartyMessage.Play).stream)
        c.t += 1_000
        assertEquals(4_000L, h.positionMs())
    }

    @Test
    fun pularRefazOFluxo() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.play("k1", 0)
        h.seek(90_000)
        assertTrue(ls[0].closed); assertEquals(2, ls.size); assertEquals(90_000L, ls[1].start)
        assertEquals(PartyMessage.Seek(90_000, HOLD_AT, 2), tr.broadcasts[tr.broadcasts.size - 2])
        assertEquals(PartyMessage.Start(90_000, c.t + GO_LEAD_MS, 2), tr.broadcasts.last())
    }

    @Test
    fun semFaixaPausarPularRetomarNaoFazemNada() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.pause(1); h.resume(1); h.seek(1); h.onGuestConnected("g")
        // um convidado novo recebe catálogo e fila, mas nada de tocar, pausar ou pular
        assertTrue(tr.broadcasts.none { it is PartyMessage.Play || it is PartyMessage.Pause || it is PartyMessage.Seek }); assertTrue(ls.isEmpty())
    }

    @Test
    fun convidadoNovoRecebeFluxoDaPosicaoDeAgora() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.play("k1", 10_000)
        c.t += 30_000
        h.onGuestConnected("g2")
        assertEquals(2, ls.size); assertTrue(ls[0].closed)
        val pos = 40_000L - GO_LEAD_MS // a faixa só começou 400 ms depois do pedido
        assertEquals(pos, ls[1].start)
        // espera o "pronto" de g2; o tempo anda só depois do começo marcado
        assertEquals(PartyMessage.Play("host", "k1", pos, HOLD_AT, 2), tr.broadcasts.last())
        assertEquals(pos, h.positionMs())
        h.onGuestMessage("g2", PartyMessage.Ready(2).toJson().toByteArray())
        assertEquals(PartyMessage.Start(pos, c.t + GO_LEAD_MS, 2), tr.broadcasts.last())
    }

    @Test
    fun convidadoNovoComAFaixaPausadaRecebePlayEDepoisPause() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.play("k1", 0); h.pause(8_000)
        c.t += 20_000
        h.onGuestConnected("g2")
        assertEquals(8_000L, ls.last().start)
        assertTrue(tr.broadcasts[tr.broadcasts.size - 2] is PartyMessage.Play)
        assertEquals(PartyMessage.Pause(8_000, c.t), tr.broadcasts.last())
    }

    @Test
    fun pingRecebePongComAHoraDoAnfitriao() {
        val c = Clock(); val tr = FakeTransport(); val h = host(c, tr, mutableListOf())
        h.onGuestMessage("g", PartyMessage.Ping("g", 123).toJson().toByteArray())
        assertEquals("g" to PartyMessage.Pong("host", 123, c.t), tr.direct.single())
    }

    @Test
    fun anfitriaoIgnoraLixoEAudio() {
        val c = Clock(); val tr = FakeTransport(); val h = host(c, tr, mutableListOf())
        h.onGuestMessage("g", "isso não é json".toByteArray())
        h.onGuestMessage("g", AudioPacket.End(1, 1).encode())
        h.onGuestMessage("g", PartyMessage.Pause(1, 1).toJson().toByteArray())
        assertTrue(tr.direct.isEmpty())
    }

    @Test
    fun pararFechaOFluxo() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.play("k1", 0); h.stop()
        assertTrue(ls[0].closed)
        h.onGuestConnected("g")
        assertEquals(1, ls.size)
    }

    @Test
    fun fimDaFilaAvisaOsConvidadosQueNadaToca() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.play("k1", 0)
        tr.broadcasts.clear()
        h.onTrackEnded() // fila vazia: para
        assertEquals(1, tr.broadcasts.count { it == PartyMessage.Stop })
        h.stop() // já parado: não repete o aviso
        assertEquals(1, tr.broadcasts.count { it == PartyMessage.Stop })
    }

    @Test
    fun pedidoDepoisDoFimTocaNaHoraEOConvidadoComecaFluxoNovo() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.setOwnCatalog(listOf(CatalogEntry("", "k1", "Um", "A", "", 1_000L), CatalogEntry("", "k2", "Dois", "A", "", 1_000L)))
        h.request("host", "k1")
        h.onTrackEnded()
        tr.broadcasts.clear()
        assertTrue(h.request("host", "k2")) // nada tocando: começa já, não fica na fila
        assertTrue(h.queueItems().isEmpty())
        assertTrue(tr.broadcasts.any { it is PartyMessage.Play && it.trackKey == "k2" })
    }

    @Test
    fun avisoDeFimPerdidoNaoPrendeASala() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.setOwnCatalog(listOf(CatalogEntry("", "k1", "Um", "A", "", 10_000L)))
        h.request("host", "k1")
        c.t += GO_LEAD_MS + 10_000 // a hora da sala chegou ao fim declarado
        h.endIfStuck(true)
        assertTrue(tr.broadcasts.none { it == PartyMessage.Stop }) // ainda dentro da folga
        c.t += STUCK_END_GRACE_MS
        h.endIfStuck(false) // o áudio ainda toca (duração da tag menor que a real): não corta
        assertTrue(tr.broadcasts.none { it == PartyMessage.Stop })
        h.endIfStuck(true) // áudio esperando quadros que não vêm: dá por acabada
        assertEquals(1, tr.broadcasts.count { it == PartyMessage.Stop })
        h.endIfStuck(true) // já parou: não repete
        assertEquals(1, tr.broadcasts.count { it == PartyMessage.Stop })
    }

    @Test
    fun fimPorTempoPassaParaAProximaDaFila() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.setOwnCatalog(listOf(CatalogEntry("", "k1", "Um", "A", "", 10_000L), CatalogEntry("", "k2", "Dois", "A", "", 10_000L)))
        h.request("host", "k1"); h.request("host", "k2")
        c.t += GO_LEAD_MS + 10_000 + STUCK_END_GRACE_MS
        h.endIfStuck(true)
        assertTrue(tr.broadcasts.any { it is PartyMessage.Play && it.trackKey == "k2" })
        assertTrue(h.queueItems().isEmpty())
    }

    @Test
    fun pularParaOFimDaFaixaPassaDiretoParaAProximaOuParaTudo() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls)
        h.setOwnCatalog(listOf(CatalogEntry("", "k1", "Um", "A", "", 10_000L), CatalogEntry("", "k2", "Dois", "A", "", 10_000L)))
        h.request("host", "k1"); h.request("host", "k2")
        h.seek(10_000L) // exatamente o fim: vai direto à próxima, sem esperar áudio
        assertTrue(tr.broadcasts.none { it is PartyMessage.Seek })
        assertTrue(tr.broadcasts.any { it is PartyMessage.Play && it.trackKey == "k2" })
        h.seek(9_000L) // pulo normal segue como antes
        assertTrue(tr.broadcasts.any { it is PartyMessage.Seek })
        h.seek(12_000L) // além do fim, sem mais nada na fila: para a sala
        assertTrue(tr.broadcasts.last() is PartyMessage.Stop)
    }

    // ---- convidado ----

    private class GuestRig(val clock: Clock = Clock(50_000L)) {
        val audio = FakeAudio()
        val sent = mutableListOf<PartyMessage>()
        val g = PartyGuestController("g1", "Ana", clock::now, { sent += parsePartyMessage(String(it))!!; true }, audio)
        /** Relógio do anfitrião 100 s à frente do meu, rede de 10 ms em cada sentido. */
        fun syncClock() {
            g.ping()
            val ping = sent.last() as PartyMessage.Ping
            clock.t += 20
            g.onMessage(PartyMessage.Pong("host", ping.sentAt, ping.sentAt + 10 + 100_000).toJson().toByteArray())
        }
        fun hostTime() = clock.t + 100_000
        fun deliver(m: PartyMessage) = g.onMessage(m.toJson().toByteArray())
    }

    @Test
    fun stopDoAnfitriaoLimpaOQueTocaESegueOProximoPlay() {
        val now = mutableListOf<NowPlaying?>()
        val clock = Clock(50_000L); val audio = FakeAudio()
        val g = PartyGuestController("g1", "Ana", clock::now, { true }, audio, onNowPlaying = { now += it })
        g.onMessage(PartyMessage.Play("host", "k1", 0, HOLD_AT, 1).toJson().toByteArray())
        assertEquals(NowPlaying("host", "k1", true), now.last())
        g.onMessage(PartyMessage.Stop.toJson().toByteArray())
        assertNull(now.last()) // o botão deixa de mostrar "tocando"
        assertTrue(audio.pausedNow)
        // a mesma faixa pedida de novo vem num fluxo novo e volta a tocar
        g.onMessage(PartyMessage.Play("host", "k1", 0, HOLD_AT, 2).toJson().toByteArray())
        assertEquals(NowPlaying("host", "k1", true), now.last())
        assertEquals(listOf(1 to 0L, 2 to 0L), audio.streams)
        assertFalse(audio.pausedNow)
    }

    @Test
    fun aoConectarDizOiEPergunta() {
        val r = GuestRig(); r.g.onConnected()
        assertEquals(PartyMessage.Hello("g1", "Ana"), r.sent[0])
        assertTrue(r.sent[1] is PartyMessage.Ping)
    }

    @Test
    fun pongDoAnfitriaoDaORelogioEPongProprioNao() {
        val r = GuestRig()
        assertFalse(r.g.hasClock)
        r.g.onMessage(PartyMessage.Pong("g1", 1, 2).toJson().toByteArray()) // o meu próprio
        assertFalse(r.g.hasClock)
        r.syncClock()
        assertTrue(r.g.hasClock)
    }

    @Test
    fun audioVaiParaOMotorEMensagemNao() {
        val r = GuestRig()
        val pkt = AudioPacket.End(1, 0).encode()
        r.g.onMessage(pkt)
        r.g.onMessage("lixo".toByteArray())
        assertEquals(1, r.audio.packets.size)
    }

    @Test
    fun playComecaFluxoUmaVezEPlayDoMesmoFluxoSoRetoma() {
        val r = GuestRig()
        r.deliver(PartyMessage.Play("host", "k1", 1_000, 0, 3))
        assertEquals(listOf(3 to 1_000L), r.audio.streams)
        assertFalse(r.audio.pausedNow)
        r.deliver(PartyMessage.Pause(5_000, 0)); assertTrue(r.audio.pausedNow)
        r.deliver(PartyMessage.Play("host", "k1", 5_000, 0, 3))
        assertEquals(1, r.audio.streams.size); assertFalse(r.audio.pausedNow)
        r.deliver(PartyMessage.Play("host", "k1", 5_000, 0, 4)) // fluxo novo
        assertEquals(2, r.audio.streams.size)
        r.deliver(PartyMessage.Play("host", "k2", 0, 0, 4)) // faixa nova no mesmo número: também recomeça
        assertEquals(3, r.audio.streams.size)
    }

    @Test
    fun pularComFluxoNovoRecomecaESeMesmoFluxoSoReancora() {
        val r = GuestRig()
        r.deliver(PartyMessage.Play("host", "k1", 0, 0, 1))
        r.deliver(PartyMessage.Seek(60_000, 0, 2))
        assertEquals(listOf(1 to 0L, 2 to 60_000L), r.audio.streams)
        r.deliver(PartyMessage.Seek(61_000, 0, 2))
        assertEquals(2, r.audio.streams.size)
    }

    @Test
    fun semRelogioNaoCorrigeNada() {
        val r = GuestRig()
        r.deliver(PartyMessage.Play("host", "k1", 0, 0, 1)); r.audio.state = AudioState.Playing
        r.g.tick(); r.g.onAudioState(AudioState.Playing)
        assertTrue(r.audio.speeds.isEmpty()); assertTrue(r.audio.skips.isEmpty())
    }

    @Test
    fun deriveVira_velocidade_ouSalto() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 10_000, r.hostTime(), 1)); r.audio.state = AudioState.Playing
        r.clock.t += 2_000 // o anfitrião está em 12 000
        r.audio.position = 12_000; r.g.tick()
        assertEquals(1f, r.audio.speeds.last(), 0.0001f)
        r.audio.position = 11_500 // 500 ms atrás: acelera um pouco
        r.g.tick()
        assertTrue(r.audio.speeds.last() > 1f && r.audio.speeds.last() <= 1.03f)
        r.audio.position = 9_000 // 3 s atrás: pula
        r.g.tick()
        assertEquals(listOf(12_000L), r.audio.skips)
        assertEquals(1f, r.audio.speeds.last(), 0.0001f)
    }

    @Test
    fun adiantadoDemaisNaoPulaParaTrasSoDesacelera() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 10_000, r.hostTime(), 1)); r.audio.state = AudioState.Playing
        r.audio.position = 14_000
        r.g.tick()
        assertTrue(r.audio.skips.isEmpty())
        assertEquals(1f - DRIFT_MAX_RATE, r.audio.speeds.last(), 0.0001f)
    }

    @Test
    fun noInicioDoAudioPulaOQueOAnfitriaoJaPassou() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 10_000, r.hostTime(), 1))
        r.clock.t += 4_000 // pré-carga demorou
        r.g.onAudioState(AudioState.Playing)
        assertEquals(listOf(14_000L), r.audio.skips)
    }

    @Test
    fun anfitriaoEsperaOsProntosEMarcaAHoraDepois() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = PartyHostController("host", c::now, tr, { k, s, id -> Launch(k, s, id).also { ls += it } }, localGuestId = "host-local")
        h.onGuestConnected("g1"); h.play("k1", 0)
        assertTrue(tr.broadcasts.none { it is PartyMessage.Start })
        h.onGuestMessage("g1", PartyMessage.Ready(1).toJson().toByteArray())
        assertTrue(tr.broadcasts.none { it is PartyMessage.Start }) // falta o do próprio anfitrião
        h.onGuestMessage("g1", PartyMessage.Ready(7).toJson().toByteArray()) // fluxo antigo não conta
        h.onGuestMessage("host-local", PartyMessage.Ready(1).toJson().toByteArray())
        assertEquals(PartyMessage.Start(0, c.t + GO_LEAD_MS, 1), tr.broadcasts.last())
    }

    @Test
    fun anfitriaoComecaSemQuemDemorouQuandoOTempoAcaba() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.play("k1", 0)
        c.t += READY_TIMEOUT_MS - 1; h.tick()
        assertTrue(tr.broadcasts.none { it is PartyMessage.Start })
        c.t += 2; h.tick()
        assertTrue(tr.broadcasts.last() is PartyMessage.Start)
    }

    @Test
    fun quemSaiNaoEsperaMais() {
        val c = Clock(); val tr = FakeTransport(); val ls = mutableListOf<Launch>()
        val h = host(c, tr, ls); h.onGuestConnected("g1"); h.play("k1", 0)
        h.onGuestLeft("g1")
        assertTrue(tr.broadcasts.last() is PartyMessage.Start)
    }

    @Test
    fun convidadoAvisaProntoQuandoOAudioEstaProntoEComecaNoStart() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, HOLD_AT, 1))
        r.audio.state = AudioState.Playing
        r.g.onAudioState(AudioState.Playing)
        assertEquals(PartyMessage.Ready(1), r.sent.last())
        assertTrue(r.audio.pausedNow); assertTrue(r.audio.skips.isEmpty())
        r.clock.t += 10_000; r.g.tick()
        assertTrue(r.audio.pausedNow) // sem Start, segue esperando
        r.deliver(PartyMessage.Start(0, r.hostTime() + 400, 1))
        r.g.tick(); assertTrue(r.audio.pausedNow)
        r.clock.t += 450; r.audio.position = 0; r.g.tick()
        assertFalse(r.audio.pausedNow); assertTrue(r.audio.skips.isEmpty())
    }

    @Test
    fun pausarSoParaMimSegueASalaEAoVoltarPulaParaAPosicaoDela() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, r.hostTime(), 1))
        r.audio.state = AudioState.Playing
        r.g.tick(); r.audio.position = 0
        r.g.pauseLocal()
        assertTrue(r.audio.pausedNow); assertTrue(r.g.isLocallyPaused)
        r.clock.t += 20_000; r.g.tick()
        assertTrue(r.audio.pausedNow); assertTrue(r.audio.skips.isEmpty()) // pausado: nada de corrigir deriva
        r.g.resumeLocal()
        assertFalse(r.audio.pausedNow); assertFalse(r.g.isLocallyPaused)
        assertEquals(1, r.audio.skips.size)
        assertTrue(r.audio.skips.single() in 19_000L..21_000L)
    }

    @Test
    fun pausaLocalSobreviveAoPlayDaSalaEAoPulo() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, r.hostTime(), 1))
        r.audio.state = AudioState.Playing
        r.g.pauseLocal()
        r.deliver(PartyMessage.Play("host", "k2", 0, r.hostTime(), 2)) // a sala passou para a próxima
        assertTrue(r.audio.pausedNow)
        r.deliver(PartyMessage.Seek(30_000, r.hostTime(), 2))
        assertTrue(r.audio.pausedNow)
    }

    @Test
    fun pausaDaSalaNaoMudaOEstadoLocal() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, r.hostTime(), 1))
        r.deliver(PartyMessage.Pause(5_000, r.hostTime()))
        assertTrue(r.audio.pausedNow); assertFalse(r.g.isLocallyPaused)
    }

    @Test
    fun audioProntoAntesDaHoraSegura_eSoltaNaHoraSemPular() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, r.hostTime() + 5_000, 1)) // começa daqui a 5 s
        r.clock.t += 3_000
        r.audio.state = AudioState.Playing
        r.g.onAudioState(AudioState.Playing)
        assertTrue(r.audio.pausedNow); assertTrue(r.audio.skips.isEmpty())
        r.g.tick() // ainda não é a hora
        assertTrue(r.audio.pausedNow)
        r.clock.t += 2_100
        r.audio.position = 0
        r.g.tick()
        assertFalse(r.audio.pausedNow); assertTrue(r.audio.skips.isEmpty())
    }

    @Test
    fun pausarEnquantoSeguraOComecoNaoSoltaDepois() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 0, r.hostTime() + 5_000, 1))
        r.audio.state = AudioState.Playing
        r.g.onAudioState(AudioState.Playing)
        r.deliver(PartyMessage.Pause(0, r.hostTime()))
        r.clock.t += 6_000
        r.g.tick()
        assertTrue(r.audio.pausedNow)
    }

    @Test
    fun pausadoNaoCorrige() {
        val r = GuestRig(); r.syncClock()
        r.deliver(PartyMessage.Play("host", "k1", 10_000, r.hostTime(), 1)); r.audio.state = AudioState.Playing
        r.deliver(PartyMessage.Pause(12_000, r.hostTime()))
        r.audio.position = 0; r.g.tick(); r.g.onAudioState(AudioState.Playing)
        assertTrue(r.audio.speeds.isEmpty()); assertTrue(r.audio.skips.isEmpty())
        assertNotNull(r.audio); assertNull(null)
    }
}
