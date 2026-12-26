// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

private class T {
    var t = 1_000_000L
    val sent = mutableListOf<Pair<String?, PartyMessage?>>() // destino (null = todos) e mensagem
    val audio = mutableListOf<ByteArray>()
    val transport = object : HostTransport {
        override fun broadcast(data: ByteArray): Int {
            if (isAudioPacket(data)) audio += data else sent += null to parsePartyMessage(String(data))
            return 1
        }
        override fun sendTo(guest: String, data: ByteArray): Boolean { sent += guest to parsePartyMessage(String(data)); return true }
    }
    val launches = mutableListOf<Triple<String, Long, Int>>()
    val closed = mutableListOf<Int>()
    val host = PartyHostController("host", { t }, transport, { k, s, id -> launches += Triple(k, s, id); AutoCloseable { closed += id } })
    fun to(dest: String?) = sent.filter { it.first == dest }.mapNotNull { it.second }
    fun lastBroadcast(): PartyMessage = to(null).last()
}

private fun entry(owner: String, key: String, title: String = "T$key") = CatalogEntry(owner, key, title, "Artista", "Álbum", 200_000)

private fun fromGuest(h: PartyHostController, guest: String, m: PartyMessage) = h.onGuestMessage(guest, m.toJson().toByteArray())

class PartyMixedLibraryTest {
    private fun room(): T {
        val r = T()
        r.host.setOwnCatalog(listOf(entry("outro", "h1"), entry("host", "h2")))
        r.host.onGuestConnected("ana")
        r.host.onGuestConnected("bia")
        fromGuest(r.host, "ana", PartyMessage.Catalog(listOf(entry("QUALQUER", "a1"), entry("ana", "a2"))))
        fromGuest(r.host, "bia", PartyMessage.Catalog(listOf(entry("bia", "b1"))))
        return r
    }

    // ---- partes do catálogo ----

    @Test
    fun catalogoGrandeViraPartesEVoltaInteiro() {
        val all = (1..750).map { entry("x", "k$it") }
        val chunks = chunkCatalog(all)
        assertEquals(3, chunks.size)
        assertEquals(listOf(true, false, false), chunks.map { it.replace })
        val store = CatalogStore()
        chunks.forEach { store.apply(parsePartyMessage(it.toJson())!! as PartyMessage.Catalog) }
        assertEquals(all, store.entries)
        store.apply(PartyMessage.Catalog(listOf(entry("x", "novo")))) // replace
        assertEquals(1, store.entries.size)
        assertEquals(1, chunkCatalog(emptyList()).size)
    }

    @Test
    fun catalogoRespeitaOLimite() {
        val store = CatalogStore(maxEntries = 5)
        store.apply(PartyMessage.Catalog((1..10).map { entry("x", "k$it") }))
        assertEquals(5, store.entries.size)
    }

    // ---- mistura ----

    @Test
    fun anfitriaoJuntaOsCatalogosEForcaODono() {
        val r = room()
        val all = r.host.allEntries()
        assertEquals(setOf("h1", "h2", "a1", "a2", "b1"), all.map { it.trackKey }.toSet())
        // o convidado não consegue se passar por outro dono
        assertEquals(setOf("ana"), all.filter { it.trackKey in setOf("a1", "a2") }.map { it.ownerId }.toSet())
        assertEquals(setOf("host"), all.filter { it.trackKey in setOf("h1", "h2") }.map { it.ownerId }.toSet())
        val broadcast = r.to(null).filterIsInstance<PartyMessage.Catalog>().last()
        assertTrue(broadcast.entries.size >= 1)
    }

    @Test
    fun faixaDeConvidadoTocaPedindoAoDonoERepassaOAudio() {
        val r = room()
        assertTrue(r.host.request("ana", "a2"))
        assertTrue(r.launches.isEmpty()) // o anfitrião não transmite faixa de outro
        val src = r.to("ana").filterIsInstance<PartyMessage.Source>().last()
        assertEquals("a2", src.trackKey); assertEquals(0L, src.startMs)
        val play = r.lastBroadcast() as PartyMessage.Play
        assertEquals("ana", play.ownerId); assertEquals(src.stream, play.stream)

        val pkt = AudioPacket.Frame(src.stream, 0, 0, 23, ByteArray(100) { 1 }).encode()
        r.host.onGuestMessage("ana", pkt)
        assertEquals(1, r.audio.size) // repassou para todos
        r.host.onGuestMessage("bia", pkt) // quem não é a origem não injeta áudio
        r.host.onGuestMessage("ana", AudioPacket.Frame(src.stream + 5, 0, 0, 23, ByteArray(100)).encode()) // fluxo errado
        assertEquals(1, r.audio.size)
    }

