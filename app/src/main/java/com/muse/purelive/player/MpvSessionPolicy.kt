package com.muse.purelive.player

/**
 * Pure media-session state for the libmpv engine, JVM-testable.
 * PlaybackService used to stay bound to the stopped Media3 player
 * during libmpv playback: the notification showed no room metadata
 * and its play/pause button controlled a dead player.
 */
object MpvSessionPolicy {
    /** (title, artist) for the notification from whatever room data
     *  is actually known; never invents a room. A pasted stream URL
     *  has no room info and honestly shows just the app name. */
    fun metadata(title: String?, nickname: String?, site: String?): Pair<String, String> {
        val cleanTitle = title?.trim().orEmpty()
        val cleanNick = nickname?.trim().orEmpty()
        val cleanSite = site?.trim().orEmpty()
        val displayTitle = cleanTitle.ifEmpty { cleanNick }.ifEmpty { "Easy-live" }
        val artist = listOf(cleanNick, cleanSite)
            .filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        return displayTitle to artist
    }

    /** Notification play/pause must reflect actual sound, not only
     *  intent: focus-paused libmpv reads paused, and tapping play
     *  there is a real resume request. */
    fun sessionPlayWhenReady(userWantsPlay: Boolean, mpvPaused: Boolean): Boolean =
        userWantsPlay && !mpvPaused

    fun hasMedia(useMpv: Boolean, lineCount: Int): Boolean =
        useMpv && lineCount > 0

    enum class SessionState { IDLE, BUFFERING, READY, ENDED }

    /**
     * Notification playback state: it used to be READY whenever
     * lines existed, so after every mpv line ended (terminal, no
     * room to re-fetch) the notification kept reporting playing
     * with no poll left to correct it, and re-fetch/stall read as
     * healthy playback. Terminal wins over recovering; no media
     * is IDLE whatever the flags say.
     */
    fun sessionState(
        useMpv: Boolean,
        lineCount: Int,
        terminal: Boolean,
        recovering: Boolean,
    ): SessionState = when {
        !hasMedia(useMpv, lineCount) -> SessionState.IDLE
        terminal -> SessionState.ENDED
        recovering -> SessionState.BUFFERING
        else -> SessionState.READY
    }
}
