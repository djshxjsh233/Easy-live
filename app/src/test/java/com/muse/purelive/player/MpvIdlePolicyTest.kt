package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvIdlePolicyTest {
    private fun recover(sawLine: Boolean, streak: Int) =
        MpvIdlePolicy.shouldRecover(
            sawLine, streak, userWantsPlay = true,
            nowMs = 1_000_000L, lastRecoverMs = 0L, recoveriesUsed = 0)

    @Test fun `idle before any line seen needs the long grace`() {
        var streak = 0
        repeat(MpvIdlePolicy.NEVER_STARTED_IDLE_POLLS - 1) {
            streak = MpvIdlePolicy.nextStreak(false, -1, streak)
            assertFalse(recover(false, streak))
        }
        streak = MpvIdlePolicy.nextStreak(false, -1, streak)
        // A quality switch whose lines never open must recover too,
        // not sit black because no line was ever seen.
        assertTrue(recover(false, streak))
    }

    @Test fun `two consecutive idle polls after a line recover`() {
        var streak = MpvIdlePolicy.nextStreak(true, -1, 0)
        assertFalse(recover(true, streak))
        streak = MpvIdlePolicy.nextStreak(true, -1, streak)
        assertTrue(recover(true, streak))
    }

    @Test fun `live pos resets streak, unknown pos keeps it`() {
        assertEquals(0, MpvIdlePolicy.nextStreak(true, 0, 1))
        assertEquals(0, MpvIdlePolicy.nextStreak(false, 3, 7))
        // One failed property read between idle polls must not
        // postpone recovery forever.
        assertEquals(1, MpvIdlePolicy.nextStreak(true, null, 1))
        assertEquals(7, MpvIdlePolicy.nextStreak(false, null, 7))
        var streak = MpvIdlePolicy.nextStreak(true, -1, 0)
        streak = MpvIdlePolicy.nextStreak(true, null, streak)
        streak = MpvIdlePolicy.nextStreak(true, -1, streak)
        assertTrue(recover(true, streak))
    }

    @Test fun `paused idle never recovers, play reloads instead`() {
        // User paused, playlist ended underneath: no re-fetch
        // resurrecting sound, however long the idle streak.
        assertFalse(MpvIdlePolicy.shouldRecover(
            sawLine = true, streak = 99, userWantsPlay = false,
            nowMs = 1_000_000L, lastRecoverMs = 0L, recoveriesUsed = 0))
        // Pressing play reloads even with no error banner shown.
        assertTrue(MpvResumePolicy.shouldReload(-1, hasLines = true))
    }

    @Test fun `repeat recoveries back off instead of spinning`() {
        val t0 = 1_000_000L
        fun at(now: Long, used: Int) = MpvIdlePolicy.shouldRecover(
            sawLine = true, streak = 2, userWantsPlay = true,
            nowMs = now, lastRecoverMs = t0, recoveriesUsed = used)
        assertEquals(0L, MpvIdlePolicy.recoverDelayMs(0))
        assertEquals(20_000L, MpvIdlePolicy.recoverDelayMs(1))
        assertEquals(40_000L, MpvIdlePolicy.recoverDelayMs(2))
        assertEquals(120_000L, MpvIdlePolicy.recoverDelayMs(9))
        // Second recovery waits out the gap, then still happens.
        assertFalse(at(t0 + 19_999L, used = 1))
        assertTrue(at(t0 + 20_000L, used = 1))
        assertFalse(at(t0 + 39_999L, used = 2))
        assertTrue(at(t0 + 40_000L, used = 2))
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
        assertTrue(MpvResumePolicy.shouldReload(-1, hasLines = true))
        assertFalse(MpvResumePolicy.shouldReload(0, hasLines = true))
        assertFalse(MpvResumePolicy.shouldReload(-1, hasLines = false))
        assertFalse(MpvResumePolicy.shouldReload(null, hasLines = true))
    }
}
