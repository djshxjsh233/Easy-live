package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinQualitiesTest {
    @Test fun ladderOrderedHighToLowWithHlsBeforeFlv() {
        val q = DouyinQualities.fromMaps(
            hls = mapOf("SD1" to "https://h/sd1", "FULL_HD1" to "https://h/full", "HD1" to "https://h/hd1"),
            flv = mapOf("FULL_HD1" to "https://f/full", "HD1" to "https://f/hd1"),
        )
        assertEquals(listOf("原画", "超清", "标清"), q.map { it.label })
        assertEquals(listOf("https://h/full", "https://f/full"), q[0].urls)
        assertEquals(listOf("https://h/sd1"), q[2].urls)
    }

    @Test fun flvOnlyQualityStillOfferedAndBadUrlsDropped() {
        val q = DouyinQualities.fromMaps(
            hls = mapOf("HD1" to ""),
            flv = mapOf("HD1" to "https://f/hd1", "SD2" to "not-a-url"),
        )
        assertEquals(listOf("超清"), q.map { it.label })
        assertEquals(listOf("https://f/hd1"), q[0].urls)
    }

    @Test fun emptyMapsGiveNoQualities() {
        assertTrue(DouyinQualities.fromMaps(emptyMap(), emptyMap()).isEmpty())
    }

    @Test fun originRanksHighestCaseInsensitively() {
        // ORIGIN is the top quality (shared fetch rank), not an
        // alphabetical extra below SD1; lowercase keys rank too.
        val q = DouyinQualities.fromMaps(
            hls = mapOf("origin" to "https://h/origin",
                "SD1" to "https://h/sd1", "FULL_HD1" to "https://h/full"),
            flv = mapOf("ORIGIN" to "https://f/origin"),
        )
        assertEquals(listOf("原画", "标清"), q.map { it.label })
        assertEquals(setOf("https://h/origin", "https://h/full", "https://f/origin"), q[0].urls.toSet())
    }

    @Test fun unknownEnglishKeysDropped() {
        val q = DouyinQualities.fromMaps(
            hls = mapOf("WEIRD" to "https://h/weird", "SD1" to "https://h/sd1"),
            flv = emptyMap(),
        )
        assertEquals(listOf("标清"), q.map { it.label })
    }
}
