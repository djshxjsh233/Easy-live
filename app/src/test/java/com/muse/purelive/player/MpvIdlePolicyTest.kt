package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvIdlePolicyTest {
    @Test fun `idle before any line seen needs the long grace`() {
        var streak = 0
        repeat(MpvIdlePolicy.NEVER_STARTED_IDLE_POLLS - 1) {
            streak = MpvIdlePolicy.nextStreak(false, -1, streak)
            assertFalse(MpvIdlePolicy.shouldRecover(false, streak))
        }
        streak = MpvIdlePolicy.nextStreak(false, -1, streak)
        // A quality switch whose lines never open must recover too,
        // not sit black because no line was ever seen.
        assertTrue(MpvIdlePolicy.shouldRecover(false, streak))
    }

    @Test fun `two consecutive idle polls after a line recover`() {
        var streak = MpvIdlePolicy.nextStreak(true, -1, 0)
        assertFalse(MpvIdlePolicy.shouldRecover(true, streak))
        streak = MpvIdlePolicy.nextStreak(true, -1, streak)
        assertTrue(MpvIdlePolicy.shouldRecover(true, streak))
    }

    @Test fun `a live line or unknown pos resets the streak`() {
        assertEquals(0, MpvIdlePolicy.nextStreak(true, 0, 1))
        assertEquals(0, MpvIdlePolicy.nextStreak(true, null, 1))
        assertEquals(0, MpvIdlePolicy.nextStreak(false, 0, 7))
    }

    @Test fun `video size probes eagerly then at a slow cadence forever`() {
        for (attempt in 0 until MpvVideoSizePolicy.EAGER_PROBES)
            assertTrue(MpvVideoSizePolicy.shouldProbe(attempt))
        // Past the eager window it must not give up: a stream that
        // starts after long buffering still reports its shape.
        assertTrue(MpvVideoSizePolicy.shouldProbe(100))
        assertFalse(MpvVideoSizePolicy.shouldProbe(101))
        assertTrue(MpvVideoSizePolicy.shouldProbe(1000))
    }

    @Test fun `play on exhausted mpv playlist reloads instead of unpausing`() {
        assertTrue(MpvResumePolicy.shouldReload(-1, true, true))
        assertFalse(MpvResumePolicy.shouldReload(0, true, true))
        assertFalse(MpvResumePolicy.shouldReload(-1, false, true))
        assertFalse(MpvResumePolicy.shouldReload(-1, true, false))
        assertFalse(MpvResumePolicy.shouldReload(null, true, true))
    }
}
