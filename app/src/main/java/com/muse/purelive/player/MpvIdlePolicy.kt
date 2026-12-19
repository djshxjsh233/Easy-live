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

    /** Consecutive idle (playlist-pos == -1) polls; anything else resets. */
    fun nextStreak(sawLine: Boolean, playlistPos: Int?, streak: Int): Int =
        if (playlistPos == -1) streak + 1 else 0

    fun shouldRecover(sawLine: Boolean, streak: Int): Boolean =
        if (sawLine) streak >= REQUIRED_IDLE_POLLS
        else streak >= NEVER_STARTED_IDLE_POLLS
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
     * Pasted-stream terminal state: playlist exhausted, error shown,
     * poll loop broken. Pressing play must reload the lines, not
     * just unpause an ended playlist (dead play key, icon lying).
     */
    fun shouldReload(
        playlistPos: Int?, hasError: Boolean, hasLines: Boolean,
    ): Boolean = playlistPos == -1 && hasError && hasLines
}

object MpvVideoSizePolicy {
    const val EAGER_PROBES = 15
    const val SLOW_PROBE_EVERY = 5

    /** Whether poll number [attempt] (0-based, per play/line) may probe. */
    fun shouldProbe(attempt: Int): Boolean =
        attempt < EAGER_PROBES || attempt % SLOW_PROBE_EVERY == 0
}
