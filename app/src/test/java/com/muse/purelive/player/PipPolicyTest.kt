package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PipPolicyTest {
    @Test fun normalRatiosPassThrough() {
        assertEquals(1920 to 1080, PipPolicy.aspect(1920, 1080))
        assertEquals(1080 to 1920, PipPolicy.aspect(1080, 1920))
        assertEquals(1 to 1, PipPolicy.aspect(0, 0))
    }

    @Test fun extremeRatiosClampIntoPipWindow() {
        // Ultra-tall / ultra-wide streams made enterPiP throw.
        assertEquals(42 to 100, PipPolicy.aspect(720, 2560))
        assertEquals(238 to 100, PipPolicy.aspect(3840, 1080))
    }
}
