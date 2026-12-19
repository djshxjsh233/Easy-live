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
}
