package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinCategoryCookiePolicyTest {
    @Test fun cookieTtlThirtyMinutes() {
        assertEquals(30 * 60_000L, DouyinCategoryCookiePolicy.COOKIE_TTL_MS)
        assertTrue(DouyinCategoryCookiePolicy.cookieFresh(1_000L, 2_000L))
        assertFalse(DouyinCategoryCookiePolicy.cookieFresh(
            1_000L, 1_000L + DouyinCategoryCookiePolicy.COOKIE_TTL_MS))
        assertFalse(DouyinCategoryCookiePolicy.cookieFresh(0L, 2_000L))
        assertFalse(DouyinCategoryCookiePolicy.cookieFresh(2_000L, 1_000L))
    }

    @Test fun emptyRoomsRetryOnceWithFreshCookie() {
        assertTrue(DouyinCategoryCookiePolicy.shouldRetryEmpty(
            roomsEmpty = true, alreadyRetried = false))
        assertFalse(DouyinCategoryCookiePolicy.shouldRetryEmpty(
            roomsEmpty = true, alreadyRetried = true))
        assertFalse(DouyinCategoryCookiePolicy.shouldRetryEmpty(
            roomsEmpty = false, alreadyRetried = false))
    }
}
