package com.muse.purelive.site

/** Pure paging decision for native search, JVM-testable. */
object NativeSearchPolicy {
    /** Fetch page 2 only when page 1 looks full and has no exact
     *  nickname/title hit: a full fuzzy page used to bury the
     *  target on page 2 forever. Thresholds sit below each site's
     *  requested page size (40; kuaishou page size unmeasured, so
     *  a lower bar) because live filters drop some rows. */
    fun shouldFetchSecondPage(
        site: String, firstCount: Int, hasExact: Boolean,
    ): Boolean = shouldFetchNextPage(site, firstCount, hasExact, addedNew = true)

    /**
     * Same fullness/exact rule for page 3: two full fuzzy pages
     * (80 rows) still buried a cold anchor whose exact room sat
     * on page 3, and search stopped at page 2. [addedNew] is
     * whether the previous page contributed any room not already
     * seen -- a site that repeats page 1 for page=2 (measured on
     * kuaishou non-gameboard lists) must not be paged again.
     * Capped at page 3 by the caller; deeper is the hot pool's
     * job, not an unbounded native crawl.
     */
    fun shouldFetchNextPage(
        site: String, prevRawCount: Int, hasExact: Boolean,
        addedNew: Boolean,
    ): Boolean {
        if (hasExact || prevRawCount <= 0 || !addedNew) return false
        // Douyin asks count=30 and extract() drops non-live rows,
        // so a full page can land well under 30 rooms.
        val threshold = when (site) {
            "快手" -> 15
            "抖音" -> 20
            else -> 30
        }
        return prevRawCount >= threshold
    }
    fun hasExact(keyword: String, names: List<Pair<String, String>>): Boolean {
        // Same normalization as RoomSearch.tier (lowercase,
        // whitespace-free): trim-only comparison missed the
        // tier-0 hit "小 明" vs "小明" and fetched page 2 (or
        // deepened) despite already holding the exact anchor.
        val kw = RoomSearch.norm(keyword)
        if (kw.isEmpty()) return false
        return names.any { (nick, title) ->
            RoomSearch.norm(nick) == kw ||
                RoomSearch.norm(title) == kw }
    }
}
