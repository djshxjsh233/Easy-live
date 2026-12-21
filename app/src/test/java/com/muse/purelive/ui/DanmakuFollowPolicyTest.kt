package com.muse.purelive.ui

import com.muse.purelive.danmaku.DanmakuMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuFollowPolicyTest {
    private fun msg(id: Long) = DanmakuMessage(id, "u$id", "t$id", 0xFFFFFF)

    @Test fun `newest message is index zero for bottom anchoring`() {
        val ordered = DanmakuFollowPolicy.newestFirst(listOf(msg(1), msg(2), msg(3)))
        assertEquals(listOf(3L, 2L, 1L), ordered.map { it.id })
    }

    @Test fun `capped busy list keeps newest at index zero`() {
        val ordered = DanmakuFollowPolicy.newestFirst((1L..100L).map(::msg))
        assertEquals(100L, ordered.first().id)
        assertEquals(100, ordered.size)
    }

    @Test fun `drag near bottom still follows, drag away pauses`() {
        assertFalse(DanmakuFollowPolicy.isAwayFromBottom(0))
        assertFalse(DanmakuFollowPolicy.isAwayFromBottom(2))
        assertTrue(DanmakuFollowPolicy.isAwayFromBottom(3))
        assertTrue(DanmakuFollowPolicy.isAwayFromBottom(64))
    }

    @Test fun `snap only when not manually away`() {
        assertTrue(DanmakuFollowPolicy.shouldSnapToLatest(manualAway = false))
        assertFalse(DanmakuFollowPolicy.shouldSnapToLatest(manualAway = true))
    }

    @Test fun `drag start pauses snap and settle rejudges bottom`() {
        assertTrue(DanmakuFollowPolicy.manualAwayOnDragStart())
        assertFalse(DanmakuFollowPolicy.manualAwayAfterScrollSettled(0))
        assertFalse(DanmakuFollowPolicy.manualAwayAfterScrollSettled(2))
        assertTrue(DanmakuFollowPolicy.manualAwayAfterScrollSettled(9))
    }

    @Test fun `fast fling at bottom stays away until settle`() {
        assertTrue(DanmakuFollowPolicy.manualAwayAfterDragEnd(0, true))
        assertFalse(DanmakuFollowPolicy.manualAwayAfterDragEnd(0, false))
        assertTrue(DanmakuFollowPolicy.manualAwayAfterDragEnd(9, false))
    }
}
