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

    @Test fun `mpv stall fires only on frozen time-pos while wanting play`() {
        var s = MpvStallPolicy.State()
        var stalled = false
        // Advancing position never stalls.
        for (i in 0..20) {
            val r = MpvStallPolicy.next(s, 100 + i, true, false, i * 2_000L)
            s = r.first; stalled = r.second
        }
        assertFalse(stalled)
        // Frozen at 120 from t=40000: stalls at +12s.
        var r = MpvStallPolicy.next(s, 120, true, false, 42_000L); s = r.first
        assertFalse(r.second)
        r = MpvStallPolicy.next(s, 120, true, false, 51_999L); s = r.first
        assertFalse(r.second)
        r = MpvStallPolicy.next(s, 120, true, false, 52_000L)
        assertTrue(r.second)
        // Paused / not wanting play / unknown pos never stall.
        assertFalse(MpvStallPolicy.next(s, 120, true, true, 99_000L).second)
        assertFalse(MpvStallPolicy.next(s, 120, false, false, 99_000L).second)
        assertFalse(MpvStallPolicy.next(s, null, true, false, 99_000L).second)
        // Position jump (line advance) restarts the clock.
        val jumped = MpvStallPolicy.next(s, 3, true, false, 99_000L)
        assertFalse(jumped.second)
        assertFalse(MpvStallPolicy.next(jumped.first, 3, true, false, 110_000L).second)
    }

    @Test fun `stall recovery shares backoff and budget resets`() {
        assertTrue(MpvIdlePolicy.shouldRecoverStall(0L, 0L, 0))
        assertFalse(MpvIdlePolicy.shouldRecoverStall(20_999L, 1_000L, 1))
        assertTrue(MpvIdlePolicy.shouldRecoverStall(21_000L, 1_000L, 1))
        assertFalse(MpvIdlePolicy.shouldResetRecoveries(1, 60_999L, 1_000L))
        assertTrue(MpvIdlePolicy.shouldResetRecoveries(1, 61_000L, 1_000L))
        assertFalse(MpvIdlePolicy.shouldResetRecoveries(0, 99_000L, 1_000L))
    }
}
