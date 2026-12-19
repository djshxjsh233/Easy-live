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
}
