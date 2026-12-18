package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvIdlePolicyTest {
    @Test fun `idle before any line seen never counts`() {
        assertEquals(0, MpvIdlePolicy.nextStreak(false, -1, 0))
        assertFalse(MpvIdlePolicy.shouldRecover(
            MpvIdlePolicy.nextStreak(false, -1, 5)))
    }

    @Test fun `two consecutive idle polls after a line recover`() {
        var streak = MpvIdlePolicy.nextStreak(true, -1, 0)
        assertFalse(MpvIdlePolicy.shouldRecover(streak))
        streak = MpvIdlePolicy.nextStreak(true, -1, streak)
        assertTrue(MpvIdlePolicy.shouldRecover(streak))
    }

    @Test fun `a live line or unknown pos resets the streak`() {
        assertEquals(0, MpvIdlePolicy.nextStreak(true, 0, 1))
        assertEquals(0, MpvIdlePolicy.nextStreak(true, null, 1))
    }
}
