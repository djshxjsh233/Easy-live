package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchSessionPolicyTest {
    @Test fun `editing during an in-flight search invalidates it`() {
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = true, hasResults = false))
    }

    @Test fun `editing after results are shown invalidates them`() {
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = false, hasResults = true))
        assertTrue(SearchSessionPolicy.invalidateOnEdit(searching = true, hasResults = true))
    }

    @Test fun `editing an idle empty dialog invalidates nothing`() {
        assertFalse(SearchSessionPolicy.invalidateOnEdit(searching = false, hasResults = false))
    }
}
