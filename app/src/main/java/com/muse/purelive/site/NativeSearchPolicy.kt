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
        val kw = keyword.trim()
        return names.any { (nick, title) ->
            nick.trim().equals(kw, ignoreCase = true) ||
                title.trim().equals(kw, ignoreCase = true) }
    }
}
