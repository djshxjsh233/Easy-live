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
}
