package com.muse.purelive.player

/**
 * Pure idle detection for libmpv: playlist-pos is -1 before the first
 * line starts too, so only count idle polls after a real line was
 * seen, and require consecutive polls so a brief gap between lines
 * does not trigger a re-fetch.
 */
object MpvIdlePolicy {
    const val REQUIRED_IDLE_POLLS = 2

    fun nextStreak(sawLine: Boolean, playlistPos: Int?, streak: Int): Int =
        if (sawLine && playlistPos == -1) streak + 1 else 0

    fun shouldRecover(streak: Int): Boolean = streak >= REQUIRED_IDLE_POLLS
}
