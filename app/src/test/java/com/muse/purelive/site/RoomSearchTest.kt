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
    fun `dedupe keeps playable copy then cover then viewers`() {
        val bare = RoomSummary("快手", "id1", "标题", "主播", 9999, null)
        val playable = RoomSummary("快手", "id1", "标题", "主播", 1, null,
            streamUrls = listOf("https://example.com/a.flv"))
        val covered = RoomSummary("快手", "id2", "标题", "主播2", 1,
            "https://example.com/c.jpg")
        val uncovered = RoomSummary("快手", "id2", "标题", "主播2", 9999, null)
        val deduped = RoomSearch.dedupe(listOf(bare, playable, uncovered, covered))
        assertEquals(2, deduped.size)
        assertEquals(playable, deduped.first { it.roomId == "id1" })
        assertEquals(covered, deduped.first { it.roomId == "id2" })
    }

    @Test
    fun `case and whitespace insensitive, blank keyword matches nothing`() {
        assertEquals(0, RoomSearch.tier(room("Ab C", "t"), " abc "))
        assertNull(RoomSearch.tier(room("abc", "t"), "  "))
        assertEquals(emptyList<RoomSummary>(), RoomSearch.rank(listOf(room("a", "b")), ""))
    }

    @Test
    fun `dedupe prefers quality ladder and danmaku id, keeps sites apart`() {
        val bare = RoomSummary("快手", "id1", "标题", "主播", 9999, null,
            streamUrls = listOf("https://example.com/a.flv"))
        val rich = bare.copy(viewers = 1, danmakuId = "live1",
            qualities = listOf(QualityOption("原画", listOf("https://example.com/a.flv"))))
        val otherSite = bare.copy(site = "抖音")
        val deduped = RoomSearch.dedupe(listOf(bare, rich, otherSite))
        assertEquals(2, deduped.size)
        assertEquals(rich, deduped.first { it.site == "快手" })
    }
}
