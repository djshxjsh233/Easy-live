package com.muse.purelive.ui

import com.muse.purelive.danmaku.DanmakuMessage

/**
 * Ordering + snap policy for the portrait danmaku list.
 *
 * The list is a reverseLayout LazyColumn with the newest
 * message at index 0 (bottom edge). Reverse layout alone does
 * not anchor the viewport (v0.9.86 smoke: firstVisible grew
 * with size, viewport stayed on old items), so every new
 * message instant-snaps scrollToItem(0, 0) unless the user has
 * manually dragged away to read old danmaku. Dragging back to
 * the bottom clears the away flag and following resumes.
 */
object DanmakuFollowPolicy {
    /** Newest first, for reverseLayout index 0 = latest. */
    fun newestFirst(messages: List<DanmakuMessage>): List<DanmakuMessage> =
        messages.asReversed()

    /** After a manual drag, the user counts as away from the
     * bottom (reading old danmaku) once the newest item is more
     * than a couple of items below the viewport edge. In
     * reverseLayout firstVisibleItemIndex 0 is the bottom. */
    fun isAwayFromBottom(firstVisibleIndex: Int): Boolean =
        firstVisibleIndex > 2

    fun shouldSnapToLatest(manualAway: Boolean): Boolean = !manualAway

    /** Finger down on the list: pause snapping at once, or new
     *  danmaku yank the list out from under the finger while the
     *  user is still dragging to read old messages. */
    fun manualAwayOnDragStart(): Boolean = true

    /** Drag/fling fully settled: follow again only if the user
     *  actually came back to the bottom. Judging at finger-up
     *  alone missed fast flings that were still near the bottom
     *  at release and landed on old danmaku afterwards. */
    fun manualAwayAfterScrollSettled(firstVisibleIndex: Int): Boolean =
        isAwayFromBottom(firstVisibleIndex)

    /** Finger up: a fast fling is usually still near the bottom
     *  at release, so judging then cleared manualAway and the
     *  next danmaku snap cancelled the fling. While scrolling
     *  continues keep following paused; the settle judge decides. */
    fun manualAwayAfterDragEnd(
        firstVisibleIndex: Int, scrollInProgress: Boolean,
    ): Boolean = scrollInProgress || isAwayFromBottom(firstVisibleIndex)
}
