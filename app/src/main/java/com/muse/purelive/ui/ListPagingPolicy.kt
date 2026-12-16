package com.muse.purelive.ui

/**
 * Pure paging decisions for the room grid, kept out of Compose so the
 * auto-load trigger can be unit-tested. Mirrors the original pure_live
 * list behaviour (EasyRefresh): pull down to refresh, scroll near the
 * end to load the next page automatically instead of tapping a button.
 */
object ListPagingPolicy {
    /** Start loading when fewer than two grid rows remain below the fold. */
    const val PREFETCH_REMAINING = 4

    fun shouldAutoLoadMore(
        lastVisibleIndex: Int,
        totalCount: Int,
        loading: Boolean,
        endReached: Boolean,
    ): Boolean {
        if (totalCount <= 0 || loading || endReached) return false
        if (lastVisibleIndex < 0) return false
        return lastVisibleIndex >= totalCount - PREFETCH_REMAINING
    }
}
