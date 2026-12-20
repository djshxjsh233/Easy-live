package com.muse.purelive.ui

/**
 * Pure decision logic for the search dialog's session invalidation,
 * JVM unit-testable.
 *
 * Editing the keyword must invalidate both shown results and a search
 * still in flight: bumping the generation only when results were
 * already shown let a slow search for the old keyword land after the
 * user had typed a new one, presenting rooms that no longer match
 * the input (and tapping one opened the wrong room).
 */
object SearchSessionPolicy {
    /** True when an edit must drop results / supersede the search. */
    fun invalidateOnEdit(searching: Boolean, hasResults: Boolean): Boolean =
        searching || hasResults

    /**
     * Whether search [seq] may still write shared state (the
     * kuaishou pool cache) when the latest issued search is
     * [latestSeq]. Cancelling the coroutine does not stop blocking
     * IO already in flight, so a superseded search can finish after
     * its replacement started; without this gate its stale pool
     * overwrote the newer search's cache. Seq 0 is the unsequenced
     * smoke/self-test path, which always may write.
     */
    fun canWriteCache(seq: Long, latestSeq: Long): Boolean =
        seq == 0L || seq == latestSeq

    /** True when search [seq] has been superseded by a newer one. */
    fun isSuperseded(seq: Long, latestSeq: Long): Boolean =
        seq != 0L && seq != latestSeq

    /**
     * Whether keyboard-submit input is a pasted link / stream URL
     * rather than a keyword. Pressing the keyboard search key on
     * a pasted room link keyword-searched the whole URL text and
     * recorded it as search history, instead of opening the room
     * like the 播放房间号/链接 button does. Plain anchor names
     * (even alphanumeric ones) stay keyword searches.
     */
    fun isLinkLikeInput(input: String): Boolean {
        val text = input.trim().lowercase()
        if (text.isEmpty()) return false
        if ("://" in text) {
            // A keyword merely containing :// (no dotted host) is
            // still a keyword; only a real URL host is a link.
            val host = text.substringAfter("://")
                .substringBefore('/').substringBefore('?')
            if ('.' in host) return true
        }
        val hosts = listOf(
            "live.bilibili.com/", "bilibili.com/", "douyu.com/",
            "huya.com/", "live.douyin.com/", "douyin.com/",
            "live.kuaishou.com/", "kuaishou.com/",
            "v.douyin.com/", "b23.tv/")
        if (hosts.any { it in text }) return true
        val path = text.substringBefore('?').substringBefore('#')
        // Require a path slash, matching RoomLinkParser's
        // schemeless-stream rule: a bare "xxx.flv" anchor name is
        // a keyword, not a stream.
        return '/' in path &&
            (path.endsWith(".flv") || path.endsWith(".m3u8"))
    }

    /** Results shown before the user expands the list. */
    const val RESULT_PAGE = 30

    /** take(30) with no way to see the rest hid exact matches
     *  ranked below fuzzy ones; expanded shows everything. */
    fun visibleResultCount(total: Int, expanded: Boolean): Int =
        if (expanded) total.coerceAtLeast(0)
        else minOf(total.coerceAtLeast(0), RESULT_PAGE)

    fun canExpandResults(total: Int, expanded: Boolean): Boolean =
        !expanded && total > RESULT_PAGE
}
