package com.muse.purelive.ui

import com.muse.purelive.danmaku.DanmakuMessage

/**
 * Ordering for the portrait danmaku list, JVM-testable.
 *
 * The list is a reverseLayout LazyColumn anchored at the bottom:
 * index 0 is the newest message and sits at the bottom edge, so
 * following the latest danmaku is structural and needs no
 * programmatic scroll. Earlier mechanisms failed on device
 * (2026-12-21): per-message animateScroll cancelled itself in
 * busy rooms, and the pinned-state machine plus
 * scrollToItem(last, Int.MAX_VALUE) left new messages stacked
 * below the viewport. Do not reintroduce scroll calls here.
 *
 * Manual scroll up to read old danmaku is preserved by the lazy
 * list: inserting at index 0 does not move the visible item,
 * and returning to the bottom resumes following automatically.
 */
object DanmakuFollowPolicy {
    /** Newest first, for reverseLayout index 0 = latest. */
    fun newestFirst(messages: List<DanmakuMessage>): List<DanmakuMessage> =
        messages.asReversed()

    /** In reverseLayout the list is at the bottom (following)
     * exactly when the first visible item is index 0 at offset 0. */
    fun isFollowing(firstVisibleIndex: Int, firstVisibleOffsetPx: Int): Boolean =
        firstVisibleIndex == 0 && firstVisibleOffsetPx == 0
}
