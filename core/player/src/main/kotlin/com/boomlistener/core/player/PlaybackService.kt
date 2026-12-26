// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.player

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Serviço que toca a música de verdade. O Media3 cuida sozinho da notificação,
 * dos controles na tela de bloqueio, dos botões do fone Bluetooth e do Android Auto.
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val scope = MainScope()
    private lateinit var mixer: VolumeMixer
    /** Ganho ReplayGain (dB) da música atual, lido das tags; null = sem tag. */
    private var trackGainDb: Float? = null
    /** Quando a música pausou porque o fone saiu (null = não foi isso). */
    private var pausedByHeadphonesAt: Long? = null
    private var exo: ExoPlayer? = null
    /** O player normal da sessão (o `exo` com fade), para voltar a ele quando a sala fechar. */
    private var normalPlayer: Player? = null
    /** O player da sala, enquanto há sala aberta (a sessão aponta para ele). */
    private var roomPlayer: RoomPlayer? = null
    /** Fechar o processo do app ao terminar (tirado dos recentes com a opção ligada). */
    private var closeAppOnDestroy = false

    // Transição entre músicas: o volume acompanha o ponto da música (sobe no
    // começo e desce no fim) enquanto toca.
    private val transitionTick = object : Runnable {
        override fun run() {
            updateTransition()
            if (exo?.isPlaying == true) tickHandler.postDelayed(this, TRANSITION_TICK_MS)
        }
    }

    private fun updateTransition() {
        if (!::mixer.isInitialized) return
        val player = exo ?: return
        val seconds = PlaybackSettingsData.internalGet(this).prefs.value.transitionSeconds
        mixer.transition = transitionVolume(player.currentPosition, player.duration, seconds)
    }

    /**
     * Timer para dormir: na hora marcada, o som vai sumindo (3 s) e pausa; no
     * modo "fim da música", pausa quando a música atual acaba.
     */
    private suspend fun runSleepTimer(timer: SleepTimer?) {
        val player = exo ?: return
        player.pauseAtEndOfMediaItems = timer?.endOfTrack == true
        val endsAt = timer?.endsAtMs ?: return
        delay((endsAt - System.currentTimeMillis()).coerceAtLeast(0))
        mixer.fadeTo(0f, SLEEP_FADE_MS) {
            player.pause()
            mixer.setFade(1f)
        }
        PlaybackSettingsData.internalGet(this).cancelSleepTimer()
    }

    // "Mais ouvidas": decide o que conta (PlayCountTracker) e avisa o app.
    private val playCounter = PlayCountTracker()
    private var currentPlay: CountedPlay? = null
    private val tickHandler = Handler(Looper.getMainLooper())

    // Lembrar onde parou: a fila e o ponto da música vão para um arquivo.
    private lateinit var snapshots: PlaybackSnapshotStore
    private var ticksSinceSave = 0
    private val saveSoon = Runnable { saveSnapshot() }

    private val tick = object : Runnable {
        override fun run() {
            reportIfCounted()
            // Tocando: guarda o ponto da música a cada ~5 s.
            if (++ticksSinceSave >= 5) {
                ticksSinceSave = 0
                saveSnapshot()
            }
            if (exo?.isPlaying == true) tickHandler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        snapshots = PlaybackSnapshotStore(this)
        // MP3 e AAC (.aac) sem índice: pular para um ponto da música usa a taxa
        // de bits constante (sem isso, arrastar a barra caía no lugar errado ou nem ia).
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        val settings = PlaybackSettingsData.internalGet(this)
        val player = ExoPlayer.Builder(this)
            // Saída de som com o "sem pausa entre faixas" desligável (Ajustes → Reprodução).
            .setRenderersFactory(BoomRenderersFactory(this) { settings.prefs.value.gapless })
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            // "true": pausa quando outro app toca som (ligação, vídeo…) e volta depois.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            // Pausa quando o fone é desconectado.
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                // Ordem de embaralhamento neutra: o app embaralha a fila ele
                // mesmo (ShuffleState), então o player nunca reordena nada.
                setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
            }

        player.addListener(object : Player.Listener {
            // Arquivo que o aparelho não toca (WMA, AIFF, DSD, ALAC…): pula para a
            // próxima, em vez de parar tudo. O aviso na tela vem do controller.
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode !in UNSUPPORTED_FORMAT_ERRORS) return
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val item = mediaItem ?: return
                // O que faltava ouvir da música que saiu vai para o resumo antes de começar a nova.
                reportListenedTime(minMs = 1)
                currentPlay = playOf(player, item.mediaId)
                playCounter.start(
                    key = item.mediaId,
                    durationMs = player.duration.takeIf { it > 0 } ?: 0L,
                    chosen = ChosenSongSignal.consume(item.mediaId),
                    shuffle = player.shuffleModeEnabled,
                    isPlaying = player.isPlaying,
                    nowMs = SystemClock.elapsedRealtime(),
                )
            }

            // ReplayGain: as tags da música nova chegam com as faixas dela.
            override fun onTracksChanged(tracks: Tracks) {
                trackGainDb = replayGainDb(gainTagsOf(tracks))
                applyReplayGain()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Pausou porque o fone saiu: lembra, para voltar a tocar quando ele reconectar.
                pausedByHeadphonesAt = if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    SystemClock.elapsedRealtime()
                } else {
                    null
                }
                // Timer "fim da música": pausou sozinho no fim da música, missão cumprida.
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    PlaybackSettingsData.internalGet(this@PlaybackService).cancelSleepTimer()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                tickHandler.removeCallbacks(transitionTick)
                if (isPlaying) tickHandler.post(transitionTick)
                playCounter.setPlaying(isPlaying, SystemClock.elapsedRealtime())
                tickHandler.removeCallbacks(tick)
                if (isPlaying) tickHandler.post(tick) else reportIfCounted(minListenedMs = 1)
                scheduleSave()
            }

            override fun onEvents(player: Player, events: Player.Events) {
                // Fila, música atual ou repetição mudaram: guarda (agrupando mudanças seguidas).
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_POSITION_DISCONTINUITY,
                    )
                ) {
                    scheduleSave()
                }
            }
        })

        // Abriu o app de novo: volta a fila e o ponto onde parou, pausado.
        snapshots.read()?.let { restore(player, it) }

        // Ajustes de reprodução: fade ao tocar/pausar, transição entre músicas,
        // velocidade e timer para dormir (o mesmo `settings` do gapless, lá em cima).
        mixer = VolumeMixer(player, tickHandler)
        val sessionPlayer = FadingPlayer(player, mixer) { settings.prefs.value.fadeOnPlayPause }
        exo = player
        normalPlayer = sessionPlayer
        scope.launch {
            settings.prefs.collect { prefs ->
                player.setPlaybackSpeed(prefs.speed)
                updateTransition()
                applyReplayGain()
            }
        }
        scope.launch { settings.sleepTimer.collectLatest { timer -> runSleepTimer(timer) } }
        getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(headphonesCallback, tickHandler)

        val builder = MediaSession.Builder(this, sessionPlayer)
        openAppIntent()?.let { builder.setSessionActivity(it) }
        mediaSession = builder.build()
        // Sala de "ouvir junto" aberta: a sessão (mini player, player cheio, notificação) passa a mostrar a sala.
        scope.launch {
            RoomPlaybackHooks.source.collectLatest { source ->
                if (source == null) applyRoom(RoomPlayerState()) else source.state.collect(::applyRoom)
            }
        }
        // O ícone do app (e não o círculo com "play" padrão do Media3) na notificação e nos controles de mídia.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification_player) },
        )

        // Saída de som escolhida na tela "Dispositivos" (null = o sistema decide).
        val outputs = AudioOutputsData.internalGet(this)
        // collectLatest + espera curta: trocar várias vezes seguidas aplica só a
        // última escolha, e sempre com o aparelho lido na hora (o objeto antigo
        // pode não valer mais depois que o Android refaz as rotas).
        scope.launch {
            outputs.preferred.collectLatest { id ->
                delay(OUTPUT_SWITCH_DELAY_MS)
                player.setPreferredAudioDevice(id?.let(outputs::deviceInfo))
            }
        }
    }

    /** Aponta a sessão para a sala enquanto ela está aberta, e de volta ao player normal quando fecha. */
    // Foco de áudio da sala: o ExoPlayer cuida disso no solo, mas o som da sala sai de um AudioTrack próprio e não pedia
    // foco, então uma ligação ou outro app tocando não pausava a música. Perder o foco pausa só neste aparelho.
    private var roomFocus: AudioFocusRequest? = null
    private var roomHeard = false // a sala está tocando neste aparelho (último estado)
    private var roomFocusLost = false // pausei por perda temporária: volto quando o foco voltar
    private val roomFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val source = RoomPlaybackHooks.source.value ?: return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (roomFocusLost) { roomFocusLost = false; source.setLocalPaused(false) }
            AudioManager.AUDIOFOCUS_LOSS -> { roomFocusLost = false; source.setLocalPaused(true); abandonRoomFocus() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (roomHeard) { roomFocusLost = true; source.setLocalPaused(true) }
            }
        }
    }

    private fun updateRoomFocus(state: RoomPlayerState) {
        roomHeard = state.active && state.isPlaying
        val manager = getSystemService(AudioManager::class.java) ?: return
        if (state.active && state.isPlaying) {
            if (roomFocus != null) return
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(roomFocusListener, tickHandler)
                .build()
            if (manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) roomFocus = request
        } else if (!state.active || !roomFocusLost) {
            abandonRoomFocus()
        }
    }

    private fun abandonRoomFocus() {
        val request = roomFocus ?: return
        roomFocus = null
        roomFocusLost = false
        getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
    }

    private fun applyRoom(state: RoomPlayerState) {
        trackRoomListening(state)
        updateRoomFocus(state)
        val session = mediaSession ?: return
        if (state.active) {
            val source = RoomPlaybackHooks.source.value ?: return
            val room = roomPlayer ?: RoomPlayer(Looper.getMainLooper(), source).also { roomPlayer = it }
            if (session.player !== room) {
                exo?.pause() // a música da biblioteca não toca junto com a sala
                session.player = room
            }
            room.update(state)
        } else if (roomPlayer != null) {
            roomPlayer = null
            normalPlayer?.let { session.player = it }
        }
    }

    // Escuta na sala: o som da sala não passa pelo ExoPlayer, então as reproduções dele são contadas aqui, com as mesmas
    // regras do solo (PlayCountTracker). Só músicas desta biblioteca (a das outras pessoas não existe aqui).
    private val roomCounter = PlayCountTracker()
    private var roomPlay: CountedPlay? = null
    private var roomKey: String? = null
    private var roomPlaying = false
    private val roomTick = object : Runnable {
        override fun run() {
            reportRoom()
            if (roomPlaying) tickHandler.postDelayed(this, 1_000)
        }
    }

    private fun trackRoomListening(state: RoomPlayerState) {
        val first = state.items.firstOrNull()
        val key = first?.item?.uri?.takeIf { state.active && !it.startsWith("party:") }
        val playing = key != null && state.isPlaying && !state.buffering
        val now = SystemClock.elapsedRealtime()
        if (key != roomKey) {
            reportRoom(minListenedMs = 1) // o que faltava da música que saiu
            roomKey = key
            roomPlay = if (key != null && first != null) {
                CountedPlay(key, first.item.title, first.item.artist, first.item.album, System.currentTimeMillis())
            } else null
            if (key != null && first != null) {
                roomCounter.start(key, first.durationMs, chosen = true, shuffle = false, isPlaying = playing, nowMs = now)
            }
        }
        if (key != null) roomCounter.setPlaying(playing, now)
        if (playing != roomPlaying) {
            roomPlaying = playing
            tickHandler.removeCallbacks(roomTick)
            if (playing) tickHandler.post(roomTick) else reportRoom(minListenedMs = 1)
        }
    }

    private fun reportRoom(minListenedMs: Long = LISTENED_TIME_STEP_MS) {
        val play = roomPlay ?: return
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        roomCounter.checkListened(now)?.let { PlaybackHooks.onListened?.invoke(play.copy(timestampMs = wall)) }
        roomCounter.check(now)?.let { PlaybackHooks.onPlayCounted?.invoke(play.copy(timestampMs = wall)) }
        val ms = roomCounter.takeListenedMs(now, minListenedMs)
        if (ms > 0) PlaybackHooks.onListenedTime?.invoke(ListenedTime(play, ms, wall))
    }

    private fun reportIfCounted(minListenedMs: Long = LISTENED_TIME_STEP_MS) {
        val player = exo ?: return
        val now = SystemClock.elapsedRealtime()
        // Histórico (toda música ouvida 30 s) e "mais ouvidas" (com as regras do aleatório).
        playCounter.checkListened(now)?.let { key -> playOf(player, key)?.let { PlaybackHooks.onListened?.invoke(it) } }
        playCounter.check(now)?.let { key -> playOf(player, key)?.let { PlaybackHooks.onPlayCounted?.invoke(it) } }
        reportListenedTime(minListenedMs)
    }

    /** Resumo diário: avisa o tempo ouvido (de verdade) da música atual, se já passou de [minMs]. */
    private fun reportListenedTime(minMs: Long) {
        val play = currentPlay ?: return
        val ms = playCounter.takeListenedMs(SystemClock.elapsedRealtime(), minMs)
        if (ms > 0) PlaybackHooks.onListenedTime?.invoke(ListenedTime(play, ms, System.currentTimeMillis()))
    }

    private fun playOf(player: Player, key: String): CountedPlay? {
        val item = player.currentMediaItem?.takeIf { it.mediaId == key } ?: return null
        val metadata = item.mediaMetadata
        return CountedPlay(
            uri = key,
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString(),
            album = metadata.albumTitle?.toString(),
            timestampMs = System.currentTimeMillis(),
            genre = metadata.genre?.toString(),
        )
    }

    private fun restore(player: ExoPlayer, snapshot: PlaybackSnapshot) {
        val items = snapshot.items.map(::snapshotMediaItem)
        player.setMediaItems(items, snapshot.index, snapshot.positionMs)
        player.repeatMode = snapshot.repeatMode
        // "Lembrar o aleatório": a fila já está embaralhada; volta ligado, com a ordem original guardada.
        val original = snapshot.original
        if (snapshot.shuffle && original != null && PlaybackSettingsData.internalGet(this).prefs.value.keepShuffle) {
            SharedShuffle.state.adopt(original.map(::snapshotMediaItem))
            player.shuffleModeEnabled = true
        }
        player.playWhenReady = false
        player.prepare()
    }

    private fun snapshotMediaItem(item: SnapshotItem): MediaItem =
        MediaItem.Builder()
            .setMediaId(item.uri)
            .setUri(item.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setArtist(item.artist)
                    .setAlbumTitle(item.album)
                    .setGenre(item.genre)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            )
            .build()

    private fun MediaItem.toSnapshotItem() = SnapshotItem(
        uri = mediaId,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString(),
        album = mediaMetadata.albumTitle?.toString(),
        genre = mediaMetadata.genre?.toString(),
    )

    /** Volume igualado pelo ReplayGain (só com a opção ligada). */
    private fun applyReplayGain() {
        if (!::mixer.isInitialized) return
        val on = PlaybackSettingsData.internalGet(this).prefs.value.replayGain
        mixer.replayGain = if (on) replayGainVolume(trackGainDb) else 1f
    }

    /** As tags de ganho da faixa de áudio que está tocando (ID3, Vorbis/FLAC/Opus e MP4). */
    private fun gainTagsOf(tracks: Tracks): List<Pair<String, String>> = buildList {
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO || !group.isSelected) continue
            for (i in 0 until group.length) {
                val metadata = group.getTrackFormat(i).metadata ?: continue
                for (e in 0 until metadata.length()) {
                    when (val entry = metadata.get(e)) {
                        is TextInformationFrame -> {
                            val name = entry.description ?: continue
                            entry.values.firstOrNull()?.let { add(name to it) }
                        }
                        is VorbisComment -> add(entry.key to entry.value)
                        is InternalFrame -> add(entry.description to entry.text)
                    }
                }
            }
        }
    }

    /**
     * Fone reconectado: se a música pausou porque ele saiu (há pouco) e a
     * opção está ligada, volta a tocar. Sem permissão de Bluetooth: o
     * AudioManager avisa das saídas de som novas.
     */
    private val headphonesCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            val pausedAt = pausedByHeadphonesAt ?: return
            if (!PlaybackSettingsData.internalGet(this@PlaybackService).prefs.value.resumeOnReconnect) return
            if (SystemClock.elapsedRealtime() - pausedAt > RESUME_WINDOW_MS) return
            if (addedDevices.none { it.isSink && it.type in HEADPHONE_TYPES }) return
            pausedByHeadphonesAt = null
            mediaSession?.player?.play()
        }
    }

    private fun scheduleSave() {
        tickHandler.removeCallbacks(saveSoon)
        tickHandler.postDelayed(saveSoon, 500)
    }

    /** Fila vazia (música encerrada) apaga o que estava guardado: o app volta limpo. */
    private fun saveSnapshot() {
        val player = exo ?: return // a fila guardada é a do player normal, nunca a da sala
        val count = player.mediaItemCount
        if (count == 0) {
            snapshots.save(null)
            return
        }
        val items = (0 until count).map { index -> player.getMediaItemAt(index).toSnapshotItem() }
        snapshots.save(
            PlaybackSnapshot(
                items = items,
                index = player.currentMediaItemIndex.coerceIn(0, count - 1),
                positionMs = player.currentPosition.coerceAtLeast(0),
                repeatMode = player.repeatMode,
                shuffle = player.shuffleModeEnabled,
                original = SharedShuffle.state.originalItems()?.takeIf { player.shuffleModeEnabled }?.map { it.toSnapshotItem() },
            ),
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /** App removido dos recentes: se não estiver tocando, encerra o serviço. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        saveSnapshot()
        // "Encerrar ao tirar dos recentes" (Ajustes → Sistema): para a música
        // e fecha o app de vez, guardando antes onde parou.
        if (PlaybackSettingsData.internalGet(this).prefs.value.stopOnTaskRemoved) {
            closeAppOnDestroy = true
            pauseAllPlayersAndStopSelf()
            return
        }
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(headphonesCallback)
        scope.cancel()
        tickHandler.removeCallbacks(transitionTick)
        tickHandler.removeCallbacks(tick)
        tickHandler.removeCallbacks(saveSoon)
        tickHandler.removeCallbacks(roomTick)
        reportIfCounted(minListenedMs = 1)
        reportRoom(minListenedMs = 1)
        saveSnapshot()
        normalPlayer?.release()
        roomPlayer?.release()
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
        // Tirado dos recentes com a opção ligada: nada fica rodando por trás.
        if (closeAppOnDestroy) {
            snapshots.flush()
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /** Tocar na notificação abre o app (sem este módulo conhecer o :app). */
    private fun openAppIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Espera antes de aplicar a saída escolhida (junta toques seguidos). */
/** Resumo diário: o tempo ouvido vai aos poucos, a cada ~15 s (e ao pausar ou trocar de música). */
private const val LISTENED_TIME_STEP_MS = 15_000L
private const val OUTPUT_SWITCH_DELAY_MS = 250L

/** Até quanto tempo depois de o fone sair a música volta sozinha quando ele reconecta. */
private const val RESUME_WINDOW_MS = 30 * 60_000L

/** Saídas que contam como fone (com fio, USB, Bluetooth). */
private val HEADPHONE_TYPES: Set<Int> = buildSet {
    add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
    add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
    add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) add(AudioDeviceInfo.TYPE_USB_HEADSET)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
}

/** De quanto em quanto tempo o volume da transição é atualizado. */
private const val TRANSITION_TICK_MS = 50L

/** O timer para dormir abaixa o som devagar antes de pausar. */
private const val SLEEP_FADE_MS = 3_000L