    @Test
    fun faixaDoAnfitriaoUsaOLancadorLocal() {
        val r = room()
        r.host.request("host", "h2")
        assertEquals(listOf(Triple("h2", 0L, 1)), r.launches)
        assertEquals("host", (r.lastBroadcast() as PartyMessage.Play).ownerId)
        r.host.onGuestMessage("ana", AudioPacket.Frame(1, 0, 0, 23, ByteArray(50)).encode())
        assertTrue(r.audio.isEmpty()) // quem não é a origem não repassa
    }

    @Test
    fun pedidoInvalidoERecusado() {
        val r = room()
        assertFalse(r.host.request("ana", "nao-existe"))
        assertFalse(r.host.request("fantasma", "a1"))
        assertTrue(r.launches.isEmpty())
        assertTrue(r.to("ana").none { it is PartyMessage.Source })
    }

    @Test
    fun convidadoPedeFaixaPorMensagem() {
        val r = room()
        fromGuest(r.host, "bia", PartyMessage.Request("ana", "a1"))
        assertEquals("a1", r.to("ana").filterIsInstance<PartyMessage.Source>().last().trackKey)
    }

    // ---- pedido numa posição da fila ----

    @Test
    fun pedidoEntraNaPosicaoPedidaEForaDoLimiteVaiParaOFim() {
        val r = room()
        r.host.request("host", "h2")
        r.host.request("ana", "a1"); r.host.request("bia", "b1")
        r.host.request("ana", "a2", 0)
        assertEquals(listOf("a2", "a1", "b1"), r.host.queueItems().map { it.trackKey })
        r.host.request("bia", "b1", 99)
        assertEquals("b1", r.host.queueItems().last().trackKey)
        r.host.request("host", "h1", -1)
        assertEquals("h1", r.host.queueItems().last().trackKey)
    }

    @Test
    fun convidadoSoMexeNaOrdemDoPedidoQuandoPodeControlar() {
        val r = room() // 3 pessoas, sem controle geral: o convidado não reordena
        r.host.request("host", "h2")
        r.host.request("ana", "a1")
        fromGuest(r.host, "bia", PartyMessage.Request("bia", "b1", 0))
        assertEquals(listOf("a1", "b1"), r.host.queueItems().map { it.trackKey }) // foi para o fim
        r.host.setGuestControl(true)
        fromGuest(r.host, "bia", PartyMessage.Request("ana", "a2", 0))
        assertEquals(listOf("a2", "a1", "b1"), r.host.queueItems().map { it.trackKey })
    }

    @Test
    fun pedidoComPosicaoViajaNaMensagem() {
        val m = PartyMessage.Request("ana", "a1", 0)
        assertEquals(m, parsePartyMessage(m.toJson()))
        assertEquals(PartyMessage.Request("ana", "a1"), parsePartyMessage(PartyMessage.Request("ana", "a1").toJson()))
        assertTrue(!PartyMessage.Request("ana", "a1").toJson().contains("\"i\""))
    }

    // ---- foto de perfil ----

    @Test
    fun fotoVaiAoAnfitriaoEATodosEAquemEntraDepois() {
        val r = room()
        val photos = mutableListOf<Pair<String, Int>>()
        fromGuest(r.host, "ana", PartyMessage.Photo("bia", ByteArray(10) { 1 })) // o dono vem da conexão: vira a da Ana
        val sent = r.to(null).filterIsInstance<PartyMessage.Photo>().last()
        assertEquals("ana", sent.ownerId)
        r.host.setOwnPhoto(ByteArray(5) { 2 })
        assertEquals("host", r.to(null).filterIsInstance<PartyMessage.Photo>().last().ownerId)
        r.host.onGuestConnected("caio")
        val replay = r.to("caio").filterIsInstance<PartyMessage.Photo>().map { it.ownerId }.toSet()
        assertEquals(setOf("ana", "host"), replay)
        photos.clear()
    }

