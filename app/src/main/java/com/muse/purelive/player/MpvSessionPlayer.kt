package com.muse.purelive.player

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * MediaSession-facing player for the libmpv engine. PlaybackService
 * binds its session to this while libmpv is the active engine, so
 * the system media notification shows the current room and its
 * play/pause/stop buttons really drive libmpv instead of the
 * stopped Media3 player. State is pushed in via [update] whenever
 * room, intent or actual pause state changes; seek/next/previous
 * are honestly not advertised (live stream, single item).
 */
@OptIn(UnstableApi::class)
class MpvSessionPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    var onSetPlayWhenReady: ((Boolean) -> Unit)? = null
    var onStop: (() -> Unit)? = null

    private var title = "Easy-live"
    private var artist = ""
    private var hasMedia = false
    private var playWhenReadyState = false
    private var sessionState = MpvSessionPolicy.SessionState.IDLE

    fun update(
        title: String, artist: String,
        hasMedia: Boolean, playWhenReady: Boolean,
        sessionState: MpvSessionPolicy.SessionState =
            if (hasMedia) MpvSessionPolicy.SessionState.READY
            else MpvSessionPolicy.SessionState.IDLE,
    ) {
        if (this.title == title && this.artist == artist &&
            this.hasMedia == hasMedia &&
            this.playWhenReadyState == playWhenReady &&
            this.sessionState == sessionState) return
        this.title = title; this.artist = artist
        this.hasMedia = hasMedia; this.playWhenReadyState = playWhenReady
        this.sessionState = sessionState
        invalidateState()
    }

    override fun getState(): State {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifBlank { null })
            .build()
        val item = MediaItem.Builder()
            .setMediaId(MEDIA_ID)
            .setMediaMetadata(metadata)
            .build()
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_PREPARE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
            )
            .build()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(
                if (hasMedia) listOf(
                    MediaItemData.Builder(MEDIA_ID)
                        .setMediaItem(item)
                        .setMediaMetadata(metadata)
                        .setDurationUs(C.TIME_UNSET)
                        .setIsDynamic(true)
                        .setIsSeekable(false)
                        .setLiveConfiguration(
                            MediaItem.LiveConfiguration.Builder().build())
                        .build())
                else emptyList())
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(0)
            .setPlaybackState(when (sessionState) {
                MpvSessionPolicy.SessionState.IDLE -> Player.STATE_IDLE
                MpvSessionPolicy.SessionState.BUFFERING ->
                    Player.STATE_BUFFERING
                MpvSessionPolicy.SessionState.READY -> Player.STATE_READY
                MpvSessionPolicy.SessionState.ENDED -> Player.STATE_ENDED
            })
            .setPlayWhenReady(
                playWhenReadyState,
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(
        playWhenReady: Boolean,
    ): ListenableFuture<*> {
        onSetPlayWhenReady?.invoke(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStop?.invoke()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> =
        Futures.immediateVoidFuture()

    private companion object {
        const val MEDIA_ID = "easy-live-mpv-live"
    }
}
