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
        loadFailed: Boolean = false,
    ): Boolean {
        // A failed page must not auto-retry: the grid effect restarts
        // when loading flips false and the user is still parked at the
        // bottom, so without this the failure loops requests forever
        // and the manual retry button is swallowed by the in-flight
        // load. Only the manual retry (which clears the flag) retries.
        if (totalCount <= 0 || loading || endReached || loadFailed) return false
        if (lastVisibleIndex < 0) return false
        return lastVisibleIndex >= totalCount - PREFETCH_REMAINING
    }

    /**
     * Page the manual retry must reload after a failure. A failed
     * pull-refresh (page 1, non-append) with rooms still on screen
     * used to retry as load-more of the next page: the stale list
     * never refreshed and paging skipped ahead. Only a failed
     * append retries the next page; anything else reloads page 1.
     * Returns (targetPage, append).
     */
    fun retryTarget(
        hasRooms: Boolean,
        failedAppend: Boolean,
        currentPage: Int,
    ): Pair<Int, Boolean> =
        if (hasRooms && failedAppend) (currentPage + 1) to true
        else 1 to false

    /**
     * Whether a failed load blocks auto load-more. Only a failed
     * append blocks it (retrying that page automatically loops);
     * a failed refresh must not freeze paging of the kept list.
     */
    fun blocksAutoLoadMore(loadFailed: Boolean, failedAppend: Boolean): Boolean =
        loadFailed && failedAppend

    /**
     * Whether the category list must (re)fetch on entry. A manual
     * retry bumps [retry]; once that retry has been handled,
     * returning from the player must keep the loaded categories
     * and selection instead of refetching and resetting to the
     * top level on every return (retry stayed > 0 forever).
     */
    enum class LoadRequestAction { RUN, QUEUE_REFRESH, IGNORE }

    /**
     * What a list load request does while another load is in
     * flight. A pull-refresh during an auto load-more used to be
     * silently dropped (the loading guard returned), so the
     * spinner spun, stopped, and the stale list stayed. Queue
     * exactly one refresh to run when the in-flight load ends;
     * a second load-more (or a refresh already queued) is ignored.
     */
    fun onLoadRequest(
        loading: Boolean,
        append: Boolean,
        refreshQueued: Boolean,
    ): LoadRequestAction = when {
        !loading -> LoadRequestAction.RUN
        !append && !refreshQueued -> LoadRequestAction.QUEUE_REFRESH
        else -> LoadRequestAction.IGNORE
    }

    fun shouldFetchCategories(
        loaded: Boolean,
        retry: Int,
        handledRetry: Int,
    ): Boolean = !loaded || retry != handledRetry
}