    @Test
    fun fotoVaziaOuGrandeDemaisERecusada() {
        val r = room()
        fromGuest(r.host, "ana", PartyMessage.Photo("ana", ByteArray(0)))
        fromGuest(r.host, "ana", PartyMessage.Photo("ana", ByteArray(MAX_PHOTO_BYTES + 1)))
        assertTrue(r.to(null).none { it is PartyMessage.Photo })
    }

    @Test
    fun fotoViajaNaMensagem() {
        val m = PartyMessage.Photo("ana", byteArrayOf(1, 2, 3))
        assertEquals(m, parsePartyMessage(m.toJson()))
    }

    // ---- fila ----

    @Test
    fun segundoPedidoVaiParaAFilaEAvancaQuandoAcaba() {
        val r = room()
        r.host.request("host", "h2")
        r.host.request("ana", "a1"); r.host.request("bia", "b1")
        assertEquals(listOf(QueueItem("ana", "a1"), QueueItem("bia", "b1")), r.host.queueItems())
        assertEquals(r.host.queueItems(), (r.to(null).filterIsInstance<PartyMessage.Queue>().last()).items)

        r.host.onTrackEnded()
        assertEquals(listOf(QueueItem("bia", "b1")), r.host.queueItems())
        assertEquals("a1", r.to("ana").filterIsInstance<PartyMessage.Source>().last().trackKey)
        assertTrue(r.closed.contains(1)) // o fluxo da faixa anterior foi fechado
        r.host.onTrackEnded()
        assertEquals("b1", r.to("bia").filterIsInstance<PartyMessage.Source>().last().trackKey)
        r.host.onTrackEnded() // fila vazia: para
        assertTrue(r.host.queueItems().isEmpty())
        assertEquals(PartyMessage.SourceStop, r.to("bia").last())
    }

    @Test
    fun quemSaiLevaCatalogoEFilaEPassaParaAProxima() {
        val r = room()
        r.host.request("ana", "a1")        // tocando, dono ana
        r.host.request("bia", "b1")        // fila
        r.host.request("ana", "a2")        // fila
        r.host.onGuestLeft("ana")
        assertTrue(r.host.allEntries().none { it.ownerId == "ana" })
        assertEquals(emptyList<QueueItem>(), r.host.queueItems()) // b1 virou a atual
        assertEquals("b1", r.to("bia").filterIsInstance<PartyMessage.Source>().last().trackKey)
        assertEquals("bia", (r.lastBroadcast().let { b -> r.to(null).filterIsInstance<PartyMessage.Play>().last() }).ownerId)
    }

    @Test
    fun saidaDeQuemNaoEstavaNaSalaNaoFazNada() {
        val r = room()
        val before = r.sent.size
        r.host.onGuestLeft("fantasma")
        assertEquals(before, r.sent.size)
    }

    @Test
    fun convidadoSegurandoOComecoAvisaParaABarraEsperar() {
        val holding = mutableListOf<Boolean>()
        val sent = mutableListOf<PartyMessage>()
        var t = 1_000L
        val g = PartyGuestController(
            "ana", "Ana", { t }, { sent += parsePartyMessage(String(it))!!; true }, FakeAudio2(),
            onHolding = { holding += it },
        )
        g.onMessage(PartyMessage.Pong("host", 1_000L, 1_000L).toJson().toByteArray()) // relógio comum
        g.onMessage(PartyMessage.Play("host", "k1", 0, HOLD_AT, 7).toJson().toByteArray())
        g.onAudioState(AudioState.Playing) // pré-carga pronta, começo ainda segurado
        assertEquals(listOf(true), holding)
        assertTrue(PartyMessage.Ready(7) in sent)
        g.onMessage(PartyMessage.Start(0, 1_500L, 7).toJson().toByteArray())
        t = 2_000L // passou a hora marcada
        g.tick()
        assertEquals(listOf(true, false), holding)
    }

