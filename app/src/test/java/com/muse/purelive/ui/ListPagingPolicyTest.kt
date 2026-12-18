package com.muse.purelive.ui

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
}
