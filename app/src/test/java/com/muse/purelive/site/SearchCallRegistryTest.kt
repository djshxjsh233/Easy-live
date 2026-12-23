package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SearchCallRegistryTest {
    @Test fun cancelAbortsOnlyThatSearchsCalls() {
        val token = SearchCallRegistry.newToken()
        val other = SearchCallRegistry.newToken()
        var cancelled = 0
        var otherCancelled = 0
        SearchCallRegistry.withToken(token) {
            SearchCallRegistry.registerCurrent { cancelled++ }
            SearchCallRegistry.registerCurrent { cancelled++ }
        }
        SearchCallRegistry.withToken(other) {
            SearchCallRegistry.registerCurrent { otherCancelled++ }
        }
        assertEquals(2, SearchCallRegistry.activeCount(token))
        assertEquals(2, SearchCallRegistry.cancel(token))
        assertEquals(2, cancelled)
        assertEquals(0, otherCancelled)
        assertEquals(0, SearchCallRegistry.activeCount(token))
        SearchCallRegistry.clear(token)
        SearchCallRegistry.clear(other)
    }

    @Test fun registerAfterCancelCancelsImmediately() {
        val token = SearchCallRegistry.newToken()
        SearchCallRegistry.cancel(token)
        var cancelled = 0
        SearchCallRegistry.withToken(token) {
            SearchCallRegistry.registerCurrent { cancelled++ }
        }
        assertEquals(1, cancelled)
        SearchCallRegistry.clear(token)
    }

    @Test fun outsideSearchRegistersNothing() {
        assertNull(SearchCallRegistry.currentToken())
        assertNull(SearchCallRegistry.registerCurrent { })
    }

    @Test fun unregisterRemovesCallAndTokenRestores() {
        val token = SearchCallRegistry.newToken()
        var cancelled = 0
        SearchCallRegistry.withToken(token) {
            val unregister =
                SearchCallRegistry.registerCurrent { cancelled++ }
            unregister?.invoke()
            assertEquals(token, SearchCallRegistry.currentToken())
        }
        assertNull(SearchCallRegistry.currentToken())
        assertEquals(0, SearchCallRegistry.cancel(token))
        assertEquals(0, cancelled)
        SearchCallRegistry.clear(token)
    }
}
