package com.muse.purelive.player

/**
 * Pure playback tuning decisions, JVM-testable. Douyin HLS field
 * report 2026-12-22: a 4s live-edge target with 1.08x catch-up and a
 * 2s after-rebuffer threshold formed a stall-play-stall loop on a
 * jittery CDN line while the official site (larger offset) played
 * smooth. HLS therefore sits further from the live edge with gentle
 * speed correction; FLV keeps the tighter offset it always had.
 */
object LiveOffsetPolicy {
    data class Config(
        val targetOffsetMs: Long,
        val minOffsetMs: Long,
        val maxOffsetMs: Long,
        val minSpeed: Float,
        val maxSpeed: Float,
    )

    val HLS = Config(
        targetOffsetMs = 10_000, minOffsetMs = 6_000,
        maxOffsetMs = 20_000, minSpeed = 0.97f, maxSpeed = 1.03f)
    // FLV offset widened 2026-12-27 for long-play smoothness:
    // 4s target left too little jitter absorption on CDN lines
    // that EOF/pause intermittently; 6s target (3-10s band,
    // gentler catch-up) trades ~2s latency for far fewer
    // rebuffers. Buffer durations stay 20/60s, resume 5s.
    val FLV = Config(
        targetOffsetMs = 6_000, minOffsetMs = 3_000,
        maxOffsetMs = 10_000, minSpeed = 0.97f, maxSpeed = 1.05f)

    fun forUrl(url: String): Config =
        if (CodecKernelPolicy.containerOf(url) ==
            CodecKernelPolicy.Container.HLS) HLS else FLV
}

/**
 * Media3 load-error retry tuning: 3 retries with 0.5/1/2s backoff
 * for transient segment/playlist failures, but 403/404 fail fast so
 * recovery switches line instead of hammering a dead signed URL.
 */
object SegmentRetryPolicy {
    const val RETRY_COUNT = 3

    /** Delay before the next retry, or null to fail fast. */
    fun delayMs(errorCount: Int, httpStatus: Int?): Long? = when {
        httpStatus == 403 || httpStatus == 404 -> null
        else -> (500L shl (errorCount - 1).coerceIn(0, 2))
            .coerceAtMost(2_000L)
    }
}

/** HTTP timeouts: read must stay below the 12s stall watchdog, or a
 *  hung read outlived the watchdog that was meant to catch it. */
object HttpTimeoutPolicy {
    const val CONNECT_MS = 5_000
    const val READ_MS = 8_000
}

/**
 * Long-play anti-stutter policy (user priority 2026-12-27: no
 * frequent stalling, must play long stretches smoothly).
 * Rebuffer episodes after the first frame are counted in a
 * rolling window; a storm means this tier's bitrate exceeds
 * what the line sustains, so the caller drops one quality tier
 * (bounded, no bounce-back) instead of rebuffering forever at
 * the same tier. Stall recovery is progress-aware: a buffering
 * line whose buffered position still advances is slow, not
 * dead, and gets a bounded extension; no progress recovers.
 */
object LongPlayPolicy {
    const val REBUFFER_WINDOW_MS = 120_000L
    const val REBUFFER_STORM_COUNT = 3
    /** Min gap between automatic downgrades (no flapping). */
    const val DOWNGRADE_COOLDOWN_MS = 300_000L
    /** Stall check interval; no-progress at a check recovers. */
    const val STALL_CHECK_MS = 6_000L
    /** Progressing-but-buffering extensions before recovery. */
    const val STALL_MAX_EXTENSIONS = 2
    /** Buffered-position advance that counts as progress. */
    const val STALL_PROGRESS_MS = 2_000L

    /** Keep only episodes inside the rolling window. */
    fun pruneEpisodes(episodes: List<Long>, nowMs: Long): List<Long> =
        episodes.filter { nowMs - it <= REBUFFER_WINDOW_MS }

    fun isStorm(episodes: List<Long>, nowMs: Long): Boolean =
        pruneEpisodes(episodes, nowMs).size >= REBUFFER_STORM_COUNT

    fun shouldDowngrade(
        episodes: List<Long>, nowMs: Long,
        lastDowngradeAtMs: Long, hasLowerTier: Boolean,
    ): Boolean = hasLowerTier && isStorm(episodes, nowMs) &&
        (lastDowngradeAtMs == 0L ||
            nowMs - lastDowngradeAtMs >= DOWNGRADE_COOLDOWN_MS)

    /** True when buffering made real progress and may extend. */
    fun stallProgressed(
        bufferedAtArmMs: Long, bufferedNowMs: Long, extensionsUsed: Int,
    ): Boolean = extensionsUsed < STALL_MAX_EXTENSIONS &&
        bufferedNowMs - bufferedAtArmMs >= STALL_PROGRESS_MS
}

/**
 * Per-room FLV adaptation (measured 2026-12-27: 5/6 rooms FLV
 * fine, 1 room's CDN node intermittently EOFs). FLV stays
 * preferred for fast start; the first FLV drop in a room
 * re-fetches fresh signed URLs (new CDN node) once, a second
 * FLV failure sticks this viewing to same-tier HLS instead of
 * bouncing back to FLV on every refresh. Room change resets.
 */
object FlvAdaptPolicy {
    const val STICKY_HLS_AFTER_FAILURES = 2
    fun shouldStickHls(flvFailures: Int, hasHlsLine: Boolean): Boolean =
        hasHlsLine && flvFailures >= STICKY_HLS_AFTER_FAILURES
    fun shouldRefetchFirst(flvFailures: Int, hadFrame: Boolean): Boolean =
        hadFrame && flvFailures == 1
}