    // ---- convidado ----

    @Test
    fun convidadoPublicaCatalogoPedeEVira_origem() {
        val sent = mutableListOf<PartyMessage>()
        val launched = mutableListOf<Triple<String, Long, Int>>()
        val closed = mutableListOf<Int>()
        val catalogs = mutableListOf<List<CatalogEntry>>()
        val queues = mutableListOf<List<QueueItem>>()
        val g = PartyGuestController(
            "ana", "Ana", { 1L }, { sent += parsePartyMessage(String(it))!!; true }, FakeAudio2(),
            launcher = { k, s, id -> launched += Triple(k, s, id); AutoCloseable { closed += id } },
            onCatalog = { catalogs += it }, onQueue = { queues += it },
        )
        g.publishCatalog((1..350).map { entry("QUALQUER", "k$it") })
        assertEquals(2, sent.size) // duas partes
        assertEquals(setOf("ana"), sent.flatMap { (it as PartyMessage.Catalog).entries }.map { it.ownerId }.toSet())
        g.request("bia", "b1")
        assertEquals(PartyMessage.Request("bia", "b1"), sent.last())

        g.onMessage(PartyMessage.Source("k5", 0, 3).toJson().toByteArray())
        g.onMessage(PartyMessage.Source("k6", 9_000, 4).toJson().toByteArray()) // novo: fecha o anterior
        assertEquals(listOf(Triple("k5", 0L, 3), Triple("k6", 9_000L, 4)), launched)
        assertEquals(listOf(3), closed)
        g.onMessage(PartyMessage.SourceStop.toJson().toByteArray())
        assertEquals(listOf(3, 4), closed)

        g.onMessage(PartyMessage.Catalog(listOf(entry("bia", "b1"))).toJson().toByteArray())
        assertEquals(listOf("b1"), catalogs.last().map { it.trackKey })
        g.onMessage(PartyMessage.Queue(listOf(QueueItem("bia", "b1"))).toJson().toByteArray())
        assertEquals(listOf(QueueItem("bia", "b1")), queues.last())

        g.onMessage(PartyMessage.Source("k7", 0, 5).toJson().toByteArray())
        g.close()
        assertEquals(listOf(3, 4, 5), closed)
    }

    @Test
    fun semLancadorOPedidoDeOrigemEIgnorado() {
        val g = PartyGuestController("ana", "Ana", { 1L }, { true }, FakeAudio2())
        g.onMessage(PartyMessage.Source("k", 0, 1).toJson().toByteArray()) // não deve quebrar
        g.close()
    }

    @Test
    fun streamNoPacoteFicaNaPosicaoCerta() {
        // o anfitrião lê o número do fluxo no byte 1 do pacote: conferir o formato
        val bytes = AudioPacket.Frame(0x01020304, 9, 0, 23, ByteArray(10)).encode()
        assertEquals(0x01020304, ByteBuffer.wrap(bytes).getInt(1))
    }

    // ---- ordem da fila ----

    private fun lastQueue(r: T) = r.to(null).filterIsInstance<PartyMessage.Queue>().last().items.map { it.trackKey }

    @Test
    fun anfitriaoMudaAOrdemDaFila() {
        val r = room()
        r.host.request("host", "h2"); r.host.request("ana", "a2"); r.host.request("bia", "b1")
        assertEquals(listOf("a2", "b1"), lastQueue(r))
        r.host.moveQueued(0, 1)
        assertEquals(listOf("b1", "a2"), lastQueue(r))
        r.host.moveQueued(5, 0) // fora da fila: nada muda
        assertEquals(listOf("b1", "a2"), lastQueue(r))
    }

    @Test
    fun convidadoSoMudaAFilaComDuasPessoas() {
        val three = room()
        three.host.request("host", "h2"); three.host.request("ana", "a2"); three.host.request("bia", "b1")
        fromGuest(three.host, "ana", PartyMessage.MoveQueued(0, 1))
        assertEquals(listOf("a2", "b1"), lastQueue(three)) // 3 pessoas: só o anfitrião

        val two = T()
        two.host.setOwnCatalog(listOf(entry("host", "h1"), entry("host", "h2"), entry("host", "h3")))
        two.host.onGuestConnected("ana")
        two.host.request("host", "h1"); two.host.request("host", "h2"); two.host.request("host", "h3")
        fromGuest(two.host, "ana", PartyMessage.MoveQueued(0, 1))
        assertEquals(listOf("h3", "h2"), lastQueue(two))
    }

