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
        // Playable/covered copy wins, viewers merge to the max.
        assertEquals(playable.copy(viewers = 9999),
            deduped.first { it.roomId == "id1" })
        assertEquals(covered.copy(viewers = 9999),
            deduped.first { it.roomId == "id2" })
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
        assertEquals(rich.copy(viewers = 9999),
            deduped.first { it.site == "快手" })
    }

    @Test
    fun `dedupe merges nickname title and max viewers`() {
        val playable = RoomSummary("抖音", "id1", "", "", 5, null,
            streamUrls = listOf("https://example.com/a.flv"))
        val named = RoomSummary("抖音", "id1", "标题", "主播", 123, null)
        val merged = RoomSearch.dedupe(listOf(playable, named)).single()
        assertEquals("主播", merged.nickname)
        assertEquals("标题", merged.title)
        assertEquals(123L, merged.viewers)
        assertEquals(playable.streamUrls, merged.streamUrls)
    }

    @Test
    fun `empty result with failed source surfaces first error`() {
        val e1 = IllegalStateException("native failed")
        val e2 = IllegalStateException("pool failed")
        assertEquals(e1, RoomSearch.emptyResultFailure(true, listOf(e1, e2)))
        assertEquals(e2, RoomSearch.emptyResultFailure(true, listOf(null, e2)))
        assertNull(RoomSearch.emptyResultFailure(true, listOf(null, null)))
        assertNull(RoomSearch.emptyResultFailure(false, listOf(e1)))
    }

    @Test
    fun `zero and blank ids are unusable, danmaku id cleaned`() {
        assertEquals(false, RoomIdPolicy.isUsableRoomId("0"))
        assertEquals(false, RoomIdPolicy.isUsableRoomId("  "))
        assertEquals(true, RoomIdPolicy.isUsableRoomId(" 123 "))
        assertEquals("", RoomIdPolicy.cleanDanmakuId("0"))
        assertEquals("", RoomIdPolicy.cleanDanmakuId(" "))
        assertEquals("abc", RoomIdPolicy.cleanDanmakuId(" abc "))
    }

    @Test
    fun `dedupe merges cover avatar danmakuId qualities and stream urls`() {
        val playable = RoomSummary("快手", "id1", "标题", "主播", 5, "",
            avatar = "  ", streamUrls = listOf("https://example.com/a.flv"))
        val rich = RoomSummary("快手", "id1", "标题", "主播", 1,
            "https://example.com/c.jpg",
            avatar = "https://example.com/av.jpg",
            streamUrls = listOf("https://example.com/b.flv",
                "https://example.com/a.flv"),
            danmakuId = "live1",
            qualities = listOf(QualityOption(
                "原画", listOf("https://example.com/a.flv"))))
        val merged = RoomSearch.dedupe(listOf(playable, rich)).single()
        // Empty-string cover/avatar do not count as having one.
        assertEquals("https://example.com/c.jpg", merged.cover)
        assertEquals("https://example.com/av.jpg", merged.avatar)
        assertEquals("live1", merged.danmakuId)
        assertEquals(rich.qualities, merged.qualities)
        // Stream urls union, best copy (the rich one) first,
        // duplicates removed.
        assertEquals(listOf("https://example.com/b.flv",
            "https://example.com/a.flv"), merged.streamUrls)
    }

    @Test
    fun `dedupe blank cover does not beat a real cover`() {
        val blankCover = RoomSummary("抖音", "id1", "t", "n", 9999, "")
        val covered = RoomSummary("抖音", "id1", "t", "n", 1,
            "https://example.com/c.jpg")
        val merged = RoomSearch.dedupe(listOf(blankCover, covered)).single()
        assertEquals("https://example.com/c.jpg", merged.cover)
    }

    @Test
    fun `all zero ids are unusable, alphanumeric zeros stay`() {
        assertEquals(false, RoomIdPolicy.isUsableRoomId("00"))
        assertEquals(false, RoomIdPolicy.isUsableRoomId("000"))
        assertEquals(true, RoomIdPolicy.isUsableRoomId("0abc"))
        assertEquals(true, RoomIdPolicy.isUsableRoomId("101"))
        assertEquals("", RoomIdPolicy.cleanDanmakuId("00"))
    }

    @Test
    fun `dedupe with keyword keeps exact nickname from search copy`() {
        val playable = RoomSummary("抖音", "id1", "今晚冲分", "改名后的主播", 100,
            null, streamUrls = listOf("https://example.com/a.flv"))
        val named = RoomSummary("抖音", "id1", "今晚冲分", "小明", 10, null)
        val merged = RoomSearch.dedupe(listOf(playable, named), "小明").single()
        assertEquals("小明", merged.nickname)
        assertEquals(listOf("https://example.com/a.flv"), merged.streamUrls)
        assertEquals(0, RoomSearch.tier(merged, "小明"))
        // Without a keyword the playable copy's name still wins.
        assertEquals("改名后的主播",
            RoomSearch.dedupe(listOf(playable, named)).single().nickname)
    }

    @Test
    fun `mergeFresh takes fresh fields and keeps shown fallbacks`() {
        val old = RoomSummary("虎牙", "id1", "旧标题", "旧主播", 100,
            "https://img/old.jpg", avatar = "https://img/av.jpg",
            streamUrls = listOf("https://example.com/old.flv"),
            danmakuId = "uid1")
        val fresh = RoomSummary("虎牙", "id1", "新标题", "", 250, null,
            streamUrls = listOf("https://example.com/new.flv"))
        val merged = RoomSearch.mergeFresh(old, fresh)
        assertEquals("新标题", merged.title)
        assertEquals(250L, merged.viewers)
        // Blank fresh fields keep the shown copy's.
        assertEquals("旧主播", merged.nickname)
        assertEquals("https://img/old.jpg", merged.cover)
        assertEquals("https://img/av.jpg", merged.avatar)
        assertEquals("uid1", merged.danmakuId)
        assertEquals(
            listOf("https://example.com/new.flv",
                "https://example.com/old.flv"), merged.streamUrls)
    }

    @Test fun normFoldsFullWidthAndEdgePunctuation() {
        assertEquals("abc123", RoomSearch.norm("ＡＢＣ１２３"))
        assertEquals("主播", RoomSearch.norm("主播。"))
        assertEquals("主播", RoomSearch.norm("「主播」"))
        // Interior punctuation is part of the name, kept.
        assertEquals("a·b", RoomSearch.norm("A·B"))
        val room = RoomSummary("斗鱼", "1", "标题", "ＡＢＣ", 0, null)
        assertEquals(0, RoomSearch.tier(room, "abc"))
        assertEquals(0, RoomSearch.tier(room, "ＡＢＣ！"))
    }

    @Test fun cleanRoomIdTrimsAndRejectsAllZero() {
        assertEquals("123", RoomIdPolicy.cleanRoomId(" 123 "))
        assertEquals("host", RoomIdPolicy.cleanRoomId(" host "))
        assertEquals("", RoomIdPolicy.cleanRoomId("0"))
        assertEquals("", RoomIdPolicy.cleanRoomId(" 00 "))
        assertEquals("", RoomIdPolicy.cleanRoomId("   "))
        assertEquals("0abc", RoomIdPolicy.cleanRoomId("0abc"))
    }

    @Test fun roomIdKeywordMatchesExactRoomFirst() {
        val room = RoomSummary("抖音", "6160772948", "标题", "主播", 0, null,
            danmakuId = "7300000000000000001")
        assertEquals(-1, RoomSearch.tier(room, "6160772948"))
        assertEquals(-1, RoomSearch.tier(room, "7300000000000000001"))
        assertEquals(null, RoomSearch.tier(room, "6160772949"))
    }

    @Test fun multiTokenAndLooseAndCategoryTiers() {
        val room = RoomSummary("抖音", "1", "王者荣耀巅峰赛冲分",
            "主播-小明", 0, null, category = "王者荣耀")
        // Tokens across title, not one continuous substring.
        assertEquals(6, RoomSearch.tier(room, "王者 巅峰赛"))
        assertEquals(null, RoomSearch.tier(room, "王者 吃鸡"))
        // Interior punctuation variant.
        assertEquals(7, RoomSearch.tier(room, "主播小明"))
        // Category participates via token-AND.
        assertEquals(6, RoomSearch.tier(room, "王者荣耀 冲分"))
    }

    @Test fun douyinWebRidNeverFallsBackToNumericId() {
        assertEquals("123456789012", RoomIdPolicy.douyinWebRid(
            listOf("", "123456789012")))
        assertEquals("123456789012", RoomIdPolicy.douyinWebRid(
            listOf(" 123456789012 ")))
        // Blank / all-zero candidates: no identity, caller drops
        // the entry instead of keying it by the numeric room id.
        assertEquals("", RoomIdPolicy.douyinWebRid(listOf("", "0", "00")))
        assertEquals("", RoomIdPolicy.douyinWebRid(emptyList()))
        // Alphabetic candidate cannot open via parseWebRid.
        assertEquals("", RoomIdPolicy.douyinWebRid(listOf("test-room")))
    }
}
