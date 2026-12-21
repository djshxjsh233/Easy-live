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

    @Test fun `empty and single lists stay intact`() {
        assertEquals(emptyList<Long>(),
            DanmakuFollowPolicy.newestFirst(emptyList()).map { it.id })
        assertEquals(listOf(7L),
            DanmakuFollowPolicy.newestFirst(listOf(msg(7))).map { it.id })
    }

    @Test fun `capped busy list keeps newest at index zero`() {
        val capped = (1L..100L).map(::msg)
        val ordered = DanmakuFollowPolicy.newestFirst(capped)
        assertEquals(100L, ordered.first().id)
        assertEquals(1L, ordered.last().id)
        assertEquals(100, ordered.size)
    }

    @Test fun `following means first visible is newest at offset zero`() {
        assertTrue(DanmakuFollowPolicy.isFollowing(0, 0))
        assertFalse(DanmakuFollowPolicy.isFollowing(0, 12))
        assertFalse(DanmakuFollowPolicy.isFollowing(5, 0))
    }
}
