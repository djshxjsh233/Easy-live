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
    ): Boolean {
        if (hasExact || firstCount <= 0) return false
        val threshold = if (site == "快手") 15 else 30
        return firstCount >= threshold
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
