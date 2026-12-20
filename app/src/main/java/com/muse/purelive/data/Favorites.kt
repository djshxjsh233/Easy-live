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
    // Cover/avatar captured from the room list so favorites/history
    // render as pure_live room cards, not bare text rows. Null for
    // rooms saved before covers were stored (old JSON still reads).
    val cover: String? = null,
    val avatar: String? = null,
)

/** Merge a freshly opened room over its previously saved entry. */
object SavedRoomPolicy {
    /**
     * Opening a room by id (from favorites/history/search) knows no
     * title/cover/avatar; overwriting with blanks would strip the
     * card the user just tapped. Blank fields keep the old value,
     * present fields win (a renamed room updates).
     */
    fun merge(old: SavedRoom?, new: SavedRoom): SavedRoom = new.copy(
        nickname = new.nickname.ifBlank { old?.nickname ?: "" },
        title = new.title.ifBlank { old?.title ?: "" },
        cover = new.cover?.ifBlank { null } ?: old?.cover,
        avatar = new.avatar?.ifBlank { null } ?: old?.avatar,
    )

    /** Refresh a favorite's card from a fresh open, keeping its
     * savedAt/order: favorites otherwise froze at add-time title/
     * cover/avatar forever (renamed anchor, expired cover URL). */
    fun refreshFavorite(favorite: SavedRoom, fresh: SavedRoom): SavedRoom =
        merge(favorite, fresh).copy(savedAt = favorite.savedAt)

    /** The only five sites the app plays; anything else in stored
     *  prefs is corrupt/foreign and must not render as a card. */
    val SITES = setOf("哔哩哔哩", "斗鱼", "虎牙", "抖音", "快手")

    /**
     * Read-back cleanup for stored favorites/history: trim every
     * field, drop blank/foreign-site entries, dedupe site+roomId
     * keeping newest first, cap at [limit] (history 50). Untrimmed
     * ids broke favorite matching and duplicate keys crashed grids.
     */
    /**
     * Write-side normalization, the mirror of [normalizeRead]:
     * every entry point (toggle/record/remove) trims first, so a
     * room id carrying whitespace matches the trimmed stored copy
     * instead of adding a duplicate whose star can never be
     * un-toggled. Null for foreign-site / blank-id rooms, which
     * read-back would drop anyway.
     */
    fun normalizeWrite(room: SavedRoom): SavedRoom? {
        val normalized = room.copy(
            site = room.site.trim(), roomId = room.roomId.trim(),
            nickname = room.nickname.trim(), title = room.title.trim(),
            cover = room.cover?.trim()?.ifBlank { null },
            avatar = room.avatar?.trim()?.ifBlank { null },
        )
        return normalized.takeIf {
            it.site in SITES && it.roomId.isNotEmpty() }
    }

    /**
     * Pure toggle over the stored list: returns the new list and
     * whether the room is now a favorite. [known] is the history
     * copy whose card a re-favorite keeps; [now] stamps a fresh
     * favorite. An unusable room changes nothing.
     */
    fun toggle(
        current: List<SavedRoom>, room: SavedRoom,
        known: SavedRoom?, now: Long,
    ): Pair<List<SavedRoom>, Boolean> {
        val normalized = normalizeWrite(room) ?: return current to false
        val existing = current.indexOfFirst {
            it.site.trim() == normalized.site &&
                it.roomId.trim() == normalized.roomId }
        if (existing >= 0)
            return current.filterIndexed { i, _ -> i != existing } to false
        val entry = merge(known?.let { normalizeWrite(it) }, normalized)
            .copy(savedAt = now)
        return (listOf(entry) + current) to true
    }

    fun normalizeRead(rooms: List<SavedRoom>, limit: Int): List<SavedRoom> =
        rooms.map { r ->
            r.copy(
                site = r.site.trim(), roomId = r.roomId.trim(),
                nickname = r.nickname.trim(), title = r.title.trim(),
                cover = r.cover?.trim()?.ifBlank { null },
                avatar = r.avatar?.trim()?.ifBlank { null },
            )
        }.filter { it.site in SITES && it.roomId.isNotEmpty() }
            .distinctBy { it.site to it.roomId }
            .take(limit)
}

/** Favorites + watch history in SharedPreferences (JSON), newest first. */
class Favorites(context: Context) {
    private val prefs = context.getSharedPreferences("purelive_rooms", Context.MODE_PRIVATE)

    fun favorites(): List<SavedRoom> = read("favorites", Int.MAX_VALUE)
    fun history(): List<SavedRoom> = read("history", 50)

    fun toggleFavorite(room: SavedRoom): Boolean {
        val normalized = SavedRoomPolicy.normalizeWrite(room)
            ?: return false
        // Re-favoriting after an unfavorite may come from the
        // player bar (no cover); keep the history entry's card.
        val known = history().firstOrNull {
            it.site == normalized.site && it.roomId == normalized.roomId }
        val (list, nowFavorite) = SavedRoomPolicy.toggle(
            favorites(), normalized, known, System.currentTimeMillis())
        write("favorites", list)
        return nowFavorite
    }

    fun recordHistory(room: SavedRoom) {
        val room = SavedRoomPolicy.normalizeWrite(room) ?: return
        val old = history().firstOrNull { it.site == room.site && it.roomId == room.roomId }
            ?: favorites().firstOrNull { it.site == room.site && it.roomId == room.roomId }
        val list = history().filterNot { it.site == room.site && it.roomId == room.roomId }
            .toMutableList()
        val merged = SavedRoomPolicy.merge(old, room)
            .copy(savedAt = System.currentTimeMillis())
        list.add(0, merged)
        write("history", list.take(50))
        // Same room in favorites: refresh its card in place.
        val favs = favorites()
        if (favs.any { it.site == room.site && it.roomId == room.roomId }) {
            write("favorites", favs.map {
                if (it.site == room.site && it.roomId == room.roomId)
                    SavedRoomPolicy.refreshFavorite(it, merged) else it
            })
        }
    }

    fun clearHistory() = write("history", emptyList())

    fun removeFavorite(site: String, roomId: String) =
        write("favorites", favorites().filterNot {
            it.site == site.trim() && it.roomId == roomId.trim() })

    fun removeHistory(site: String, roomId: String) =
        write("history", history().filterNot {
            it.site == site.trim() && it.roomId == roomId.trim() })

    private fun read(key: String, limit: Int): List<SavedRoom> {
        // getString inside runCatching: a type-mismatched stored
        // value throws ClassCastException and crashed on launch.
        return runCatching {
            val raw = prefs.getString(key, null) ?: return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val site = o.optString("site")
                val roomId = o.optString("roomId")
                // Blank/duplicate entries (corrupt or hand-edited
                // prefs) crashed the favorites/history grids on
                // duplicate keys and opened garbage rooms.
                if (site.isBlank() || roomId.isBlank()) return@mapNotNull null
                SavedRoom(
                    site = site, roomId = roomId,
                    nickname = o.optString("nickname"), title = o.optString("title"),
                    savedAt = o.optLong("savedAt"),
                    cover = o.optString("cover").ifBlank { null },
                    avatar = o.optString("avatar").ifBlank { null },
                )
            }.let { SavedRoomPolicy.normalizeRead(it, limit) }
        }.getOrDefault(emptyList())
    }

    private fun write(key: String, list: List<SavedRoom>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("site", r.site); put("roomId", r.roomId)
                put("nickname", r.nickname); put("title", r.title); put("savedAt", r.savedAt)
                r.cover?.let { put("cover", it) }; r.avatar?.let { put("avatar", it) }
            })
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
