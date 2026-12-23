package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DanmakuQueuePolicyTest {
    @Test fun `offers below the cap evict nothing`() {
        val q = ArrayDeque<Int>()
        assertEquals(0, DanmakuQueuePolicy.offer(q, 1, maxPending = 3))
        assertEquals(0, DanmakuQueuePolicy.offer(q, 2, maxPending = 3))
        assertEquals(listOf(1, 2), q.toList())
    }

    @Test fun `full queue evicts oldest so newest always lands`() {
        val q = ArrayDeque(listOf(1, 2, 3))
        assertEquals(1, DanmakuQueuePolicy.offer(q, 4, maxPending = 3))
        assertEquals(listOf(2, 3, 4), q.toList())
        assertEquals(1, DanmakuQueuePolicy.offer(q, 5, maxPending = 3))
        assertEquals(listOf(3, 4, 5), q.toList())
    }

    @Test fun `burst keeps the last maxPending messages in order`() {
        val q = ArrayDeque<Int>()
        var evicted = 0
        for (i in 1..1_000)
            evicted += DanmakuQueuePolicy.offer(q, i)
        assertEquals(DanmakuQueuePolicy.MAX_PENDING, q.size)
        assertEquals(1_000 - DanmakuQueuePolicy.MAX_PENDING, evicted)
        assertEquals(1_000, q.last())
        assertEquals(
            1_000 - DanmakuQueuePolicy.MAX_PENDING + 1, q.first())
    }

    @Test fun `non-positive cap rejects without evicting`() {
        val q = ArrayDeque(listOf(1))
        assertEquals(-1, DanmakuQueuePolicy.offer(q, 2, maxPending = 0))
        assertEquals(listOf(1), q.toList())
    }
}
