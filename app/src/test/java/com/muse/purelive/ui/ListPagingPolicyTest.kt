package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ListPagingPolicyTest {
    @Test fun `loads more when within two rows of the end`() {
        assertTrue(ListPagingPolicy.shouldAutoLoadMore(26, 30, loading = false, endReached = false))
        assertTrue(ListPagingPolicy.shouldAutoLoadMore(29, 30, loading = false, endReached = false))
    }

    @Test fun `does not load while far from the end`() {
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(10, 30, loading = false, endReached = false))
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(25, 30, loading = false, endReached = false))
    }

    @Test fun `never loads while loading, at end, or empty`() {
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(29, 30, loading = true, endReached = false))
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(29, 30, loading = false, endReached = true))
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(-1, 0, loading = false, endReached = false))
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(-1, 30, loading = false, endReached = false))
    }

    @Test fun `failed page does not auto retry from the bottom`() {
        assertFalse(ListPagingPolicy.shouldAutoLoadMore(29, 30, loading = false, endReached = false, loadFailed = true))
    }

    @Test fun `short first page that fits the screen loads the next page`() {
        assertTrue(ListPagingPolicy.shouldAutoLoadMore(5, 6, loading = false, endReached = false))
    }

    @Test fun `retry reloads page one after a failed refresh`() {
        // Rooms kept on screen + refresh failed: retry must refresh,
        // not load-more the next page over the stale list.
        assertEquals(1 to false,
            ListPagingPolicy.retryTarget(hasRooms = true, failedAppend = false, currentPage = 3))
        assertEquals(1 to false,
            ListPagingPolicy.retryTarget(hasRooms = false, failedAppend = true, currentPage = 3))
    }

    @Test fun `retry loads next page only after a failed append`() {
        assertEquals(4 to true,
            ListPagingPolicy.retryTarget(hasRooms = true, failedAppend = true, currentPage = 3))
    }

    @Test fun `only a failed append blocks auto load more`() {
        assertTrue(ListPagingPolicy.blocksAutoLoadMore(loadFailed = true, failedAppend = true))
        assertFalse(ListPagingPolicy.blocksAutoLoadMore(loadFailed = true, failedAppend = false))
        assertFalse(ListPagingPolicy.blocksAutoLoadMore(loadFailed = false, failedAppend = true))
    }

    @Test fun `categories fetch on first entry and unhandled retry only`() {
        assertTrue(ListPagingPolicy.shouldFetchCategories(loaded = false, retry = 0, handledRetry = 0))
        assertFalse(ListPagingPolicy.shouldFetchCategories(loaded = true, retry = 0, handledRetry = 0))
        assertTrue(ListPagingPolicy.shouldFetchCategories(loaded = true, retry = 1, handledRetry = 0))
        // Returning from the player after that retry was handled
        // keeps categories/selection instead of resetting.
        assertFalse(ListPagingPolicy.shouldFetchCategories(loaded = true, retry = 1, handledRetry = 1))
    }

    @Test fun `pull refresh during load more queues once`() {
        val run = ListPagingPolicy.LoadRequestAction.RUN
        val queue = ListPagingPolicy.LoadRequestAction.QUEUE_REFRESH
        val ignore = ListPagingPolicy.LoadRequestAction.IGNORE
        assertEquals(run, ListPagingPolicy.onLoadRequest(
            loading = false, append = false, refreshQueued = false))
        assertEquals(run, ListPagingPolicy.onLoadRequest(
            loading = false, append = true, refreshQueued = false))
        // Refresh while a load is in flight: queue, don't drop.
        assertEquals(queue, ListPagingPolicy.onLoadRequest(
            loading = true, append = false, refreshQueued = false))
        // Already queued / duplicate load-more: ignore.
        assertEquals(ignore, ListPagingPolicy.onLoadRequest(
            loading = true, append = false, refreshQueued = true))
        assertEquals(ignore, ListPagingPolicy.onLoadRequest(
            loading = true, append = true, refreshQueued = false))
    }

    @Test fun `refresh error survives append loads`() {
        val err = "刷新失败"
        // Append start/success/failure never clear it; only a
        // manual refresh start or a successful refresh does.
        assertEquals(err, ListPagingPolicy.refreshErrorOnLoadStart(err, append = true))
        assertEquals(null, ListPagingPolicy.refreshErrorOnLoadStart(err, append = false))
        assertEquals(err, ListPagingPolicy.refreshErrorOnSuccess(err, append = true))
        assertEquals(null, ListPagingPolicy.refreshErrorOnSuccess(err, append = false))
        assertEquals(err, ListPagingPolicy.refreshErrorOnFailure(err, append = true, "分页失败"))
        assertEquals("新失败", ListPagingPolicy.refreshErrorOnFailure(err, append = false, "新失败"))
    }

    @Test fun `append does not paint over refresh error`() {
        assertEquals("刷新失败",
            ListPagingPolicy.statusOnLoadStart("刷新失败", append = true))
        assertEquals("加载中…",
            ListPagingPolicy.statusOnLoadStart("刷新失败", append = false))
        assertEquals("加载中…",
            ListPagingPolicy.statusOnLoadStart(null, append = true))
        // Append success restores the refresh error as the status.
        assertEquals("刷新失败", ListPagingPolicy.statusOnSuccess(
            "刷新失败", append = true, roomsEmpty = false, emptyText = "空"))
        assertEquals(null, ListPagingPolicy.statusOnSuccess(
            null, append = false, roomsEmpty = false, emptyText = "空"))
        assertEquals("空", ListPagingPolicy.statusOnSuccess(
            "刷新失败", append = true, roomsEmpty = true, emptyText = "空"))
    }

    @Test fun `refresh error stays visible during append loading`() {
        assertTrue(ListPagingPolicy.shouldShowStatus(
            "刷新失败", "刷新失败", roomsEmpty = false, loading = true))
        assertFalse(ListPagingPolicy.shouldShowStatus(
            "加载中…", null, roomsEmpty = false, loading = true))
        assertTrue(ListPagingPolicy.shouldShowStatus(
            "加载中…", null, roomsEmpty = true, loading = true))
        assertFalse(ListPagingPolicy.shouldShowStatus(
            null, "刷新失败", roomsEmpty = false, loading = false))
    }

    @Test fun `retry prefers failed append then standing refresh error`() {
        assertEquals(4 to true, ListPagingPolicy.retryTarget(
            hasRooms = true, failedAppend = true, currentPage = 3,
            hasRefreshError = true))
        assertEquals(1 to false, ListPagingPolicy.retryTarget(
            hasRooms = true, failedAppend = false, currentPage = 3,
            hasRefreshError = true))
    }

    @Test fun `category scroll resets on select or refresh success only`() {
        val e = ListPagingPolicy.CategoryScrollEvent.entries
        assertTrue(ListPagingPolicy.shouldResetCategoryScroll(
            ListPagingPolicy.CategoryScrollEvent.SELECT_OR_REFRESH_SUCCESS))
        assertFalse(ListPagingPolicy.shouldResetCategoryScroll(
            ListPagingPolicy.CategoryScrollEvent.APPEND_SUCCESS))
        // Returning from the player keeps list and scroll.
        assertFalse(ListPagingPolicy.shouldResetCategoryScroll(
            ListPagingPolicy.CategoryScrollEvent.RETURN_FROM_PLAYER))
        assertEquals(3, e.size)
    }

    @Test fun `mergePage takes fresh fields keeps order appends new`() {
        val existing = listOf("a" to 1, "b" to 2, "c" to 3)
        val page = listOf("b" to 20, "d" to 4, "a" to 10, "d" to 40)
        val merged = ListPagingPolicy.mergePage(
            existing, page, key = { it.first },
            merge = { _, fresh -> fresh })
        // Shown order kept, fresh values win, new key appended
        // once with its latest copy.
        assertEquals(
            listOf("a" to 10, "b" to 20, "c" to 3, "d" to 40), merged)
        // First page (no existing) dedupes within itself.
        assertEquals(listOf("x" to 2), ListPagingPolicy.mergePage(
            emptyList(), listOf("x" to 1, "x" to 2),
            key = { it.first }, merge = { _, fresh -> fresh }))
    }

    @Test fun staleCancellationDoesNotTouchNewLoad() {
        assertTrue(ListPagingPolicy.shouldApplyCancellation(3, 3))
        assertTrue(!ListPagingPolicy.shouldApplyCancellation(2, 3))
    }

    @Test fun `cancelled empty list shows failure kept list does not`() {
        assertTrue(ListPagingPolicy.cancellationShowsFailure(roomsEmpty = true))
        assertFalse(ListPagingPolicy.cancellationShowsFailure(roomsEmpty = false))
    }

    @Test fun queuedRefreshSurvivesCancellation() {
        assertEquals(ListPagingPolicy.QueuedRefreshOnCancel.RUN_NOW,
            ListPagingPolicy.queuedRefreshOnCancel(
                refreshQueued = true, scopeActive = true))
        assertEquals(ListPagingPolicy.QueuedRefreshOnCancel.KEEP_FOR_ENTRY,
            ListPagingPolicy.queuedRefreshOnCancel(
                refreshQueued = true, scopeActive = false))
        assertEquals(ListPagingPolicy.QueuedRefreshOnCancel.NONE,
            ListPagingPolicy.queuedRefreshOnCancel(
                refreshQueued = false, scopeActive = true))
    }
}
