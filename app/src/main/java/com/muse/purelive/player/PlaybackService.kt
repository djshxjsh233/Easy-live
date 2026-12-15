package com.muse.purelive.player

import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Foreground media session so playback continues in background / PiP
 * with a system media notification. The activity owns the player and
 * hands it over through [playerRef] before starting the service.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        playerRef?.let { session = MediaSession.Builder(this, it).build() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the task is swiped away; user stops via notification.
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        @Volatile var playerRef: Player? = null
    }
}
