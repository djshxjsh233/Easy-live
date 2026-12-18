package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchDeadlinePolicyTest {
    @Test
    fun `waits draw from one shared deadline`() {
        val deadline = SearchDeadlinePolicy.deadlineMs(1_000, 30_000)
        assertEquals(31_000, deadline)
        assertEquals(20_000, SearchDeadlinePolicy.remainingMs(deadline, 11_000))
        assertFalse(SearchDeadlinePolicy.expired(deadline, 11_000))
    }

    @Test
    fun `remaining never goes negative past the deadline`() {
        assertEquals(0, SearchDeadlinePolicy.remainingMs(31_000, 45_000))
        assertTrue(SearchDeadlinePolicy.expired(31_000, 31_000))
        assertTrue(SearchDeadlinePolicy.expired(31_000, 45_000))
    }
}
