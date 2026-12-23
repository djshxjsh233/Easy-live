package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvSessionPolicyTest {
    @Test fun metadataUsesRoomTitleAndAnchor() {
        assertEquals("今晚冲分" to "主播甲 · 虎牙",
            MpvSessionPolicy.metadata("今晚冲分", "主播甲", "虎牙"))
    }

    @Test fun metadataFallsBackHonestly() {
        // No title: anchor name; no room at all (pasted URL): app name.
        assertEquals("主播甲" to "主播甲 · 抖音",
            MpvSessionPolicy.metadata("", "主播甲", "抖音"))
        assertEquals("Easy-live" to "",
            MpvSessionPolicy.metadata(null, null, null))
        assertEquals("Easy-live" to "哔哩哔哩",
            MpvSessionPolicy.metadata("  ", "", "哔哩哔哩"))
    }

    @Test fun sessionStateReflectsActualSound() {
        assertTrue(MpvSessionPolicy.sessionPlayWhenReady(true, mpvPaused = false))
        // Focus-paused: intent kept, but notification reads paused.
        assertFalse(MpvSessionPolicy.sessionPlayWhenReady(true, mpvPaused = true))
        assertFalse(MpvSessionPolicy.sessionPlayWhenReady(false, mpvPaused = false))
    }

    @Test fun hasMediaOnlyForMpvWithLines() {
        assertTrue(MpvSessionPolicy.hasMedia(useMpv = true, lineCount = 3))
        assertFalse(MpvSessionPolicy.hasMedia(useMpv = true, lineCount = 0))
        assertFalse(MpvSessionPolicy.hasMedia(useMpv = false, lineCount = 3))
    }

    @Test fun sessionStateTerminalAndRecovering() {
        assertEquals(MpvSessionPolicy.SessionState.ENDED,
            MpvSessionPolicy.sessionState(
                useMpv = true, lineCount = 2,
                terminal = true, recovering = true))
        assertEquals(MpvSessionPolicy.SessionState.BUFFERING,
            MpvSessionPolicy.sessionState(
                useMpv = true, lineCount = 2,
                terminal = false, recovering = true))
        assertEquals(MpvSessionPolicy.SessionState.READY,
            MpvSessionPolicy.sessionState(
                useMpv = true, lineCount = 2,
                terminal = false, recovering = false))
        assertEquals(MpvSessionPolicy.SessionState.IDLE,
            MpvSessionPolicy.sessionState(
                useMpv = false, lineCount = 2,
                terminal = true, recovering = false))
        assertEquals(MpvSessionPolicy.SessionState.IDLE,
            MpvSessionPolicy.sessionState(
                useMpv = true, lineCount = 0,
                terminal = false, recovering = false))
    }
}
