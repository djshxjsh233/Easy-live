package com.muse.purelive.site

import com.muse.purelive.site.KsSearchCachePolicy.CacheHitAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KsSearchCachePolicyTest {
    @Test fun `only complete-fetch non-empty pools are cached`() {
        assertTrue(KsSearchCachePolicy.shouldCache(
            firstErrorPresent = false, poolEmpty = false))
        // A board failed: caching would make its anchors read as
        // not-live for the whole TTL.
        assertFalse(KsSearchCachePolicy.shouldCache(
            firstErrorPresent = true, poolEmpty = false))
        assertFalse(KsSearchCachePolicy.shouldCache(
            firstErrorPresent = false, poolEmpty = true))
    }

    @Test fun `complete means fully deepened without errors`() {
        assertTrue(KsSearchCachePolicy.isComplete(3, false))
        assertFalse(KsSearchCachePolicy.isComplete(2, false))
        assertFalse(KsSearchCachePolicy.isComplete(3, true))
    }

    @Test fun `exact hit answers from any fresh pool`() {
        assertEquals(CacheHitAction.USE, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 2, complete = false,
            hasExactHit = true, hasAnyHit = true))
    }

    @Test fun `empty or fuzzy hit on shallow pool deepens`() {
        // Anchor may sit on board page 3: depth-2 pool proving
        // nothing must not answer empty/fuzzy.
        assertEquals(CacheHitAction.DEEPEN, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 2, complete = false,
            hasExactHit = false, hasAnyHit = false))
        assertEquals(CacheHitAction.DEEPEN, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 2, complete = false,
            hasExactHit = false, hasAnyHit = true))
        assertEquals(CacheHitAction.DEEPEN, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 3, complete = false,
            hasExactHit = false, hasAnyHit = false))
    }

    @Test fun `complete deep pool answers empty and fuzzy`() {
        assertEquals(CacheHitAction.USE, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 3, complete = true,
            hasExactHit = false, hasAnyHit = false))
        assertEquals(CacheHitAction.USE, KsSearchCachePolicy.cacheHitAction(
            ageMs = 1_000, depth = 3, complete = true,
            hasExactHit = false, hasAnyHit = true))
    }

    @Test fun `stale pool misses regardless of hit`() {
        assertEquals(CacheHitAction.MISS, KsSearchCachePolicy.cacheHitAction(
            ageMs = KsSearchCachePolicy.TTL_MS, depth = 3, complete = true,
            hasExactHit = true, hasAnyHit = true))
        assertEquals(CacheHitAction.MISS, KsSearchCachePolicy.cacheHitAction(
            ageMs = -1, depth = 3, complete = true,
            hasExactHit = true, hasAnyHit = true))
    }

    @Test fun `phase2 stops only on exact hit`() {
        assertTrue(KsSearchCachePolicy.shouldStopAfterPhase2(true))
        assertFalse(KsSearchCachePolicy.shouldStopAfterPhase2(false))
    }

    @Test fun authorErrorDoesNotBlockCacheOrEmptyDecision() {
        // Decision input is the board error alone.
        assertEquals(false, KsSearchCachePolicy.decisionError(false))
        assertEquals(true, KsSearchCachePolicy.decisionError(true))
        assertEquals(true, KsSearchCachePolicy.shouldCache(
            KsSearchCachePolicy.decisionError(false), poolEmpty = false))
    }
}
