package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CookieMergePolicyTest {
    @Test fun partialSetCookieKeepsTtwid() {
        val merged = CookieMergePolicy.merge(
            "ttwid=abc; msToken=old", listOf("msToken=new"))
        assertEquals("ttwid=abc; msToken=new", merged)
    }
    @Test fun newNamesAppendAndEmptyExistingWorks() {
        assertEquals("ttwid=x", CookieMergePolicy.merge("", listOf("ttwid=x")))
        assertTrue(CookieMergePolicy.hasTtwid("a=1; ttwid=x"))
        assertFalse(CookieMergePolicy.hasTtwid("msToken=x"))
        assertFalse(CookieMergePolicy.hasTtwid("ttwid="))
    }
}
