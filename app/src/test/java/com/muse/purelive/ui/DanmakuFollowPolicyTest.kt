package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuFollowPolicyTest {
    @Test fun `empty list counts as at bottom`() {
        assertTrue(DanmakuFollowPolicy.isNearBottom(-1, 0, 0, 800))
    }

    @Test fun `last item visible and within threshold is near bottom`() {
        assertTrue(DanmakuFollowPolicy.isNearBottom(99, 100, 800, 800))
        assertTrue(DanmakuFollowPolicy.isNearBottom(
            99, 100, 800 + DanmakuFollowPolicy.NEAR_BOTTOM_PX, 800))
    }

    @Test fun `last item not visible is not near bottom`() {
        assertFalse(DanmakuFollowPolicy.isNearBottom(90, 100, 800, 800))
    }

    @Test fun `last item far below viewport end is not near bottom`() {
        assertFalse(DanmakuFollowPolicy.isNearBottom(
            99, 100, 800 + DanmakuFollowPolicy.NEAR_BOTTOM_PX + 1, 800))
    }

    @Test fun `burst of new messages never unpins by itself`() {
        // Not dragging, no longer near bottom only because new
        // messages pushed the content up: stay pinned.
        assertTrue(DanmakuFollowPolicy.nextPinned(
            pinned = true, userDragging = false, nearBottom = false))
    }

    @Test fun `manual drag away from bottom unpins`() {
        assertFalse(DanmakuFollowPolicy.nextPinned(
            pinned = true, userDragging = true, nearBottom = false))
    }

    @Test fun `scrolling back near bottom re-pins`() {
        assertTrue(DanmakuFollowPolicy.nextPinned(
            pinned = false, userDragging = true, nearBottom = true))
        assertTrue(DanmakuFollowPolicy.nextPinned(
            pinned = false, userDragging = false, nearBottom = true))
    }

    @Test fun `unpinned stays unpinned while reading old danmaku`() {
        assertFalse(DanmakuFollowPolicy.nextPinned(
            pinned = false, userDragging = false, nearBottom = false))
    }

    @Test fun `auto scroll only when pinned and non-empty`() {
        assertTrue(DanmakuFollowPolicy.shouldAutoScroll(true, 1))
        assertFalse(DanmakuFollowPolicy.shouldAutoScroll(true, 0))
        assertFalse(DanmakuFollowPolicy.shouldAutoScroll(false, 100))
    }
}
