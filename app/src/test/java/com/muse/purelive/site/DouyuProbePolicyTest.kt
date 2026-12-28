package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyuProbePolicyTest {
    @Test fun probeBudgetIsSixSeconds() {
        assertEquals(6_000L, DouyuProbePolicy.PROBE_BUDGET_MS)
        assertEquals(106_000L, DouyuProbePolicy.deadlineMs(100_000L))
    }

    @Test fun probesStopPastDeadline() {
        val deadline = DouyuProbePolicy.deadlineMs(0L)
        assertTrue(DouyuProbePolicy.shouldProbe(deadline, 0L))
        assertTrue(DouyuProbePolicy.shouldProbe(deadline, deadline))
        assertFalse(DouyuProbePolicy.shouldProbe(deadline, deadline + 1L))
        assertFalse(DouyuProbePolicy.shouldProbe(deadline, deadline + 60_000L))
    }

    @Test fun remainingMsShrinksToBudgetWithFloor() {
        assertEquals(1_000L, DouyuProbePolicy.remainingMs(6_000L, 5_000L))
        assertEquals(1_000L, DouyuProbePolicy.remainingMs(6_000L, 5_500L))
        assertEquals(1_000L, DouyuProbePolicy.remainingMs(6_000L, 99_000L))
    }
}
