package com.muse.purelive.site

/**
 * Pure decisions for the kuaishou search-pool cache, JVM-testable.
 *
 * The cached pool used to be a bare (timestamp, rooms) pair: a pool
 * built with some boards failed, or only deepened to board page 2,
 * answered the next keyword for 90s even when it found nothing --
 * the anchor sitting on a failed board or on page 3 read as
 * "not live" until the cache expired. The cache now carries how
 * deep it went and whether that depth was fetched completely, and
 * a shallow/incomplete pool only answers an exact anchor match;
 * anything weaker re-deepens instead of answering from the cache.
 */
object KsSearchCachePolicy {
    /** How long a cached pool may answer at all. */
    const val TTL_MS = 90_000L

    /** Board depth that counts as fully deepened (phase 3). */
    const val FULL_DEPTH = 3

    enum class CacheHitAction {
        /** Answer from the cached pool. */
        USE,

        /** Pool is fresh but shallow/incomplete and the hit is
         *  empty or non-exact: fetch deeper instead of answering. */
        DEEPEN,

        /** Pool is stale: ignore it and search from scratch. */
        MISS,
    }

    /**
     * Whether a freshly built pool may be cached. Only a pool whose
     * every board/native source succeeded is cached: caching a
     * partial pool made its missing boards look like "anchor not
     * live" for the whole TTL. [depth] is recorded with the pool;
     * completeness for hit purposes is [isComplete].
     */
    /**
     * Phase 2 (board page 2 + home samples) may only stop the
     * search on an exact anchor match. A merely fuzzy hit used to
     * return here, so the exact anchor sitting on board page 3
     * was never reached -- the fuzzy namesakes answered instead.
     * Empty and fuzzy both deepen to phase 3 (deadline permitting).
     */
    fun shouldStopAfterPhase2(hasExactHit: Boolean): Boolean =
        hasExactHit

    fun shouldCache(firstErrorPresent: Boolean, poolEmpty: Boolean): Boolean =
        !firstErrorPresent && !poolEmpty

    /**
     * Cache/empty-result decisions look at board failures only.
     * The author-search endpoint (and home samples) failing used
     * to poison firstError: a complete board pool was never
     * cached, and an empty result threw the author error as if
     * the boards had failed. Author/home errors are logged, not
     * decision inputs.
     */
    fun decisionError(boardErrorPresent: Boolean): Boolean =
        boardErrorPresent

    /** A pool is complete only when fully deepened without errors. */
    fun isComplete(depth: Int, firstErrorPresent: Boolean): Boolean =
        depth >= FULL_DEPTH && !firstErrorPresent

    /**
     * What a cache hit does. [ageMs] is measured from when the
     * pool fetch *started*, not when it finished, so a slow build
     * does not extend the pool's life past the TTL. An exact anchor
     * match answers from any fresh pool; an empty or merely fuzzy
     * hit from a shallow/incomplete pool must deepen, because the
     * anchor may sit deeper than the cached pool went.
     */
    fun cacheHitAction(
        ageMs: Long,
        depth: Int,
        complete: Boolean,
        hasExactHit: Boolean,
        hasAnyHit: Boolean,
    ): CacheHitAction = when {
        ageMs < 0 || ageMs >= TTL_MS -> CacheHitAction.MISS
        hasExactHit -> CacheHitAction.USE
        complete && depth >= FULL_DEPTH -> CacheHitAction.USE
        // Empty/fuzzy from a shallow or incomplete pool proves
        // nothing; deepen. (hasAnyHit is part of the decision
        // surface so callers/tests state it explicitly; a fuzzy
        // hit deepens exactly like an empty one.)
        !hasAnyHit || !complete || depth < FULL_DEPTH ->
            CacheHitAction.DEEPEN
        else -> CacheHitAction.USE
    }
}
