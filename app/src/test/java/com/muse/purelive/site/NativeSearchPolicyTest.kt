package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NativeSearchPolicyTest {
    @Test fun secondPageOnlyWhenFullAndNoExact() {
        assertTrue(NativeSearchPolicy.shouldFetchSecondPage("斗鱼", 35, false))
        assertFalse(NativeSearchPolicy.shouldFetchSecondPage("斗鱼", 35, true))
        assertFalse(NativeSearchPolicy.shouldFetchSecondPage("斗鱼", 10, false))
        assertTrue(NativeSearchPolicy.shouldFetchSecondPage("快手", 15, false))
        assertFalse(NativeSearchPolicy.shouldFetchSecondPage("快手", 0, false))
    }
    @Test fun exactMatchesNicknameOrTitle() {
        assertTrue(NativeSearchPolicy.hasExact("主播",
            listOf("主播" to "标题")))
        assertTrue(NativeSearchPolicy.hasExact("标题",
            listOf("别人" to "标题")))
        assertFalse(NativeSearchPolicy.hasExact("主播",
            listOf("主播A" to "标题")))
    }

    @Test fun hasExactUsesTierNormalization() {
        // Whitespace/case variants are tier-0 exact in RoomSearch.
        assertEquals(true, NativeSearchPolicy.hasExact(
            "小明", listOf("小 明" to "")))
        assertEquals(true, NativeSearchPolicy.hasExact(
            "ABC", listOf("a b c" to "")))
        assertEquals(false, NativeSearchPolicy.hasExact(
            "小明", listOf("小明同学" to "")))
        assertEquals(false, NativeSearchPolicy.hasExact(
            "  ", listOf("" to "")))
    }

    @Test fun thirdPageSameRulePlusAddedNew() {
        // Full fuzzy page 2 that added rooms: fetch page 3.
        assertTrue(NativeSearchPolicy.shouldFetchNextPage(
            "斗鱼", 40, hasExact = false, addedNew = true))
        // Exact hit already in hand: stop.
        assertFalse(NativeSearchPolicy.shouldFetchNextPage(
            "斗鱼", 40, hasExact = true, addedNew = true))
        // Short page 2: index exhausted.
        assertFalse(NativeSearchPolicy.shouldFetchNextPage(
            "斗鱼", 12, hasExact = false, addedNew = true))
        // Repeat-page site: page 2 added nothing new.
        assertFalse(NativeSearchPolicy.shouldFetchNextPage(
            "斗鱼", 40, hasExact = false, addedNew = false))
        assertTrue(NativeSearchPolicy.shouldFetchNextPage(
            "快手", 15, hasExact = false, addedNew = true))
    }

    @Test fun douyinPagesAtLowerFullnessThreshold() {
        // Douyin count=30 with live filtering: 20 rows is a full page.
        assertTrue(NativeSearchPolicy.shouldFetchNextPage(
            "抖音", 20, hasExact = false, addedNew = true))
        assertFalse(NativeSearchPolicy.shouldFetchNextPage(
            "抖音", 19, hasExact = false, addedNew = true))
        assertFalse(NativeSearchPolicy.shouldFetchNextPage(
            "抖音", 30, hasExact = true, addedNew = true))
    }
}
