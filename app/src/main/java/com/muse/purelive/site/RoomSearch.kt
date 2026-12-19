package com.muse.purelive.site

/**
 * Keyword search over the live hot-list pool, ranked the way the user
 * specified for pure_live: anchor-name matches before title matches,
 * and within each field exact before prefix before contains. Pure so
 * it is JVM unit-testable; the pool itself comes from RoomList.search.
 */
object RoomSearch {
    private fun norm(s: String): String =
        s.lowercase().filter { !it.isWhitespace() }

    /** Lower is better; null = no match. */
    fun tier(room: RoomSummary, keyword: String): Int? {
        val k = norm(keyword)
        if (k.isEmpty()) return null
        val nick = norm(room.nickname)
        val title = norm(room.title)
        return when {
            nick == k -> 0
            nick.startsWith(k) -> 1
            nick.contains(k) -> 2
            title == k -> 3
            title.startsWith(k) -> 4
            title.contains(k) -> 5
            else -> null
        }
    }

    fun rank(rooms: List<RoomSummary>, keyword: String): List<RoomSummary> =
        rooms.mapNotNull { room -> tier(room, keyword)?.let { room to it } }
            .sortedWith(compareBy<Pair<RoomSummary, Int>> { it.second }
                .thenByDescending { it.first.viewers })
            .map { it.first }

    /**
     * Merge the same room seen in several pools (native search, hot
     * list, category boards): keep the copy that can actually play
     * (stream urls), then the one with a cover, then most viewers.
     */
    fun dedupe(rooms: List<RoomSummary>): List<RoomSummary> =
        rooms.groupBy { it.site to it.roomId }.values.map { group ->
            val best = group.maxWithOrNull(
                compareBy<RoomSummary> { it.streamUrls.isNotEmpty() }
                    // A copy with a quality ladder / danmaku id plays
                    // strictly better than a bare playable copy.
                    .thenBy { it.qualities.isNotEmpty() }
                    .thenBy { it.danmakuId.isNotEmpty() }
                    .thenBy { it.cover != null }
                    .thenBy { it.avatar != null }
                    .thenBy { it.viewers }) ?: group.first()
            // Field merge: the playable copy often carries no
            // nickname/title (or a stale viewer count) while a
            // non-playable copy has them; dropping them made the
            // card blank and search tiering miss the room.
            best.copy(
                nickname = best.nickname.ifBlank {
                    group.firstOrNull { it.nickname.isNotBlank() }
                        ?.nickname.orEmpty() },
                title = best.title.ifBlank {
                    group.firstOrNull { it.title.isNotBlank() }
                        ?.title.orEmpty() },
                viewers = group.maxOf { it.viewers },
            )
        }

    /**
     * Empty search result with a failed source is not "not found":
     * surface the first source error instead of disguising a
     * partial failure as an empty result.
     */
    fun emptyResultFailure(
        resultEmpty: Boolean, errors: List<Throwable?>,
    ): Throwable? = if (resultEmpty)
        errors.firstOrNull { it != null } else null
}

/** Room/danmaku id sanity shared by hot, search and category lists. */
object RoomIdPolicy {
    /** Blank and "0" ids are missing-field artefacts, not rooms. */
    fun isUsableRoomId(id: String): Boolean =
        id.trim().let { it.isNotEmpty() && it != "0" }

    /** Danmaku id to keep: trimmed, or empty for blank/"0". */
    fun cleanDanmakuId(id: String): String =
        id.trim().takeIf { it.isNotEmpty() && it != "0" }.orEmpty()
}
