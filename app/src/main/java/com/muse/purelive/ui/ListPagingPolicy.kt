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
        hasRefreshError: Boolean = false,
    ): Pair<Int, Boolean> = when {
        // A failed append retries its page first; the refresh
        // error underneath resurfaces (with its own retry) once
        // paging works again.
        hasRooms && failedAppend -> (currentPage + 1) to true
        // A standing refresh error retries the refresh itself,
        // even after a later append succeeded over it.
        hasRefreshError -> 1 to false
        else -> 1 to false
    }

    /**
     * Refresh-error bookkeeping, kept separate from the transient
     * status line. A failed pull-refresh used to be overwritten by
     * the next auto load-more ("加载中…" hid it, append success
     * cleared it), so the user never saw that the list was stale
     * and got no retry. The refresh error now survives append
     * loads and is cleared only by a successful refresh or by the
     * user manually retrying the refresh.
     */
    fun refreshErrorOnLoadStart(
        current: String?, append: Boolean,
    ): String? = if (append) current else null

    fun refreshErrorOnSuccess(
        current: String?, append: Boolean,
    ): String? = if (append) current else null

    fun refreshErrorOnFailure(
        current: String?, append: Boolean, message: String,
    ): String? = if (append) current else message

    /**
     * Status line when a load starts: an append must not paint
     * over a standing refresh error with "加载中…".
     */
    fun statusOnLoadStart(refreshError: String?, append: Boolean): String =
        if (append && refreshError != null) refreshError else "加载中…"

    /**
     * Status line after a successful load: append success restores
     * the standing refresh error instead of clearing the slate.
     */
    fun statusOnSuccess(
        refreshError: String?, append: Boolean, roomsEmpty: Boolean,
        emptyText: String,
    ): String? = when {
        roomsEmpty -> emptyText
        append -> refreshError
        else -> null
    }

    /**
     * Whether the status row renders. A standing refresh error
     * stays visible even while an append load is in flight (the
     * old rule hid every status during loading when rooms were on
     * screen, which is exactly how the refresh error vanished).
     */
    fun shouldShowStatus(
        status: String?,
        refreshError: String?,
        roomsEmpty: Boolean,
        loading: Boolean,
    ): Boolean {
        if (status == null) return false
        if (roomsEmpty) return true
        if (refreshError != null && status == refreshError) return true
        return !loading && status != "加载中…"
    }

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

    /** Events that may move the category room grid's scroll. */
    enum class CategoryScrollEvent {
        SELECT_OR_REFRESH_SUCCESS, APPEND_SUCCESS, RETURN_FROM_PLAYER,
    }

    /**
     * The category grid state is hoisted across categories (so
     * returning from the player keeps the list), but that also
     * carried a deep scroll into a freshly selected category:
     * the new rooms opened parked at the tail and auto-appended.
     * A successful select/refresh (non-append) resets to the top;
     * appends and returning from the player keep the position.
     */
    fun shouldResetCategoryScroll(event: CategoryScrollEvent): Boolean =
        event == CategoryScrollEvent.SELECT_OR_REFRESH_SUCCESS

    /**
     * Merge a fetched page into the shown list: existing rooms
     * keep their order but take the fresh copy's fields (the old
     * distinctBy kept the stale first copy, so viewer counts /
     * titles / covers never updated on append), new rooms append
     * in page order, duplicates inside the page merge the same
     * way. [merge] combines (old, fresh) for one key.
     */
    fun <T, K> mergePage(
        existing: List<T>, page: List<T>,
        key: (T) -> K, merge: (T, T) -> T,
    ): List<T> {
        val byKey = LinkedHashMap<K, T>()
        for (item in existing) {
            val k = key(item)
            val old = byKey[k]
            byKey[k] = if (old == null) item else merge(old, item)
        }
        for (item in page) {
            val k = key(item)
            val old = byKey[k]
            byKey[k] = if (old == null) item else merge(old, item)
        }
        return byKey.values.toList()
    }

    /**
     * A cancelled load may only touch the hoisted list state when
     * it is still the latest generation: the blocking IO behind a
     * cancelled scope returns late, and its cancellation callback
     * used to clear loading/refreshQueued (or paint "加载未完成")
     * over a newer load that had already started on the same state.
     */
    fun shouldApplyCancellation(gen: Int, loadGen: Int): Boolean =
        gen == loadGen

    /**
     * A cancelled load with nothing on screen must surface a
     * retryable failure, not a blank grid: the hot list only
     * reset `loaded` (relying on the entry effect re-running)
     * and cleared status, so a quick return before the effect
     * re-ran -- or a cancellation that did not dispose the
     * page -- left an empty list with no retry. With rooms on
     * screen the kept list stands and no failure is painted.
     */
    fun cancellationShowsFailure(roomsEmpty: Boolean): Boolean =
        roomsEmpty

    /**
     * A refresh queued behind a load that then gets cancelled
     * must still run: the cancellation handler used to clear
     * the queue flag, so the pull-refresh the user asked for
     * silently never happened. When the page scope is still
     * alive it runs at once; when the page is gone the flag
     * stays set and the entry effect honours it on return.
     */
    enum class QueuedRefreshOnCancel { RUN_NOW, KEEP_FOR_ENTRY, NONE }

    fun queuedRefreshOnCancel(
        refreshQueued: Boolean, scopeActive: Boolean,
    ): QueuedRefreshOnCancel = when {
        !refreshQueued -> QueuedRefreshOnCancel.NONE
        scopeActive -> QueuedRefreshOnCancel.RUN_NOW
        else -> QueuedRefreshOnCancel.KEEP_FOR_ENTRY
    }

    fun shouldFetchCategories(
        loaded: Boolean,
        retry: Int,
        handledRetry: Int,
    ): Boolean = !loaded || retry != handledRetry
}
