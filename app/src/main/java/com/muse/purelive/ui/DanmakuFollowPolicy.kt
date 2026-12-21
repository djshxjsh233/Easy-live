package com.muse.purelive.ui

/**
 * Pure follow-the-latest policy for the portrait danmaku list,
 * JVM-testable.
 *
 * The old list re-checked "near bottom" (within 4 items) on every
 * new message and animated to the last item. In a busy room each
 * new message cancelled the running animation, the backlog grew
 * past 4 items, and the list stopped following for good until the
 * user swiped by hand (reported on device 2026-12-21).
 *
 * Following is now a pinned state, not a per-message distance
 * check: pinned stays on while new messages push the content up,
 * only a manual drag away from the bottom unpins it (the user is
 * reading old danmaku), and scrolling back near the bottom
 * re-pins it.
 */
object DanmakuFollowPolicy {
    /** How close (px) the last item's bottom must be to the
     * viewport end to count as "at the bottom". */
    const val NEAR_BOTTOM_PX = 160

    fun isNearBottom(
        lastVisibleIndex: Int,
        totalItems: Int,
        lastItemBottomPx: Int,
        viewportEndPx: Int,
    ): Boolean {
        if (totalItems <= 0) return true
        if (lastVisibleIndex < totalItems - 1) return false
        return lastItemBottomPx - viewportEndPx <= NEAR_BOTTOM_PX
    }

    /**
     * Next pinned state. Near the bottom always re-pins; a manual
     * drag away from the bottom unpins; anything else (new
     * messages arriving, programmatic scroll) keeps the state, so
     * a burst can never unpin the list by itself.
     */
    fun nextPinned(pinned: Boolean, userDragging: Boolean, nearBottom: Boolean): Boolean =
        when {
            nearBottom -> true
            userDragging -> false
            else -> pinned
        }

    fun shouldAutoScroll(pinned: Boolean, totalItems: Int): Boolean =
        pinned && totalItems > 0
}
