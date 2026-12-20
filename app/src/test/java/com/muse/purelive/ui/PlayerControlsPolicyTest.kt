package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerControlsPolicyTest {
    @Test fun `auto hide only when visible and no menu open`() {
        assertTrue(PlayerControlsPolicy.shouldAutoHide(true, false, false))
        assertFalse(PlayerControlsPolicy.shouldAutoHide(false, false, false))
        assertFalse(PlayerControlsPolicy.shouldAutoHide(true, true, false))
        assertFalse(PlayerControlsPolicy.shouldAutoHide(true, false, true))
    }

    @Test fun `reset tick advances and wraps`() {
        assertEquals(1, PlayerControlsPolicy.nextTick(0))
        assertEquals(0, PlayerControlsPolicy.nextTick(Int.MAX_VALUE))
    }
}
