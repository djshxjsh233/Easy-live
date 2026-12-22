package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SavedRoomPolicyTest {
    private val old = SavedRoom(
        "虎牙", "123", "旧主播", "旧标题", 1L,
        cover = "https://img/cover.jpg", avatar = "https://img/avatar.jpg",
    )

    @Test
    fun `opening by id keeps saved title cover avatar`() {
        val merged = SavedRoomPolicy.merge(old, SavedRoom("虎牙", "123", "新主播", "", 2L))
        assertEquals("新主播", merged.nickname)
        assertEquals("旧标题", merged.title)
        assertEquals("https://img/cover.jpg", merged.cover)
        assertEquals("https://img/avatar.jpg", merged.avatar)
    }

    @Test
    fun `fresh list data wins over saved`() {
        val merged = SavedRoomPolicy.merge(
            old,
            SavedRoom("虎牙", "123", "新主播", "新标题", 2L,
                cover = "https://img/new.jpg", avatar = "https://img/new-a.jpg"),
        )
        assertEquals("新标题", merged.title)
        assertEquals("https://img/new.jpg", merged.cover)
        assertEquals("https://img/new-a.jpg", merged.avatar)
    }

    @Test
    fun `no saved entry passes through with nulls`() {
        val merged = SavedRoomPolicy.merge(null, SavedRoom("抖音", "9", "", "", 0L))
        assertEquals("", merged.nickname)
        assertNull(merged.cover)
        assertNull(merged.avatar)
    }

    @Test
    fun `favorite card refreshes but keeps savedAt`() {
        val refreshed = SavedRoomPolicy.refreshFavorite(
            old, SavedRoom("虎牙", "123", "新主播", "新标题", 99L,
                cover = "https://img/new.jpg", avatar = null))
        assertEquals("新标题", refreshed.title)
        assertEquals("https://img/new.jpg", refreshed.cover)
        assertEquals("https://img/avatar.jpg", refreshed.avatar)
        assertEquals(1L, refreshed.savedAt)
    }

    @Test
    fun `blank cover does not erase saved cover`() {
        val merged = SavedRoomPolicy.merge(
            old, SavedRoom("虎牙", "123", "主播", "标题", 2L, cover = " ", avatar = ""))
        assertEquals("https://img/cover.jpg", merged.cover)
        assertEquals("https://img/avatar.jpg", merged.avatar)
    }

    @Test
    fun `read back trims filters foreign sites dedupes and caps`() {
        val raw = listOf(
            SavedRoom(" 虎牙 ", " 123 ", " 主播 ", " 标题 ", 3L,
                cover = " https://img/c.jpg ", avatar = " "),
            SavedRoom("虎牙", "123", "dup", "dup", 2L),
            SavedRoom("浪Live", "9", "x", "x", 1L),
            SavedRoom("抖音", "  ", "x", "x", 1L),
            SavedRoom("抖音", "7", "乙", "乙", 1L),
        )
        val out = SavedRoomPolicy.normalizeRead(raw, 50)
        assertEquals(listOf("123", "7"), out.map { it.roomId })
        assertEquals("虎牙", out[0].site)
        assertEquals("主播", out[0].nickname)
        assertEquals("https://img/c.jpg", out[0].cover)
        assertNull(out[0].avatar)
        assertEquals(1, SavedRoomPolicy.normalizeRead(raw, 1).size)
    }

    @Test
    fun `write normalization trims and rejects foreign or blank`() {
        val n = SavedRoomPolicy.normalizeWrite(
            SavedRoom(" 虎牙 ", " 123 ", " 主播 ", " 标题 ", 1L,
                cover = " https://img/c.jpg ", avatar = " "))
        assertEquals("虎牙", n?.site)
        assertEquals("123", n?.roomId)
        assertEquals("主播", n?.nickname)
        assertEquals("https://img/c.jpg", n?.cover)
        assertNull(n?.avatar)
        assertNull(SavedRoomPolicy.normalizeWrite(
            SavedRoom("浪Live", "9", "x", "x", 1L)))
        assertNull(SavedRoomPolicy.normalizeWrite(
            SavedRoom("虎牙", "  ", "x", "x", 1L)))
    }

    @Test
    fun `toggle twice with whitespace id adds then removes`() {
        val room = SavedRoom(" 虎牙 ", " 123 ", "主播", "标题", 0L)
        val (added, nowFav) = SavedRoomPolicy.toggle(
            emptyList(), room, known = null, now = 10L)
        assertEquals(true, nowFav)
        assertEquals(listOf("123"), added.map { it.roomId })
        assertEquals(10L, added.single().savedAt)
        // The star must toggle back off with the same raw input.
        val (removed, stillFav) = SavedRoomPolicy.toggle(
            added, room, known = null, now = 20L)
        assertEquals(false, stillFav)
        assertEquals(emptyList<SavedRoom>(), removed)
        // Foreign-site toggle changes nothing.
        val (unchanged, fav) = SavedRoomPolicy.toggle(
            added, SavedRoom("浪Live", "9", "x", "x", 0L), null, 30L)
        assertEquals(false, fav)
        assertEquals(added, unchanged)
    }

    @Test
    fun `old glued nickname title splits back on read`() {
        val out = SavedRoomPolicy.normalizeRead(listOf(
            SavedRoom("抖音", "9", "主播甲 · 今晚冲分", "", 1L),
            SavedRoom("抖音", "10", "主播 · 乙", "自己的标题", 1L),
        ), 50)
        assertEquals("主播甲", out[0].nickname)
        assertEquals("今晚冲分", out[0].title)
        // A nickname with the separator plus its own title stays.
        assertEquals("主播 · 乙", out[1].nickname)
        assertEquals("自己的标题", out[1].title)
    }

    @Test
    fun `favorites cap refuses new instead of dropping oldest`() {
        val full = (1..SavedRoomPolicy.MAX_FAVORITES).map {
            SavedRoom("虎牙", it.toString(), "主播$it", "", it.toLong())
        }
        val (list, nowFav) = SavedRoomPolicy.toggle(
            full, SavedRoom("虎牙", "999999", "新", "", 0L), null, 1L)
        assertEquals(false, nowFav)
        assertEquals(full, list)
        // Unfavorite at cap still works.
        val (removed, stillFav) = SavedRoomPolicy.toggle(
            full, full.first(), null, 1L)
        assertEquals(false, stillFav)
        assertEquals(SavedRoomPolicy.MAX_FAVORITES - 1, removed.size)
    }

    @Test
    fun `read sorts newest dedupes newest and drops zero id`() {
        val out = SavedRoomPolicy.normalizeRead(listOf(
            SavedRoom("虎牙", "1", "旧", "", 10L),
            SavedRoom("虎牙", "2", "中", "", 20L),
            SavedRoom("虎牙", "1", "新", "", 30L),
            SavedRoom("虎牙", "0", "零", "", 40L),
        ), 50)
        assertEquals(listOf("1", "2"), out.map { it.roomId })
        assertEquals("新", out[0].nickname)
        assertEquals(null, SavedRoomPolicy.normalizeWrite(
            SavedRoom("虎牙", "00", "零", "", 1L)))
    }

    @Test fun roomIdNicknameFallbackKeepsSavedName() {
        val old = SavedRoom("哔哩哔哩", "12345", "真主播", "标题", 1L)
        // Nickname source failed: fresh nickname is the roomId.
        assertEquals("真主播", SavedRoomPolicy.merge(
            old, SavedRoom("哔哩哔哩", "12345", "12345", "", 2L)).nickname)
        // A real rename still wins.
        assertEquals("新名字", SavedRoomPolicy.merge(
            old, SavedRoom("哔哩哔哩", "12345", "新名字", "", 2L)).nickname)
        // Old entry itself only had the roomId: nothing better kept.
        val bare = SavedRoom("哔哩哔哩", "12345", "12345", "", 1L)
        assertEquals("12345", SavedRoomPolicy.merge(
            bare, SavedRoom("哔哩哔哩", "12345", "12345", "", 2L)).nickname)
    }

    @Test fun `alias identity migrates to canonical`() {
        val alias = SavedRoom("虎牙", "baozha", "包子", "标题", 10, "cover", null)
        val other = SavedRoom("虎牙", "123", "别人", "", 9, null, null)
        val migrated = SavedRoomPolicy.migrateIdentity(
            listOf(alias, other), "虎牙", "baozha", "660000")
        assertEquals(listOf("660000", "123"), migrated.map { it.roomId })
        assertEquals("cover", migrated[0].cover)
        // Both identities stored: merge into canonical, drop alias.
        val canonical = SavedRoom("虎牙", "660000", "包子", "", 20, null, "avatar")
        val merged = SavedRoomPolicy.migrateIdentity(
            listOf(alias, canonical), "虎牙", "baozha", "660000")
        assertEquals(1, merged.size)
        assertEquals("660000", merged[0].roomId)
        assertEquals(20L, merged[0].savedAt)
        assertEquals("avatar", merged[0].avatar)
        // No alias / same id: unchanged.
        assertEquals(listOf(other), SavedRoomPolicy.migrateIdentity(
            listOf(other), "虎牙", "baozha", "660000"))
        assertEquals(listOf(alias), SavedRoomPolicy.migrateIdentity(
            listOf(alias), "虎牙", "baozha", "baozha"))
    }

    @Test fun aliasDeletionDuringOpenBlocksResurrect() {
        val before = emptyMap<Pair<String, String>, Int>()
        // Deleted the alias entry while opening by alias.
        val afterAlias = mapOf(("虎牙" to "baozha") to 1)
        assertEquals(true, SavedRoomPolicy.removedDuringOpen(
            before, afterAlias, "虎牙", "baozha", "123456"))
        // Deleted the canonical entry.
        val afterCanon = mapOf(("虎牙" to "123456") to 1)
        assertEquals(true, SavedRoomPolicy.removedDuringOpen(
            before, afterCanon, "虎牙", "baozha", "123456"))
        // Unrelated deletion does not block.
        val afterOther = mapOf(("虎牙" to "other") to 1)
        assertEquals(false, SavedRoomPolicy.removedDuringOpen(
            before, afterOther, "虎牙", "baozha", "123456"))
    }

    @Test fun toggleFeedbackCoversInvalidAndFull() {
        assertEquals("这个房间信息不完整，暂时不能收藏",
            SavedRoomPolicy.toggleFeedback(Favorites.ToggleOutcome.INVALID))
        assertEquals(true, SavedRoomPolicy.toggleFeedback(
            Favorites.ToggleOutcome.FULL)?.contains("收藏已满"))
        assertNull(SavedRoomPolicy.toggleFeedback(
            Favorites.ToggleOutcome.ADDED))
        assertNull(SavedRoomPolicy.toggleFeedback(
            Favorites.ToggleOutcome.REMOVED))
    }
}
