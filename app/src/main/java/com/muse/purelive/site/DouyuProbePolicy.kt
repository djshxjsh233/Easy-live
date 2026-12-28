package com.muse.purelive.site

/**
 * Douyu quality/CDN probe budget. The first getH5PlayV1 response
 * already carries a playable line; the remaining multirate and
 * CDN probes only fill the quality menu and failover pool. They
 * ran serially with no total budget (each probe up to two
 * attempts at 20s callTimeout), so one slow CDN could hold room
 * open for minutes behind an already-playable first line.
 * Probes now run in parallel (v0.10.6), so the budget only
 * bounds a hung CDN: past the deadline, keep what was fetched
 * and play. Serial probes at 15s were the startup bottleneck
 * (measured 2026-12-28: resolve 3.0-5.5s before first frame).
 */
object DouyuProbePolicy {
    const val PROBE_BUDGET_MS = 6_000L

    fun deadlineMs(startMs: Long): Long = startMs + PROBE_BUDGET_MS

    /** Probe only while inside the budget. */
    fun shouldProbe(deadlineMs: Long, nowMs: Long): Boolean =
        nowMs <= deadlineMs

    /** Per-request timeout inside the budget (floor so a probe
     *  starting at the edge still gets a real chance). */
    fun remainingMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(1_000L)
}
