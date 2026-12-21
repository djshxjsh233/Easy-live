package com.muse.purelive.player

/**
 * Which startPlayback reasons earn a fresh recovery budget.
 *
 * Automatic restarts (URL refresh, codec-forced mpv switch, codec
 * restore back to the user kernel) must NOT clear any recovery
 * counter: each used to clear the others' budgets, so an unstable
 * room with ordinary + FLV+HEVC lines could loop Media3 -> refresh
 * -> codecAuto -> mpv idle -> refresh -> codecRestore forever,
 * never exhausting the refresh cap, the mpv idle backoff, or the
 * codec-restore cap. Only a manual / fresh start (new room, quality
 * or line switch, manual refresh, pasted URL, resume reload) resets.
 */
object StartBudgetPolicy {
    private val AUTOMATIC = setOf("refresh", "codecAuto", "codecRestore")

    fun isAutomatic(reason: String): Boolean = reason in AUTOMATIC

    /** mpv idle + refresh recovery counters. */
    fun resetRecoveries(reason: String): Boolean = !isAutomatic(reason)

    /** Codec-restore anti-ping-pong counter. */
    fun resetCodecRestores(reason: String): Boolean = !isAutomatic(reason)
}
