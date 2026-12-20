package com.muse.purelive.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Foreground media session so playback continues in background / PiP
 * with a system media notification. The activity owns both engines
 * and hands over whichever is active through [activePlayerRef]
 * (ExoPlayer for Media3, MpvSessionPlayer for libmpv, so the
 * notification controls the engine actually sounding) before
 * starting the service; the
 * service must never release a player it does not own, or destroying
 * the service would kill playback under a still-alive activity.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var sessionPlayer: Player? = null

    @Synchronized
    private fun ensureSession(): MediaSession? {
        // Activity recreation (dark mode/font/language change) hands
        // over a NEW player while this service and its session live
        // on; a session still bound to the released old player made
        // the media notification's controls dead buttons.
        if (session != null && sessionPlayer !== activePlayerRef) {
            session?.let { removeSession(it); it.release() }
            session = null; sessionPlayer = null
        }
        if (session == null) {
            activePlayerRef?.let { player ->
                // addSession is what makes MediaSessionService own the
                // media notification / foreground promotion; a built
                // but unadded session left background playback with
                // no notification and the service killable.
                val built = MediaSession.Builder(this, player)
                    .setSessionActivity(
                        PendingIntent.getActivity(
                            this, 0,
                            Intent(this, com.muse.purelive.MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            PendingIntent.FLAG_UPDATE_CURRENT or
                                PendingIntent.FLAG_IMMUTABLE))
                    .build()
                addSession(built)
                session = built
                sessionPlayer = player
            }
        }
        return session
    }

    override fun onCreate() {
        super.onCreate()
        ensureSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The activity may hand over the player after the service was
        // first created; pick it up instead of running session-less.
        ensureSession()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        ensureSession()

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The activity owns the player, so swiping the task away
        // destroys it and releases the player; keeping this service
        // alive would leave a media notification whose controls are
        // bound to a released player (dead buttons). Stop cleanly
        // instead of promising background playback we cannot keep.
        session?.let { removeSession(it); it.release() }
        session = null; sessionPlayer = null
        activePlayerRef = null
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Release only the session; the player belongs to the activity.
        session?.let { removeSession(it); it.release() }
        session = null; sessionPlayer = null
        super.onDestroy()
    }

    companion object {
        @Volatile var activePlayerRef: Player? = null
    }
}
