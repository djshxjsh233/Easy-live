package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuQueuePolicyTest {
    @Test fun `accepts up to the pending cap`() {
        assertTrue(DanmakuQueuePolicy.shouldAccept(1))
        assertTrue(DanmakuQueuePolicy.shouldAccept(
            DanmakuQueuePolicy.MAX_PENDING))
    }

    @Test fun `drops newest beyond the cap`() {
        assertFalse(DanmakuQueuePolicy.shouldAccept(
            DanmakuQueuePolicy.MAX_PENDING + 1))
        assertFalse(DanmakuQueuePolicy.shouldAccept(10_000))
    }

    @Test fun `non-positive pending never accepts`() {
        assertFalse(DanmakuQueuePolicy.shouldAccept(0))
        assertFalse(DanmakuQueuePolicy.shouldAccept(-1))
    }
}
