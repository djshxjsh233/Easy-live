package com.muse.purelive.site

/**
 * Douyin category SSR cookie freshness. The anonymous ttwid
 * cookie was cached for the whole process with no TTL: once
 * risk-controlled, the SSR page returned an empty roomsData
 * and every category showed "该分区暂无直播" until process
 * restart (pull-refresh reused the same bad cookie). Same
 * 30-minute TTL as douyin search's cookie, and an empty
 * roomsData earns one cookie-refresh retry before the
 * category is declared empty.
 */
object DouyinCategoryCookiePolicy {
    const val COOKIE_TTL_MS = 30 * 60_000L

    fun cookieFresh(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs > 0L && nowMs - fetchedAtMs in 0 until COOKIE_TTL_MS

    /** Retry once with a fresh cookie when rooms came back empty. */
    fun shouldRetryEmpty(roomsEmpty: Boolean, alreadyRetried: Boolean): Boolean =
        roomsEmpty && !alreadyRetried
}