    @Test
    fun anfitriaoRemoveDaFilaEIgnoraPosicaoForaDela() {
        val r = room()
        r.host.request("host", "h2"); r.host.request("ana", "a2"); r.host.request("bia", "b1")
        assertEquals(listOf("a2", "b1"), lastQueue(r))
        r.host.removeQueued(0)
        assertEquals(listOf("b1"), lastQueue(r))
        r.host.removeQueued(7) // fora da fila: nada muda
        assertEquals(listOf("b1"), lastQueue(r))
    }

    @Test
    fun convidadoSoRemoveDaFilaComDuasPessoas() {
        val three = room()
        three.host.request("host", "h2"); three.host.request("ana", "a2"); three.host.request("bia", "b1")
        fromGuest(three.host, "ana", PartyMessage.RemoveQueued(0))
        assertEquals(listOf("a2", "b1"), lastQueue(three)) // 3 pessoas: só o anfitrião

        val two = T()
        two.host.setOwnCatalog(listOf(entry("host", "h1"), entry("host", "h2"), entry("host", "h3")))
        two.host.onGuestConnected("ana")
        two.host.request("host", "h1"); two.host.request("host", "h2"); two.host.request("host", "h3")
        fromGuest(two.host, "ana", PartyMessage.RemoveQueued(0))
        assertEquals(listOf("h3"), lastQueue(two))
    }

    @Test
    fun interruptorDoAnfitriaoLiberaPularMoverERemoverComTresPessoas() {
        val r = room()
        r.host.request("host", "h2"); r.host.request("ana", "a2"); r.host.request("bia", "b1")
        r.host.setGuestControl(true)
        assertTrue(PartyMessage.Settings(true) in r.to(null)) // todos ficam sabendo
        fromGuest(r.host, "ana", PartyMessage.MoveQueued(0, 1))
        assertEquals(listOf("b1", "a2"), lastQueue(r))
        fromGuest(r.host, "ana", PartyMessage.RemoveQueued(0))
        assertEquals(listOf("a2"), lastQueue(r))
        r.host.setGuestControl(false)
        fromGuest(r.host, "ana", PartyMessage.RemoveQueued(0))
        assertEquals(listOf("a2"), lastQueue(r)) // de volta à regra: 3 pessoas, só o anfitrião
    }

    @Test
    fun votosParaPularSaoAvisadosEZeramQuandoAFaixaMuda() {
        val r = room()
        r.host.request("ana", "a1"); r.host.request("bia", "b1")
        fromGuest(r.host, "ana", PartyMessage.Control(ControlAction.SKIP))
        assertEquals(PartyMessage.SkipVotes(1, 2), r.to(null).filterIsInstance<PartyMessage.SkipVotes>().last())
        fromGuest(r.host, "ana", PartyMessage.Control(ControlAction.SKIP)) // o mesmo voto não conta de novo
        assertEquals(1, r.to(null).filterIsInstance<PartyMessage.SkipVotes>().size)
        fromGuest(r.host, "bia", PartyMessage.Control(ControlAction.SKIP)) // maioria: pula e zera
        assertEquals(PartyMessage.SkipVotes(0, 0), r.to(null).filterIsInstance<PartyMessage.SkipVotes>().last())
    }

    // ---- capas ----

    @Test
    fun anfitriaoPedeAoDonoACapaDaFaixaQueTocaEDaFilaERepassaATodos() {
        val r = room()
        r.host.request("ana", "a2"); r.host.request("bia", "b1")
        assertTrue(PartyMessage.NeedCover("a2") in r.to("ana"))
        assertTrue(PartyMessage.NeedCover("b1") in r.to("bia"))
        val png = byteArrayOf(9, 8, 7)
        fromGuest(r.host, "ana", PartyMessage.Cover("QUALQUER", "a2", png)) // o dono vem da conexão
        val cover = r.to(null).filterIsInstance<PartyMessage.Cover>().single()
        assertEquals(PartyMessage.Cover("ana", "a2", png), cover)
    }

