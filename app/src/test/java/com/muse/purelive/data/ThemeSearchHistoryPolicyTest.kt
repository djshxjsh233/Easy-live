package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThemeSearchHistoryPolicyTest {
    @Test fun themeParseDefaultsToSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeModePolicy.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeModePolicy.parse("bogus"))
        assertEquals(ThemeMode.DARK, ThemeModePolicy.parse("DARK"))
        assertEquals(ThemeMode.LIGHT, ThemeModePolicy.parse("LIGHT"))
    }

    @Test fun themeIsDark() {
        assertTrue(ThemeModePolicy.isDark(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(ThemeModePolicy.isDark(ThemeMode.SYSTEM, systemDark = false))
        assertTrue(ThemeModePolicy.isDark(ThemeMode.DARK, systemDark = false))
        assertFalse(ThemeModePolicy.isDark(ThemeMode.LIGHT, systemDark = true))
    }

    @Test fun systemBarIconsContrastWithBackground() {
        // Light theme: dark icons on the light background.
        assertTrue(ThemeModePolicy.lightSystemBarIcons(darkTheme = false, fullscreen = false))
        // Dark theme and fullscreen video: light icons.
        assertFalse(ThemeModePolicy.lightSystemBarIcons(darkTheme = true, fullscreen = false))
        assertFalse(ThemeModePolicy.lightSystemBarIcons(darkTheme = false, fullscreen = true))
        assertFalse(ThemeModePolicy.lightSystemBarIcons(darkTheme = true, fullscreen = true))
    }

    @Test fun historyRecordsNewestFirstAndDedupes() {
        var h = SearchHistoryPolicy.record(emptyList(), "哔哩哔哩", "  甲  ")
        h = SearchHistoryPolicy.record(h, "虎牙", "乙")
        h = SearchHistoryPolicy.record(h, "哔哩哔哩", "甲")
        assertEquals(
            listOf(SearchHistoryEntry("哔哩哔哩", "甲"), SearchHistoryEntry("虎牙", "乙")), h)
    }

    @Test fun historySameKeywordDifferentSiteKept() {
        var h = SearchHistoryPolicy.record(emptyList(), "哔哩哔哩", "甲")
        h = SearchHistoryPolicy.record(h, "抖音", "甲")
        assertEquals(2, h.size)
    }

    @Test fun historyIgnoresBlankAndCaps() {
        var h = SearchHistoryPolicy.record(emptyList(), "哔哩哔哩", "   ")
        assertTrue(h.isEmpty())
        repeat(30) { h = SearchHistoryPolicy.record(h, "哔哩哔哩", "k$it") }
        assertEquals(SearchHistoryPolicy.MAX_ENTRIES, h.size)
        assertEquals("k29", h.first().keyword)
    }

    @Test fun historyRemoveSingle() {
        val h = listOf(SearchHistoryEntry("哔哩哔哩", "甲"), SearchHistoryEntry("虎牙", "乙"))
        assertEquals(listOf(SearchHistoryEntry("虎牙", "乙")),
            SearchHistoryPolicy.remove(h, SearchHistoryEntry("哔哩哔哩", "甲")))
    }

    @Test fun historyNormalizeTrimsDedupesAndDropsBlanks() {
        val raw = listOf(
            SearchHistoryEntry(" 哔哩哔哩 ", " 甲 "),
            SearchHistoryEntry("哔哩哔哩", "甲"),
            SearchHistoryEntry("", "乙"),
            SearchHistoryEntry("虎牙", "  "),
            SearchHistoryEntry("虎牙", "甲"),
        )
        assertEquals(
            listOf(SearchHistoryEntry("哔哩哔哩", "甲"),
                SearchHistoryEntry("虎牙", "甲")),
            SearchHistoryPolicy.normalize(raw))
    }

    @Test fun historyDedupesCaseInsensitively() {
        var h = SearchHistoryPolicy.record(emptyList(), "哔哩哔哩", "ABC")
        h = SearchHistoryPolicy.record(h, "哔哩哔哩", "abc")
        assertEquals(listOf(SearchHistoryEntry("哔哩哔哩", "abc")), h)
    }

    @Test fun historyKeywordTruncatedToAbout100() {
        val long = "主".repeat(150)
        val h = SearchHistoryPolicy.record(emptyList(), "抖音", long)
        assertEquals(100, h.single().keyword.length)
        val n = SearchHistoryPolicy.normalize(
            listOf(SearchHistoryEntry("抖音", long)))
        assertEquals(100, n.single().keyword.length)
        assertEquals("甲", SearchHistoryPolicy.truncateKeyword(" 甲 "))
    }

    @Test fun historyFiltersForeignSites() {
        var h = SearchHistoryPolicy.record(emptyList(), "浪Live", "甲")
        assertTrue(h.isEmpty())
        h = SearchHistoryPolicy.record(h, " 虎牙 ", "甲")
        assertEquals(listOf(SearchHistoryEntry("虎牙", "甲")), h)
        val n = SearchHistoryPolicy.normalize(listOf(
            SearchHistoryEntry("浪Live", "甲"),
            SearchHistoryEntry("抖音", "乙")))
        assertEquals(listOf(SearchHistoryEntry("抖音", "乙")), n)
    }

    @Test fun historyKeywordIsTheSearchedKeyword() {
        // The dialog searches truncateKeyword(raw) and records the
        // same string, so a history tap repeats the same search.
        val raw = "主".repeat(150)
        val searched = SearchHistoryPolicy.truncateKeyword(raw)
        val h = SearchHistoryPolicy.record(emptyList(), "抖音", searched)
        assertEquals(searched, h.single().keyword)
        assertEquals(100, searched.length)
    }

    @Test fun keywordTruncateKeepsSurrogatePairs() {
        val kw = "a".repeat(99) + "\uD83D\uDE00" + "b"
        val out = SearchHistoryPolicy.truncateKeyword(kw)
        assertEquals(100, out.codePointCount(0, out.length))
        assertTrue(out.endsWith("\uD83D\uDE00"))
    }
}
