package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KsRoomLookupPolicyTest {
    private fun room(id: String) = RoomSummary(
        site = "快手", roomId = id, title = "标题$id",
        nickname = "主播$id", viewers = 0, cover = null)

    @Test fun `finds author by exact id only`() {
        val rooms = listOf(room("abc"), room("abcd"))
        assertEquals("abc", KsRoomLookupPolicy.findAuthor(rooms, "abc")?.roomId)
        assertNull(KsRoomLookupPolicy.findAuthor(rooms, "ab"))
        assertNull(KsRoomLookupPolicy.findAuthor(emptyList(), "abc"))
    }

    @Test fun `complete scan absent says may be offline or beyond boards`() {
        val msg = KsRoomLookupPolicy.notFoundMessage(0, 103)
        assertTrue(msg.contains("可能未开播"))
        assertTrue(msg.contains("分区榜"))
    }

    @Test fun `partial scan does not claim offline`() {
        val msg = KsRoomLookupPolicy.notFoundMessage(3, 103)
        assertTrue(msg.contains("扫描不完整"))
        assertTrue(msg.contains("3/103"))
    }

    @Test fun lookupBudgetExpires() {
        assertEquals(45_000L, KsRoomLookupPolicy.LOOKUP_BUDGET_MS)
        assertEquals(1_000L, KsRoomLookupPolicy.remainingMs(10_000L, 9_000L))
        assertEquals(0L, KsRoomLookupPolicy.remainingMs(10_000L, 11_000L))
        assertTrue(!KsRoomLookupPolicy.expired(10_000L, 9_999L))
        assertTrue(KsRoomLookupPolicy.expired(10_000L, 10_000L))
        assertTrue(KsRoomLookupPolicy.timeoutMessage().contains("超时"))
    }

    @Test fun `lineless copy is not a hit`() {
        assertFalse(KsRoomLookupPolicy.hasLines(emptyList(), emptyList()))
        assertFalse(KsRoomLookupPolicy.hasLines(listOf(" "), listOf(emptyList())))
        assertTrue(KsRoomLookupPolicy.hasLines(listOf("https://h/a.m3u8"), emptyList()))
        assertTrue(KsRoomLookupPolicy.hasLines(
            emptyList(), listOf(listOf("https://h/a.m3u8"))))
    }

    @Test fun expiryReturnsLinelessCopyInsteadOfThrowing() {
        assertEquals(true, KsRoomLookupPolicy.returnLinelessOnExpiry(true))
        assertEquals(false, KsRoomLookupPolicy.returnLinelessOnExpiry(false))
    }
}
