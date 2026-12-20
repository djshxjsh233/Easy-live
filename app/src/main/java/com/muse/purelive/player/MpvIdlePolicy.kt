package com.muse.purelive.player

/**
 * Pure idle detection for libmpv. playlist-pos is -1 both before the
 * first line starts and after every line ended/failed, so the two
 * cases need different patience: after a real line was seen, two
 * consecutive idle polls (the 2s poll loop) mean the playlist is
 * exhausted; if no line ever started (dead quality switch, every
 * line failing to open), a longer grace covers surface attach and
 * slow opens, then it must still recover instead of sitting black
 * forever because sawLine never became true.
 */
object MpvIdlePolicy {
    const val REQUIRED_IDLE_POLLS = 2
    /** ~16s of 2s polls with no line ever starting. */
    const val NEVER_STARTED_IDLE_POLLS = 8

    /**
     * Consecutive idle (playlist-pos < 0) polls. A live position
     * (>= 0) resets; an unknown position (null, property read
     * failed) keeps the streak -- resetting on null let one bad
     * read between idle polls postpone recovery forever.
     */
    fun nextStreak(sawLine: Boolean, playlistPos: Int?, streak: Int): Int =
        when {
            playlistPos == null -> streak
            playlistPos >= 0 -> 0
            else -> streak + 1
        }

    /**
     * Minimum gap before the next idle recovery after
     * [recoveriesUsed] consecutive ones this room: the first
     * recovery is immediate, repeats back off (20s, 40s, … capped
     * 2min) so lines that die instantly cannot spin a re-fetch
     * loop. The poll loop keeps running while throttled, so the
     * recovery still happens once the gap passes.
     */
    fun recoverDelayMs(recoveriesUsed: Int): Long =
        if (recoveriesUsed <= 0) 0L
        else (20_000L shl (recoveriesUsed - 1).coerceIn(0, 3))
            .coerceAtMost(120_000L)

    /**
     * Idle recovery only while the user wants playback: a room
     * the user paused (whose playlist then ended) must not
     * re-fetch and resurrect sound; pressing play reloads via
     * [MpvResumePolicy] instead.
     */
    fun shouldRecover(
        sawLine: Boolean, streak: Int, userWantsPlay: Boolean,
        nowMs: Long, lastRecoverMs: Long, recoveriesUsed: Int,
    ): Boolean {
        if (!userWantsPlay) return false
        val threshold = if (sawLine) REQUIRED_IDLE_POLLS
            else NEVER_STARTED_IDLE_POLLS
        if (streak < threshold) return false
        if (lastRecoverMs <= 0L) return true
        return nowMs - lastRecoverMs >= recoverDelayMs(recoveriesUsed)
    }
}

/**
 * Pure probe pacing for mpv's decoded size. Each failed width/height
 * read logs an mpv error, so probing every 2s poll forever spams;
 * but capping attempts outright meant a stream that only starts
 * after ~30s of buffering never reported its size, leaving the
 * portrait/landscape shape, fullscreen family and PiP aspect stuck
 * at the 16:9 default. Probe eagerly at first, then keep probing
 * at a slow cadence for as long as the room is open.
 */
object MpvResumePolicy {
    /**
     * Playlist exhausted (terminal failure, or paused until the
     * server closed every line -- idle recovery is gated on play
     * intent, so no error may be showing). Pressing play must
     * reload the lines, not just unpause an ended playlist (dead
     * play key, icon lying); requiring an error banner left the
     * paused-idle case dead.
     */
    fun shouldReload(
        playlistPos: Int?, hasLines: Boolean,
    ): Boolean = playlistPos == -1 && hasLines
}

object MpvVideoSizePolicy {
    const val EAGER_PROBES = 15
    const val SLOW_PROBE_EVERY = 5

    /** Whether poll number [attempt] (0-based, per play/line) may probe. */
    fun shouldProbe(attempt: Int): Boolean =
        attempt < EAGER_PROBES || attempt % SLOW_PROBE_EVERY == 0
}
