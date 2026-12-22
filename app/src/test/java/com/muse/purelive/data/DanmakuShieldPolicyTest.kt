package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertNull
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
        assertEquals("spam", DanmakuShieldPolicy.matchedKeyword("this is SPAM text", w))
        assertEquals("引流", DanmakuShieldPolicy.matchedKeyword("快来引流加群", w))
        assertEquals("spam", DanmakuShieldPolicy.matchedKeyword("aSpAmb", w))
        assertNull(DanmakuShieldPolicy.matchedKeyword("前方高能", w))
    }

    @Test fun filterEmptyListAndBlankKeywordPass() {
        assertNull(DanmakuShieldPolicy.matchedKeyword("anything", emptyList()))
        assertNull(DanmakuShieldPolicy.matchedKeyword("anything", listOf("", "  ")))
    }

    @Test fun keywordCutAtCapHasNoTrailingSpace() {
        val raw = "a".repeat(39) + " bbbb"
        assertEquals(listOf("a".repeat(39)),
            DanmakuShieldPolicy.normalize(listOf(raw)))
        assertEquals(listOf("a".repeat(39)),
            DanmakuShieldPolicy.add(emptyList(), raw))
    }

    @Test fun wordListIsCapped() {
        val many = (1..250).map { "w$it" }
        assertEquals(DanmakuShieldPolicy.MAX_WORDS,
            DanmakuShieldPolicy.normalize(many).size)
        val full = DanmakuShieldPolicy.normalize(many)
        assertEquals(full, DanmakuShieldPolicy.add(full, "新词"))
        // Duplicate on a full list is still a no-op, not an error.
        assertEquals(full, DanmakuShieldPolicy.add(full, "W1"))
    }

    @Test fun leadingSpacesDoNotEatTheKeyword() {
        // Input is not pre-truncated: trim happens before the cap.
        val raw = " ".repeat(30) + "广告引流"
        assertEquals("广告引流", DanmakuShieldPolicy.normalizedWord(raw))
        assertEquals(listOf("广告引流"),
            DanmakuShieldPolicy.add(emptyList(), raw))
    }

    @Test fun `addOutcome explains silent no-ops`() {
        assertEquals(DanmakuShieldPolicy.AddOutcome.ADDED,
            DanmakuShieldPolicy.addOutcome(listOf("广告"), "刷屏"))
        assertEquals(DanmakuShieldPolicy.AddOutcome.BLANK,
            DanmakuShieldPolicy.addOutcome(emptyList(), "  "))
        assertEquals(DanmakuShieldPolicy.AddOutcome.DUPLICATE,
            DanmakuShieldPolicy.addOutcome(listOf("Spam"), " spam "))
        val full = (1..DanmakuShieldPolicy.MAX_WORDS).map { "w$it" }
        assertEquals(DanmakuShieldPolicy.AddOutcome.FULL,
            DanmakuShieldPolicy.addOutcome(full, "new"))
        assertEquals(DanmakuShieldPolicy.AddOutcome.DUPLICATE,
            DanmakuShieldPolicy.addOutcome(full, "w1"))
    }

    @Test fun capIsCodePointSafeAndTruncationIsReported() {
        val raw = "a".repeat(39) + "😀extra"
        val stored = DanmakuShieldPolicy.normalizedWord(raw)
        assertEquals("a".repeat(39) + "😀", stored)
        assertTrue(DanmakuShieldPolicy.wasTruncated(raw))
        assertEquals(DanmakuShieldPolicy.AddOutcome.ADDED_TRUNCATED,
            DanmakuShieldPolicy.addOutcome(emptyList(), "x".repeat(41)))
    }
}