    @Test
    fun saltarNaFilaTocaAEscolhidaDeUmaVezSemPassarPelasDoMeio() {
        val r = room()
        r.host.request("ana", "a1")
        listOf("a2" to "ana", "b1" to "bia", "h1" to "host", "h2" to "host").forEach { (k, o) -> r.host.request(o, k) }
        val plays = r.launches.size
        val playMessages = r.to(null).count { it is PartyMessage.Play }
        r.host.jumpTo(3) // a2, b1 saem sem tocar; h1 toca
        assertEquals(plays + 1, r.launches.size) // um fluxo de áudio novo só
        assertEquals(playMessages + 1, r.to(null).count { it is PartyMessage.Play })
        assertEquals(listOf(QueueItem("host", "h2")), r.host.queueItems())
        assertEquals(QueueItem("host", "h2"), (r.to(null).filterIsInstance<PartyMessage.Queue>().last()).items.single())
    }

    @Test
    fun saltoMaiorQueAFilaOuZeroNaoFazNada() {
        val r = room()
        r.host.request("ana", "a1"); r.host.request("bia", "b1")
        val plays = r.launches.size
        r.host.jumpTo(0); r.host.jumpTo(5)
        assertEquals(plays, r.launches.size)
        assertEquals(listOf(QueueItem("bia", "b1")), r.host.queueItems())
    }

    @Test
    fun convidadoSoSaltaComDuasPessoasOuComControleLiberado() {
        val three = room()
        three.host.request("ana", "a1"); three.host.request("bia", "b1"); three.host.request("host", "h1")
        fromGuest(three.host, "ana", PartyMessage.Control(ControlAction.JUMP, 2)) // 3 pessoas: recusado
        assertEquals(2, three.host.queueItems().size)

        val two = T()
        two.host.setOwnCatalog(listOf(entry("outro", "h1"), entry("host", "h2")))
        two.host.onGuestConnected("ana")
        fromGuest(two.host, "ana", PartyMessage.Catalog(listOf(entry("ana", "a1"), entry("ana", "a2"))))
        two.host.request("ana", "a1"); two.host.request("host", "h1"); two.host.request("ana", "a2")
        fromGuest(two.host, "ana", PartyMessage.Control(ControlAction.JUMP, 2)) // 2 pessoas: vale
        assertTrue(two.host.queueItems().isEmpty())
    }

    @Test
    fun capasDaFilaToda_PedidasAosPoucos_ComVagaLiberadaPorCapaOuPorSemCapa() {
        val r = T()
        r.host.onGuestConnected("ana")
        fromGuest(r.host, "ana", PartyMessage.Catalog((1..40).map { entry("ana", "m$it") }))
        (1..40).forEach { r.host.request("ana", "m$it") } // m1 toca, m2..m40 na fila (o Mix manda centenas)
        fun asked() = r.to("ana").filterIsInstance<PartyMessage.NeedCover>().map { it.trackKey }.toSet()
        assertEquals(COVER_IN_FLIGHT, asked().size) // não pede tudo de uma vez
        assertTrue("m1" in asked() && "m40" !in asked())
        fromGuest(r.host, "ana", PartyMessage.Cover("ana", "m1", byteArrayOf(1)))
        assertEquals(COVER_IN_FLIGHT + 1, asked().size) // chegou uma: pede a seguinte
        fromGuest(r.host, "ana", PartyMessage.Cover("ana", "m2", ByteArray(0))) // "sem capa" também libera a vaga
        assertEquals(COVER_IN_FLIGHT + 2, asked().size)
        assertTrue(r.to(null).filterIsInstance<PartyMessage.Cover>().none { it.data.isEmpty() }) // o vazio não vai aos outros
    }

