package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LinePolicyTest {
    @Test fun selectorOnlyShownWithMoreThanOneLine() {
        // Original pure_live: `if (state.lines.length > 1)`.
        assertFalse(LinePolicy.shouldShowSelector(0))
        assertFalse(LinePolicy.shouldShowSelector(1))
        assertTrue(LinePolicy.shouldShowSelector(2))
        assertTrue(LinePolicy.shouldShowSelector(8))
    }

    @Test fun qualitySwitchKeepsLineIndexWhenAvailable() {
        assertEquals(0, LinePolicy.keepIndex(0, 3))
        assertEquals(1, LinePolicy.keepIndex(1, 2))
        assertEquals(2, LinePolicy.keepIndex(2, 5))
    }

    @Test fun qualitySwitchFallsBackToFirstLineWhenNewQualityHasFewer() {
        assertEquals(0, LinePolicy.keepIndex(3, 2))
        assertEquals(0, LinePolicy.keepIndex(1, 1))
        assertEquals(0, LinePolicy.keepIndex(2, 0))
        assertEquals(0, LinePolicy.keepIndex(-1, 3))
    }

    @Test fun typeLabelOnlyFromProvableUrlPath() {
        assertEquals("HLS", LinePolicy.typeLabel("https://cdn.example/live/room.m3u8?token=abc"))
        assertEquals("HLS", LinePolicy.typeLabel("https://cdn.example/live/room.m3u"))
        assertEquals("FLV", LinePolicy.typeLabel("https://cdn.example/live/room.flv?codec=264"))
        // Query strings must not fake a type, unknown paths stay blank.
        assertNull(LinePolicy.typeLabel("https://cdn.example/live/room?format=.flv"))
        assertNull(LinePolicy.typeLabel("https://cdn.example/live/room"))
        assertNull(LinePolicy.typeLabel("https://cdn.example/live/room.ts"))
    }

    @Test fun labelsNumberLinesFromOne() {
        assertEquals("线路1 · FLV", LinePolicy.label(0, "https://x/a.flv"))
        assertEquals("线路2 · HLS", LinePolicy.label(1, "https://x/a.m3u8?t=1"))
        assertEquals("线路3", LinePolicy.label(2, "https://x/a"))
        assertEquals("线路2", LinePolicy.currentLabel(1, 4))
        assertEquals("线路", LinePolicy.currentLabel(0, 0))
        // A stale index never renders a non-existent line.
        assertEquals("线路1", LinePolicy.currentLabel(9, 3))
    }

    @Test fun rotateStartsAtCurrentLineAndWraps() {
        val urls = listOf("a", "b", "c", "d")
        assertEquals(urls, LinePolicy.rotate(urls, 0))
        assertEquals(listOf("c", "d", "a", "b"), LinePolicy.rotate(urls, 2))
        assertEquals(urls, LinePolicy.rotate(urls, 9)) // invalid -> first
        assertEquals(emptyList<String>(), LinePolicy.rotate(emptyList(), 0))
    }

    @Test fun originalIndexMapsRotatedPositionBack() {
        // Rotated list starting at line 3 (index 2) of 4: c,d,a,b.
        assertEquals(2, LinePolicy.originalIndex(2, 0, 4))
        assertEquals(3, LinePolicy.originalIndex(2, 1, 4))
        assertEquals(0, LinePolicy.originalIndex(2, 2, 4))
        assertEquals(1, LinePolicy.originalIndex(2, 3, 4))
        assertEquals(0, LinePolicy.originalIndex(0, 0, 0))
    }

    @Test fun validityBounds() {
        assertTrue(LinePolicy.isValid(0, 1))
        assertFalse(LinePolicy.isValid(1, 1))
        assertFalse(LinePolicy.isValid(-1, 3))
        assertFalse(LinePolicy.isValid(0, 0))
    }

    @Test fun reselectReloadsOnlyOnTerminalErrorOrIdle() {
        assertTrue(LinePolicy.shouldReloadOnReselect(terminalError = true, idleOrEnded = false))
        assertTrue(LinePolicy.shouldReloadOnReselect(terminalError = false, idleOrEnded = true))
        // An informational banner over a healthy stream (refresh
        // failed, current line keeps playing) is not terminal:
        // re-picking the current quality/line stays a no-op.
        assertFalse(LinePolicy.shouldReloadOnReselect(terminalError = false, idleOrEnded = false))
        assertEquals(listOf("a", "b"),
            LinePolicy.cleanUrls(listOf("", "a", " ", "b", "a")))
        assertTrue(LinePolicy.cleanUrls(listOf("", " ")).isEmpty())
    }

    @Test fun cleanUrlsTrimsBeforeDedupe() {
        assertEquals(listOf("https://a/1.flv", "https://b/2.flv"),
            LinePolicy.cleanUrls(listOf(
                " https://a/1.flv ", "https://a/1.flv",
                "  ", "https://b/2.flv")))
        assertEquals(listOf("https://a/1.flv"),
            MpvPlaylist.cleanUrls(listOf(" https://a/1.flv", "https://a/1.flv ")))
        // Start index maps through the trimmed clean list.
        assertEquals(0, MpvPlaylist.cleanedStartIndex(
            listOf(" https://a/1.flv ", "https://a/1.flv"), 1))
    }
}
