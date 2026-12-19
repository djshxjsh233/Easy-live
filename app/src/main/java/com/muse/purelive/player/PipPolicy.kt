package com.muse.purelive.player

/** Pure PiP aspect-ratio decisions, JVM unit-testable. */
object PipPolicy {
    // Android PiP only accepts aspect ratios roughly between
    // 0.418 and 2.39; an ultra-tall/wide stream outside that makes
    // enterPictureInPictureMode throw and PiP silently never opens.
    const val MIN_RATIO = 0.42f
    const val MAX_RATIO = 2.38f

    /** Clamped (width, height) pair for Rational, preserving the
     * stream ratio when it is already inside the PiP window. */
    /** Enter PiP on leave when either engine wants playback
     * (buffering/reconnecting included), not only while frames flow. */
    fun shouldEnterOnLeave(media3Wants: Boolean, mpvPlaying: Boolean): Boolean =
        media3Wants || mpvPlaying

    fun aspect(width: Int, height: Int): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val ratio = w.toFloat() / h.toFloat()
        return when {
            ratio < MIN_RATIO -> 42 to 100
            ratio > MAX_RATIO -> 238 to 100
            else -> w to h
        }
    }
}
