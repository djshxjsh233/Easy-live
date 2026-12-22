package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PreferResolutionPolicyTest {
    // Douyin ladder as built by DouyinQualities.
    private val douyin = listOf("原画", "超清", "高清", "标清")

    @Test fun optionsMatchOriginal() {
        assertEquals(listOf("原画", "蓝光8M", "蓝光4M", "超清", "流畅"),
            PreferResolutionPolicy.OPTIONS)
        assertEquals("原画", PreferResolutionPolicy.DEFAULT)
    }

    @Test fun normalizeFallsBackToOriginal() {
        assertEquals("超清", PreferResolutionPolicy.normalize(" 超清 "))
        assertEquals("原画", PreferResolutionPolicy.normalize(null))
        assertEquals("原画", PreferResolutionPolicy.normalize(""))
        assertEquals("原画", PreferResolutionPolicy.normalize("1080P"))
    }

    @Test fun exactLabelWins() {
        assertEquals(0, PreferResolutionPolicy.pickIndex(douyin, "原画"))
        assertEquals(1, PreferResolutionPolicy.pickIndex(douyin, "超清"))
    }

    @Test fun missingLabelMapsProportionally() {
        // 蓝光8M level 1/4 -> round(0.25 * 3) = 1
        assertEquals(1, PreferResolutionPolicy.pickIndex(douyin, "蓝光8M"))
        // 蓝光4M level 2/4 -> round(0.5 * 3) = 2 (Kotlin rounds half up)
        assertEquals(2, PreferResolutionPolicy.pickIndex(douyin, "蓝光4M"))
        // 流畅 level 4/4 -> last rung
        assertEquals(3, PreferResolutionPolicy.pickIndex(douyin, "流畅"))
    }

    @Test fun unknownPreferBehavesAsOriginal() {
        assertEquals(0, PreferResolutionPolicy.pickIndex(douyin, "bogus"))
    }

    @Test fun emptyLadderPicksNothing() {
        assertEquals(-1, PreferResolutionPolicy.pickIndex(emptyList(), "流畅"))
    }

    @Test fun singleRungAlwaysPicked() {
        assertEquals(0, PreferResolutionPolicy.pickIndex(listOf("高清"), "流畅"))
    }

    @Test fun cellularOnlyWhenNoWifi() {
        assertTrue(PreferResolutionPolicy.useCellular(true, false))
        assertFalse(PreferResolutionPolicy.useCellular(true, true))
        assertFalse(PreferResolutionPolicy.useCellular(false, true))
        assertFalse(PreferResolutionPolicy.useCellular(false, false))
    }

    @Test fun refreshVanishedTierLandsNearestNotTop() {
        // Was on index 3 (of 4), fresh ladder has 3 rungs: bottom.
        assertEquals(2, QualityKeepPolicy.nearestIndex(3, 3))
        assertEquals(1, QualityKeepPolicy.nearestIndex(1, 4))
        assertEquals(-1, QualityKeepPolicy.nearestIndex(1, 0))
        // Rank form: ties go to the lower rung, never jump up.
        assertEquals(1, QualityKeepPolicy.nearestByRank(3, listOf(6, 2, 4)))
        assertEquals(0, QualityKeepPolicy.nearestByRank(6, listOf(6, 4)))
    }
}
