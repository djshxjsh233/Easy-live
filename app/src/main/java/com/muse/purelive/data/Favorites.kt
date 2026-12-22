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
        // Sites fall back to nickname=roomId when the nickname
        // source fails transiently; that non-blank fallback used
        // to overwrite the saved real nickname on card + history.
        nickname = when {
            new.nickname.isBlank() -> old?.nickname ?: ""
            new.nickname == new.roomId && old != null &&
                old.nickname.isNotBlank() && old.nickname != old.roomId ->
                old.nickname
            else -> new.nickname
        },
        title = new.title.ifBlank { old?.title ?: "" },
        cover = new.cover?.ifBlank { null } ?: old?.cover,
        avatar = new.avatar?.ifBlank { null } ?: old?.avatar,
    )

    /** Refresh a favorite's card from a fresh open, keeping its
     * savedAt/order: favorites otherwise froze at add-time title/
     * cover/avatar forever (renamed anchor, expired cover URL). */
    fun refreshFavorite(favorite: SavedRoom, fresh: SavedRoom): SavedRoom =
        merge(favorite, fresh).copy(savedAt = favorite.savedAt)

    /** Favorites cap: unbounded favorites meant an unbounded JSON
     *  blob re-parsed on the main thread at every toggle/record. */
    const val MAX_FAVORITES = 500
    const val MAX_HISTORY = 50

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
            it.site in SITES && it.roomId.isNotEmpty() &&
                !it.roomId.all { c -> c == '0' } }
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
        // At cap, refuse the new favorite instead of silently
        // dropping the oldest one the user chose to keep.
        if (current.size >= MAX_FAVORITES) return current to false
        // Monotonic stamp: clock rollback / a future savedAt in
        // the list would otherwise bury the just-added favorite.
        val stamp = maxOf(now, (current.maxOfOrNull { it.savedAt } ?: 0L) + 1)
        val entry = merge(known?.let { normalizeWrite(it) }, normalized)
            .copy(savedAt = stamp)
        return (listOf(entry) + current) to true
    }

    /**
     * Alias -> canonical identity migration: opening huya by
     * alias (baozha) or bilibili by short id resolves to the
     * numeric room id, but a favorite/history entry stored under
     * the alias stayed a second identity -- star state missed,
     * duplicates accumulated, and the alias card never refreshed.
     * Rewrite the alias entry to the canonical id; if both exist,
     * merge the alias card into the canonical entry (canonical
     * position/savedAt win) and drop the alias.
     */
    /**
     * Whether the user deleted this room's history entry while
     * its open was in flight. Both identities count: deleting
     * the alias entry (the id the open was requested with)
     * while the fetch resolved to the canonical id used to slip
     * past the canonical-only check, and recordHistory then
     * resurrected the just-deleted room under the canonical id.
     */
    fun removedDuringOpen(
        before: Map<Pair<String, String>, Int>,
        after: Map<Pair<String, String>, Int>,
        site: String, requestId: String, canonicalId: String,
    ): Boolean = listOf(requestId, canonicalId).distinct().any { id ->
        (after[site to id] ?: 0) != (before[site to id] ?: 0)
    }

    /** User-facing note for a favorite toggle outcome; null when
     *  the star state itself is feedback enough. INVALID (blank/
     *  foreign/all-zero id) used to be swallowed silently, so
     *  tapping the star did nothing with no explanation. */
    fun toggleFeedback(outcome: Favorites.ToggleOutcome): String? =
        when (outcome) {
            Favorites.ToggleOutcome.FULL ->
                "收藏已满（$MAX_FAVORITES），先取消一些再关注"
            Favorites.ToggleOutcome.INVALID ->
                "这个房间信息不完整，暂时不能收藏"
            Favorites.ToggleOutcome.ADDED,
            Favorites.ToggleOutcome.REMOVED -> null
        }

    fun migrateIdentity(
        rooms: List<SavedRoom>, site: String,
        aliasId: String, canonicalId: String,
    ): List<SavedRoom> {
        val alias = aliasId.trim(); val canonical = canonicalId.trim()
        if (alias.isEmpty() || canonical.isEmpty() || alias == canonical)
            return rooms
        val aliasEntry = rooms.firstOrNull {
            it.site == site && it.roomId == alias } ?: return rooms
        val hasCanonical = rooms.any {
            it.site == site && it.roomId == canonical }
        return if (!hasCanonical) {
            rooms.map {
                if (it.site == site && it.roomId == alias)
                    it.copy(roomId = canonical) else it
            }
        } else {
            rooms.mapNotNull {
                when {
                    it.site == site && it.roomId == alias -> null
                    it.site == site && it.roomId == canonical ->
                        merge(aliasEntry.copy(roomId = canonical), it)
                            .copy(savedAt = it.savedAt)
                    else -> it
                }
            }
        }
    }

    fun normalizeRead(rooms: List<SavedRoom>, limit: Int): List<SavedRoom> =
        rooms.map { r ->
            // Old archives stored "nickname · title" glued into
            // nickname with a blank title (fetchers did that);
            // split it back so cards stop showing the title as
            // the anchor. Only when title is blank, so a real
            // nickname containing " · " with its own title stays.
            val glued = r.title.isBlank() && " · " in r.nickname
            r.copy(
                site = r.site.trim(), roomId = r.roomId.trim(),
                nickname = if (glued)
                    r.nickname.substringBefore(" · ").trim()
                    else r.nickname.trim(),
                title = if (glued)
                    r.nickname.substringAfter(" · ").trim()
                    else r.title.trim(),
                cover = r.cover?.trim()?.ifBlank { null },
                avatar = r.avatar?.trim()?.ifBlank { null },
            )
        }.filter { it.site in SITES && it.roomId.isNotEmpty() &&
                !it.roomId.all { c -> c == '0' } }
            // Newest first by savedAt (stable: legacy savedAt=0
            // rows keep stored order); dedupe then keeps the
            // newest copy and the cap drops the oldest, not
            // whatever happened to sit at the list tail.
            .sortedByDescending { it.savedAt }
            .distinctBy { it.site to it.roomId }
            .take(limit)
}

