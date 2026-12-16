package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuShieldPolicyTest {
    @Test fun addTrimsAndIgnoresBlank() {
        var w = DanmakuShieldPolicy.add(emptyList(), "  广告  ")
        assertEquals(listOf("广告"), w)
        w = DanmakuShieldPolicy.add(w, "   ")
        assertEquals(listOf("广告"), w)
        w = DanmakuShieldPolicy.add(w, "")
        assertEquals(listOf("广告"), w)
    }

    @Test fun addDedupesCaseInsensitively() {
        var w = DanmakuShieldPolicy.add(emptyList(), "Spam")
        w = DanmakuShieldPolicy.add(w, "spam")
        w = DanmakuShieldPolicy.add(w, " SPAM ")
        assertEquals(listOf("Spam"), w)
        w = DanmakuShieldPolicy.add(w, "引流")
        assertEquals(listOf("Spam", "引流"), w)
    }

    @Test fun addCapsKeywordLength() {
        val w = DanmakuShieldPolicy.add(emptyList(), "x".repeat(60))
        assertEquals(DanmakuShieldPolicy.MAX_KEYWORD_LENGTH, w.single().length)
    }

    @Test fun removeSingleCaseInsensitively() {
        val w = listOf("Spam", "引流", "广告")
        assertEquals(listOf("引流", "广告"), DanmakuShieldPolicy.remove(w, "spam"))
        assertEquals(w, DanmakuShieldPolicy.remove(w, "不存在"))
    }

    @Test fun normalizeCleansStoredList() {
        assertEquals(
            listOf("广告", "Spam"),
            DanmakuShieldPolicy.normalize(listOf(" 广告 ", "", "  ", "Spam", "spam", "广告")))
    }

    @Test fun filterSubstringCaseInsensitive() {
        val w = listOf("spam", "引流")
        assertTrue(DanmakuShieldPolicy.isShielded("this is SPAM text", w))
        assertTrue(DanmakuShieldPolicy.isShielded("快来引流加群", w))
        assertEquals("spam", DanmakuShieldPolicy.matchedKeyword("aSpAmb", w))
        assertFalse(DanmakuShieldPolicy.isShielded("前方高能", w))
        assertNull(DanmakuShieldPolicy.matchedKeyword("前方高能", w))
    }

    @Test fun filterEmptyListAndBlankKeywordPass() {
        assertFalse(DanmakuShieldPolicy.isShielded("anything", emptyList()))
        assertFalse(DanmakuShieldPolicy.isShielded("anything", listOf("", "  ")))
    }
}
