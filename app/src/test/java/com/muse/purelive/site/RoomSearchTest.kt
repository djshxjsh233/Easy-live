package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RoomSearchTest {
    private fun room(nick: String, title: String, viewers: Long = 0) =
        RoomSummary("哔哩哔哩", nick, title, nick, viewers, null)

    @Test
    fun `exact anchor beats prefix beats contains beats title`() {
        val rooms = listOf(
            room("别人", "小明直播间", 9999),
            room("xx小明xx", "t", 9999),
            room("小明同学", "t", 1),
            room("小明", "t", 1),
            room("无关", "无关", 9999),
        )
        val ranked = RoomSearch.rank(rooms, "小明")
        assertEquals(listOf("小明", "小明同学", "xx小明xx", "别人"),
            ranked.map { it.nickname })
    }

    @Test
    fun `title exact prefix contains ordering`() {
        val rooms = listOf(
            room("a", "今晚冲分之夜"),
            room("b", "冲分"),
            room("c", "冲分上王者"),
        )
        assertEquals(listOf("b", "c", "a"),
            RoomSearch.rank(rooms, "冲分").map { it.nickname })
    }

    @Test
    fun `same tier sorts by viewers desc`() {
        val rooms = listOf(room("小明a", "t", 10), room("小明b", "t", 100))
        assertEquals(listOf("小明b", "小明a"),
            RoomSearch.rank(rooms, "小明").map { it.nickname })
    }

    @Test
    fun `case and whitespace insensitive, blank keyword matches nothing`() {
        assertEquals(0, RoomSearch.tier(room("Ab C", "t"), " abc "))
        assertNull(RoomSearch.tier(room("abc", "t"), "  "))
        assertEquals(emptyList<RoomSummary>(), RoomSearch.rank(listOf(room("a", "b")), ""))
    }
}
