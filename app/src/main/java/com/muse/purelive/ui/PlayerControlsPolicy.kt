package com.muse.purelive.ui

/**
 * Pure decisions for the player control bars' auto-hide.
 *
 * The 4s hide timer keyed only on visibility/fullscreen/menus,
 * so tapping ordinary buttons (pause, refresh, favorite,
 * danmaku…) did not restart it: the bar vanished mid-use, 4s
 * after it first appeared, however actively it was being used.
 * Every button now pokes a reset tick that rekeys the timer.
 */
object PlayerControlsPolicy {
    const val AUTO_HIDE_MS = 4_000L

    fun shouldAutoHide(
        controlsVisible: Boolean,
        qualityMenuOpen: Boolean,
        lineMenuOpen: Boolean,
        fitMenuOpen: Boolean = false,
    ): Boolean = controlsVisible && !qualityMenuOpen &&
        !lineMenuOpen && !fitMenuOpen

    /** Next reset tick; wraps instead of overflowing negative. */
    fun nextTick(tick: Int): Int = if (tick == Int.MAX_VALUE) 0 else tick + 1
}
