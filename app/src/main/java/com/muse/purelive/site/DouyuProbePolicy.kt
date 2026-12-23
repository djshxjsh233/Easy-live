package com.muse.purelive.site

/**
 * Douyu quality/CDN probe budget. The first getH5PlayV1 response
 * already carries a playable line; the remaining multirate and
 * CDN probes only fill the quality menu and failover pool. They
 * ran serially with no total budget (each probe up to two
 * attempts at 20s callTimeout), so one slow CDN could hold room
 * open for minutes behind an already-playable first line.
 * Bilibili got the same 15s probe budget in v0.9.93; douyu now
 * matches: past the deadline, keep what was fetched and play.
 */
object DouyuProbePolicy {
    const val PROBE_BUDGET_MS = 15_000L

    fun deadlineMs(startMs: Long): Long = startMs + PROBE_BUDGET_MS

    /** Probe only while inside the budget. */
    fun shouldProbe(deadlineMs: Long, nowMs: Long): Boolean =
        nowMs <= deadlineMs

    /** Per-request timeout inside the budget (floor so a probe
     *  starting at the edge still gets a real chance). */
    fun remainingMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(1_000L)
}
