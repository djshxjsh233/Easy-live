package com.muse.purelive.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedRoom(
    val site: String,
    val roomId: String,
    val nickname: String,
    val title: String,
    val savedAt: Long,
)

/** Favorites + watch history in SharedPreferences (JSON), newest first. */
class Favorites(context: Context) {
    private val prefs = context.getSharedPreferences("purelive_rooms", Context.MODE_PRIVATE)

    fun favorites(): List<SavedRoom> = read("favorites")
    fun history(): List<SavedRoom> = read("history")

    fun isFavorite(site: String, roomId: String): Boolean =
        favorites().any { it.site == site && it.roomId == roomId }

    fun toggleFavorite(room: SavedRoom): Boolean {
        val list = favorites().toMutableList()
        val existing = list.indexOfFirst { it.site == room.site && it.roomId == room.roomId }
        val nowFavorite = if (existing >= 0) {
            list.removeAt(existing); false
        } else {
            list.add(0, room.copy(savedAt = System.currentTimeMillis())); true
        }
        write("favorites", list)
        return nowFavorite
    }

    fun recordHistory(room: SavedRoom) {
        val list = history().filterNot { it.site == room.site && it.roomId == room.roomId }
            .toMutableList()
        list.add(0, room.copy(savedAt = System.currentTimeMillis()))
        write("history", list.take(50))
    }

    fun clearHistory() = write("history", emptyList())

    fun removeFavorite(site: String, roomId: String) =
        write("favorites", favorites().filterNot { it.site == site && it.roomId == roomId })

    fun removeHistory(site: String, roomId: String) =
        write("history", history().filterNot { it.site == site && it.roomId == roomId })

    private fun read(key: String): List<SavedRoom> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SavedRoom(
                    site = o.optString("site"), roomId = o.optString("roomId"),
                    nickname = o.optString("nickname"), title = o.optString("title"),
                    savedAt = o.optLong("savedAt"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun write(key: String, list: List<SavedRoom>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("site", r.site); put("roomId", r.roomId)
                put("nickname", r.nickname); put("title", r.title); put("savedAt", r.savedAt)
            })
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
