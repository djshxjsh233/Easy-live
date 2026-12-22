package com.muse.purelive.site

/**
 * Pure decisions for kuaishou room lookup by author id.
 *
 * The room-page stream API needs request signing we do not
 * replicate, so an author id can only be resolved from public
 * unsigned lists. The home list is a random sample per call
 * (measured 2026-12-17: ~10% overlap), so scanning 1-3 home pages
 * found a given live anchor only by luck -- favorites/history
 * opens and current-room refresh failed randomly. The category
 * boards are deterministic paginated lists (the same pool kuaishou
 * search uses), so lookup falls through to board page 1, then
 * page 2, before giving up. Still not a guarantee: an anchor
 * beyond board page 2 or not live is reported as exactly that,
 * never as a proven offline.
 */
object KsRoomLookupPolicy {
    /** Random home samples tried first (cheap, catches hot rooms). */
    const val HOME_PAGES = 3

    /** Deterministic board pages scanned after the home sample. */
    val BOARD_PAGES = listOf(1, 2)

    /**
     * Whole-lookup budget: an offline favorite otherwise waited for
     * the full sweep (home pages + ~50 boards x2 pages, each with a
     * retry, 15s read timeouts) -- minutes on a slow network, and
     * repeated taps stacked sweeps. Past the budget the lookup
     * reports a timeout, distinct from "scan completed, absent".
     */
    const val LOOKUP_BUDGET_MS = 45_000L

    fun remainingMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(0L)

    fun expired(deadlineMs: Long, nowMs: Long): Boolean =
        remainingMs(deadlineMs, nowMs) <= 0L

    /**
     * Budget expiry with a line-less copy already in hand returns
     * that copy (it proves the room is on a board) instead of
     * throwing the timeout: phase 1 used to throw even after
     * finding the author, discarding the proof. Only a scan
     * that found nothing at all reports the timeout.
     */
    fun returnLinelessOnExpiry(hasLineless: Boolean): Boolean =
        hasLineless

    fun timeoutMessage(): String =
        "快手公开列表扫描超时（${LOOKUP_BUDGET_MS / 1000} 秒），" +
            "还没扫完就停了，不能断定主播未开播，请稍后重试"

    fun findAuthor(rooms: List<RoomSummary>, authorId: String): RoomSummary? =
        rooms.firstOrNull { it.roomId == authorId }

    /**
     * A copy of the room without stream lines (board entry whose
     * playUrls were stripped/empty) must not end the lookup: the
     * same author on another board/home sample may carry lines.
     * Only a copy with lines is a hit; a line-less copy is kept
     * as the fallback answer if the whole scan finds nothing
     * better (it still proves the room exists).
     */
    fun hasLines(streamUrls: List<String>, qualityUrls: List<List<String>>): Boolean =
        streamUrls.any { it.isNotBlank() } ||
            qualityUrls.any { urls -> urls.any { it.isNotBlank() } }

    /**
     * Failure wording distinguishes "scan completed, author absent"
     * from "scan incomplete, retry may work": a partial board sweep
     * must not claim the anchor is offline.
     */
    fun notFoundMessage(failedSources: Int, totalSources: Int): String =
        if (failedSources > 0)
            "没找到该主播，且有 $failedSources/$totalSources 个公开列表拉取失败，" +
                "扫描不完整，请稍后重试；快手房间页取流需要请求签名，已跳过"
        else
            "公开列表（首页抽样+全部分区榜前 ${BOARD_PAGES.size} 页）里没找到该主播，" +
                "可能未开播或不在榜单前列；快手房间页取流需要请求签名，已跳过，暂不能播放"
}