/** Favorites + watch history in SharedPreferences (JSON), newest first. */
class Favorites(context: Context) {
    private val prefs = context.getSharedPreferences("purelive_rooms", Context.MODE_PRIVATE)

    // Parsed-list cache keyed by the raw stored string: every
    // toggle/record re-read history+favorites several times on
    // the main thread, re-parsing the whole JSON each time.
    // getString is cheap; JSONArray parsing was the cost.
    private val cache = mutableMapOf<String, Pair<String?, List<SavedRoom>>>()

    fun favorites(): List<SavedRoom> =
        read("favorites", SavedRoomPolicy.MAX_FAVORITES)
    fun history(): List<SavedRoom> =
        read("history", SavedRoomPolicy.MAX_HISTORY)

    enum class ToggleOutcome { ADDED, REMOVED, FULL, INVALID }

    fun toggleFavorite(room: SavedRoom): Boolean =
        toggleFavoriteOutcome(room) == ToggleOutcome.ADDED

    /** Full-cap refusal used to be silent: the star simply did
     *  not change and the button looked broken. */
    fun toggleFavoriteOutcome(room: SavedRoom): ToggleOutcome {
        val normalized = SavedRoomPolicy.normalizeWrite(room)
            ?: return ToggleOutcome.INVALID
        // Re-favoriting after an unfavorite may come from the
        // player bar (no cover); keep the history entry's card.
        val known = history().firstOrNull {
            it.site == normalized.site && it.roomId == normalized.roomId }
        val before = favorites()
        val wasFavorite = before.any {
            it.site == normalized.site && it.roomId == normalized.roomId }
        if (!wasFavorite && before.size >= SavedRoomPolicy.MAX_FAVORITES)
            return ToggleOutcome.FULL
        val (list, nowFavorite) = SavedRoomPolicy.toggle(
            before, normalized, known, System.currentTimeMillis())
        write("favorites", list)
        return if (nowFavorite) ToggleOutcome.ADDED
            else ToggleOutcome.REMOVED
    }

    fun recordHistory(room: SavedRoom) {
        val room = SavedRoomPolicy.normalizeWrite(room) ?: return
        val old = history().firstOrNull { it.site == room.site && it.roomId == room.roomId }
            ?: favorites().firstOrNull { it.site == room.site && it.roomId == room.roomId }
        val list = history().filterNot { it.site == room.site && it.roomId == room.roomId }
            .toMutableList()
        // Include the removed old entry's stamp: a future
        // timestamp (clock rollback) on it made the fresh stamp
        // smaller, and read-back sorting buried the just-watched
        // room below older ones.
        val stamp = maxOf(System.currentTimeMillis(),
            (list.maxOfOrNull { it.savedAt } ?: 0L) + 1,
            (old?.savedAt ?: 0L) + 1)
        val merged = SavedRoomPolicy.merge(old, room)
            .copy(savedAt = stamp)
        list.add(0, merged)
        write("history", list.take(SavedRoomPolicy.MAX_HISTORY))
        // Same room in favorites: refresh its card in place.
        val favs = favorites()
        if (favs.any { it.site == room.site && it.roomId == room.roomId }) {
            write("favorites", favs.map {
                if (it.site == room.site && it.roomId == room.roomId)
                    SavedRoomPolicy.refreshFavorite(it, merged) else it
            })
        }
    }

    /** Rewrite alias-id entries to the canonical room id in
     *  both lists (see SavedRoomPolicy.migrateIdentity). */
    fun migrateIdentity(site: String, aliasId: String, canonicalId: String) {
        val favs = favorites()
        val migratedFavs = SavedRoomPolicy.migrateIdentity(
            favs, site, aliasId, canonicalId)
        if (migratedFavs != favs) write("favorites", migratedFavs)
        val hist = history()
        val migratedHist = SavedRoomPolicy.migrateIdentity(
            hist, site, aliasId, canonicalId)
        if (migratedHist != hist) write("history", migratedHist)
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
        val raw = runCatching { prefs.getString(key, null) }
            .getOrNull()
        cache[key]?.let { (cachedRaw, cachedList) ->
            if (cachedRaw == raw) return cachedList
        }
        val parsed = runCatching {
            if (raw == null) return@runCatching emptyList()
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
        cache[key] = raw to parsed
        return parsed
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
        val raw = arr.toString()
        prefs.edit().putString(key, raw).apply()
        // Keep the cache authoritative for this process even
        // though apply() persists asynchronously.
        cache[key] = raw to SavedRoomPolicy.normalizeRead(
            list, if (key == "favorites")
                SavedRoomPolicy.MAX_FAVORITES
                else SavedRoomPolicy.MAX_HISTORY)
    }
}