    @Test
    fun convidadoQueExploraBibliotecaRecebeCapasPedidasAoDono_ECacheadasVaoDireto() {
        val r = room()
        fromGuest(r.host, "bia", PartyMessage.WantCovers(listOf(QueueItem("ana", "a2"), QueueItem("ana", "a3"))))
        assertTrue(PartyMessage.NeedCover("a2") in r.to("ana")) // a faixa não está na fila, mas foi pedida ao dono
        val png = byteArrayOf(5, 6)
        fromGuest(r.host, "ana", PartyMessage.Cover("ana", "a2", png))
        assertEquals(PartyMessage.Cover("ana", "a2", png), r.to(null).filterIsInstance<PartyMessage.Cover>().single())
        // Quem pergunta depois recebe só ele, sem pedir de novo ao dono.
        val asked = r.to("ana").filterIsInstance<PartyMessage.NeedCover>().size
        fromGuest(r.host, "ana", PartyMessage.WantCovers(listOf(QueueItem("ana", "a2"))))
        assertEquals(asked, r.to("ana").filterIsInstance<PartyMessage.NeedCover>().size)
        fromGuest(r.host, "bia", PartyMessage.WantCovers(listOf(QueueItem("ana", "a2"))))
        assertEquals(PartyMessage.Cover("ana", "a2", png), r.to("bia").filterIsInstance<PartyMessage.Cover>().last())
    }

    @Test
    fun pedidoDeCapaDeQuemNaoEstaNaSalaOuDeDonoAusenteEIgnorado() {
        val r = room()
        fromGuest(r.host, "intruso", PartyMessage.WantCovers(listOf(QueueItem("ana", "a2"))))
        fromGuest(r.host, "bia", PartyMessage.WantCovers(listOf(QueueItem("fantasma", "x1"))))
        assertTrue(r.sent.none { it.second is PartyMessage.NeedCover })
    }

    @Test
    fun capaQueNinguemPediuOuGrandeDemaisEhIgnorada() {
        val r = room()
        r.host.request("ana", "a2")
        fromGuest(r.host, "bia", PartyMessage.Cover("bia", "b1", byteArrayOf(1))) // b1 não está na fila
        fromGuest(r.host, "ana", PartyMessage.Cover("ana", "a2", ByteArray(MAX_COVER_BYTES + 1)))
        assertTrue(r.to(null).none { it is PartyMessage.Cover })
    }

    @Test
    fun convidadoNovoRecebeAsCapasGuardadasEFaixaQueSaiuDaFilaEsquece() {
        val r = room()
        r.host.request("ana", "a2"); r.host.request("bia", "b1")
        fromGuest(r.host, "bia", PartyMessage.Cover("bia", "b1", byteArrayOf(5)))
        r.host.onGuestConnected("caio")
        assertEquals(PartyMessage.Cover("bia", "b1", byteArrayOf(5)), r.to("caio").filterIsInstance<PartyMessage.Cover>().single())
        r.host.onTrackEnded() // b1 passa a tocar; a2 saiu
        r.host.onTrackEnded() // acabou a fila
        r.host.onGuestConnected("dani")
        assertTrue(r.to("dani").none { it is PartyMessage.Cover })
    }

    @Test
    fun capaDeFaixaDoAnfitriaoPedeAoApp() {
        val asked = mutableListOf<String>()
        val covers = mutableListOf<Triple<String, String, Int>>()
        val t = T()
        val h = PartyHostController("host", { t.t }, t.transport, { _, _, _ -> AutoCloseable { } }, onNeedOwnCover = { asked += it }, onCover = { o, k, d -> covers += Triple(o, k, d.size) })
        h.setOwnCatalog(listOf(entry("host", "h1")))
        h.request("host", "h1")
        assertEquals(listOf("h1"), asked)
        h.onOwnCover("h1", byteArrayOf(1, 2))
        assertEquals(PartyMessage.Cover("host", "h1", byteArrayOf(1, 2)), t.lastBroadcast())
        assertTrue(covers.isEmpty()) // a minha capa o player daqui lê do próprio aparelho
    }
}

private class FakeAudio2 : PartyAudioOut {
    override val state = AudioState.Idle
    override fun startStream(id: Int, positionMs: Long) = Unit
    override fun onPacket(bytes: ByteArray) = Unit
    override fun positionMs() = 0L
    override fun skipBefore(positionMs: Long) = Unit
    override fun setSpeed(speed: Float) = Unit
    override fun setPaused(paused: Boolean) = Unit
}
