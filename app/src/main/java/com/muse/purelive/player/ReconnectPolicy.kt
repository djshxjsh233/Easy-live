package com.muse.purelive.player

/**
 * Pure decision logic for live-stream recovery, kept free of Android types
 * so it is unit-testable on the JVM.
 *
 * Order of recovery for a transient (network / stall / behind-live-window)
 * failure: retry the same CDN line a bounded number of times with backoff,
 * then move to the next line, then give up (caller falls back to libmpv).
 * Non-transient failures (decoder, format) skip same-line retries because
 * re-preparing the identical stream would fail the same way.
 */
object ReconnectPolicy {
    const val MAX_SAME_LINE_RETRIES = 1

    enum class Action { RETRY_SAME_LINE, NEXT_LINE, GIVE_UP }

    fun decide(
        transient: Boolean,
        retriesUsed: Int,
        lineIndex: Int,
        lineCount: Int,
    ): Action = when {
        transient && retriesUsed < MAX_SAME_LINE_RETRIES -> Action.RETRY_SAME_LINE
        lineIndex + 1 < lineCount -> Action.NEXT_LINE
        else -> Action.GIVE_UP
    }

    /** 1s, then 2s; capped so a flapping line never stalls recovery long. */
    fun backoffMs(retriesUsed: Int): Long =
        (1_000L shl retriesUsed.coerceIn(0, 2)).coerceAtMost(4_000L)

    /**
     * Media3 PlaybackException error codes worth retrying on the same line:
     * 1002 timeout, 1003 behind live window (re-prepare rejoins live edge),
     * 2000..2999 IO/network errors.
     */
    fun isTransientErrorCode(errorCode: Int): Boolean =
        errorCode == 1002 || errorCode == 1003 || errorCode in 2000..2999
}

/**
 * Pure decision logic for stall / black-screen watchdog arming.
 *
 * Watchdogs only count time the user actually wants playback: pausing
 * disarms them and resuming re-arms them, so a pause-then-resume on a
 * dead or black line is still caught instead of hanging forever (the
 * playback state does not change again on resume, so state-change
 * callbacks alone would never re-arm them).
 */
object WatchdogPolicy {
    fun shouldArmStall(buffering: Boolean, playWhenReady: Boolean, hasLines: Boolean): Boolean =
        buffering && playWhenReady && hasLines

    fun shouldArmFrame(hasRenderedFrame: Boolean, playWhenReady: Boolean, hasLines: Boolean): Boolean =
        !hasRenderedFrame && playWhenReady && hasLines
}

/** Pure decision logic for background-return resync, JVM unit-testable. */
object BackgroundResyncPolicy {
    const val MIN_BACKGROUND_MS = 30_000L

    fun shouldResync(elapsedMs: Long, playWhenReady: Boolean, hasLines: Boolean): Boolean =
        elapsedMs >= MIN_BACKGROUND_MS && playWhenReady && hasLines
}
