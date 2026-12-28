// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.player

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * O player "da sala": não toca nada (o som vem do motor da party), só conta ao
 * Media3 o que a sala está tocando e repassa os comandos. É a sessão de mídia
 * apontar para ele enquanto há sala, e o mini player, o player cheio e a
 * notificação funcionam como sempre.
 */
@OptIn(UnstableApi::class)
internal class RoomPlayer(looper: Looper, private val room: RoomPlayback) : SimpleBasePlayer(looper) {
    private var current = RoomPlayerState()

    /** Chame na thread principal. */
    fun update(state: RoomPlayerState) {
        current = state
        invalidateState()
    }

    override fun getState(): State {
        val s = current
        val hasItem = s.items.isNotEmpty()
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_PREPARE,
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_CHANGE_MEDIA_ITEMS,
            )
            .apply {
                if (s.canPauseLocally && hasItem) addAll(Player.COMMAND_PLAY_PAUSE)
                if (s.canControl && hasItem) {
                    addAll(
                        Player.COMMAND_PLAY_PAUSE,
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                    )
                }
                if ((s.canSkip || s.canControl) && s.items.size > 1) { // sem próxima na fila, como no player solo
                    addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                }
            }
            .build()
        logMemory(s)
        val playlist = s.items.mapIndexed { index, entry ->
            MediaItemData.Builder("$index:${entry.item.uri}")
                .setMediaItem(mediaItemOf(entry, withArtwork = index == 0))
                .setDurationUs(if (entry.durationMs > 0) entry.durationMs * 1000 else C.TIME_UNSET)
                .setIsSeekable(s.canControl)
                .build()
        }
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(s.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (!hasItem) Player.STATE_IDLE else if (s.buffering) Player.STATE_BUFFERING else Player.STATE_READY)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(PositionSupplier { room.positionMs() })
            .build()
    }

    // TEMPORÁRIO (sai antes de qualquer release): OutOfMemory no Moto G20 com Mix grande. Conta quantas vezes o estado é
    // montado (cada vez clona as capas de todos os itens) e quanto elas somam.
    private var stateBuilds = 0
    private var lastMemoryLog = 0L

    private fun logMemory(s: RoomPlayerState) {
        stateBuilds++
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastMemoryLog < 3_000) return
        lastMemoryLog = now
        val withCover = s.items.count { it.artwork != null }
        val coverKb = s.items.sumOf { it.artwork?.size ?: 0 } / 1024
        val rt = Runtime.getRuntime()
        com.boomlistener.core.common.DiagnosticLog.log(
            "party",
            "memória: RoomPlayer estado montado ${stateBuilds}x em 3 s, itens=${s.items.size} com capa=$withCover (${coverKb}KB por montagem), heap=${(rt.totalMemory() - rt.freeMemory()) / 1_048_576}MB",
        )
        stateBuilds = 0
    }

    // Só a música que toca leva a capa para a sessão de mídia (notificação e tela de bloqueio). Com a capa de todos os
    // itens, cada atualização do estado mandava o Media3 decodificar uma capa por item numa fila de uma thread só: no
    // despejo de memória de 28/12/2026 (Moto G20, Mix de 297 músicas) havia 7.694 tarefas esperando nessa fila, segurando
    // ~59 cópias da fila inteira (~165 MB de capas) até a memória acabar.
    private fun mediaItemOf(entry: RoomItem, withArtwork: Boolean): MediaItem =
        MediaItem.Builder()
            .setMediaId(entry.item.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(entry.item.title)
                    .setArtist(entry.item.artist)
                    .setAlbumTitle(entry.item.album)
                    .apply {
                        val owner = entry.item.owner
                        val votes = entry.item.skipVotes
                        if (owner != null || votes != null) {
                            setExtras(android.os.Bundle().apply { owner?.let { putString(ROOM_OWNER_KEY, it) }; votes?.let { putString(ROOM_VOTES_KEY, it) } })
                        }
                    }
                    .apply { if (withArtwork) entry.artwork?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            )
            .build()

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        room.setPlaying(playWhenReady)
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> = done()

    override fun handleRelease(): ListenableFuture<*> = done()

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> room.next()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> room.seekTo(0)
            Player.COMMAND_SEEK_TO_MEDIA_ITEM ->
                if (mediaItemIndex > 0) room.skipTo(mediaItemIndex) else room.seekTo(positionMs.coerceAtLeast(0))
            else -> room.seekTo(positionMs.coerceAtLeast(0))
        }
        return done()
    }

    /** Tocar uma música da biblioteca com a sala aberta: ela entra na fila da sala. */
    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        val index = if (startIndex in mediaItems.indices) startIndex else 0
        mediaItems.getOrNull(index)?.mediaId?.let(room::addOwn)
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        mediaItems.forEach { room.addOwn(it.mediaId) }
        return done()
    }

    /** Tirar músicas da fila: a posição 0 é a que toca (não sai por aqui); de trás para frente, para as posições não andarem. */
    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        for (index in (toIndex - 1) downTo maxOf(fromIndex, 1)) room.removeQueued(index - 1)
        return done()
    }

    /** Arrastar uma música da fila: a posição 0 é a que toca, então a fila começa em 1. */
    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (toIndex - fromIndex == 1 && fromIndex >= 1 && newIndex >= 1) room.moveQueued(fromIndex - 1, newIndex - 1)
        return done()
    }
}
