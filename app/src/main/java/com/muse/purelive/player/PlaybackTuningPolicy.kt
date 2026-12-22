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
    val FLV = Config(
        targetOffsetMs = 4_000, minOffsetMs = 2_000,
        maxOffsetMs = 8_000, minSpeed = 0.95f, maxSpeed = 1.08f)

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
