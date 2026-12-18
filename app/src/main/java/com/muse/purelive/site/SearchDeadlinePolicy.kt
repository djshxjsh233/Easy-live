package com.muse.purelive.site

/**
 * One wall-clock budget for a whole keyword search. Waiting on each
 * future with its own full timeout serially stacked the waits
 * (native 25s, then every page another 25s; kuaishou three phases
 * at 60s each), so a slow network left "搜索中…" hanging for
 * minutes while background requests kept burning traffic after the
 * user gave up. Every wait now draws from the same deadline, and
 * phases past the deadline answer with the pool already in hand.
 */
object SearchDeadlinePolicy {
    const val SEARCH_BUDGET_MS = 30_000L
    const val KUAISHOU_BUDGET_MS = 90_000L

    fun deadlineMs(startMs: Long, budgetMs: Long): Long = startMs + budgetMs

    /** Milliseconds left; never negative. */
    fun remainingMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(0L)

    fun expired(deadlineMs: Long, nowMs: Long): Boolean =
        remainingMs(deadlineMs, nowMs) == 0L
}
