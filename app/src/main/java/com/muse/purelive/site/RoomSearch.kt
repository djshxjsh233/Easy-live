package com.muse.purelive.site

/**
 * Keyword search over the live hot-list pool, ranked the way the user
 * specified for pure_live: anchor-name matches before title matches,
 * and within each field exact before prefix before contains. Pure so
 * it is JVM unit-testable; the pool itself comes from RoomList.search.
 */
object RoomSearch {
    /** Shared match normalization: NFKC (full-width ＡＢＣ１２３
     *  folds to abc123), lowercase, whitespace-free, edge
     *  punctuation stripped ("主播。" typed with a trailing
     *  full stop matched nothing before). Interior punctuation
     *  stays: it can be part of a real nickname.
     *  NativeSearchPolicy.hasExact reuses this so "exact" means
     *  the same thing in tiering and in the page-2 decision. */
    fun norm(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
            .lowercase().filter { !it.isWhitespace() }
            .trim { !it.isLetterOrDigit() }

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
    fun dedupe(
        rooms: List<RoomSummary>, keyword: String = "",
    ): List<RoomSummary> =
        rooms.groupBy { it.site to it.roomId }.values.map { group ->
            val best = group.maxWithOrNull(
                compareBy<RoomSummary> { it.streamUrls.isNotEmpty() }
                    // A copy with a quality ladder / danmaku id plays
                    // strictly better than a bare playable copy.
                    .thenBy { it.qualities.isNotEmpty() }
                    .thenBy { it.danmakuId.isNotBlank() }
                    // An empty-string cover is not a cover: counting
                    // it as one let a coverless copy win the merge.
                    .thenBy { !it.cover.isNullOrBlank() }
                    .thenBy { !it.avatar.isNullOrBlank() }
                    .thenBy { it.viewers }) ?: group.first()
            // Field merge: the playable copy often carries no
            // nickname/title/cover (or a stale viewer count) while
            // a non-playable copy has them; dropping them made the
            // card blank, lost the danmaku id / quality ladder, and
            // search tiering miss the room. Every field takes the
            // best copy's value first, then the group's first
            // non-blank one; stream urls union across copies.
            // Keyword-aware name merge: the playable copy may
            // carry a renamed/title-like nickname while the
            // native-search copy has the exact anchor name.
            // Taking the playable copy's name dropped the exact
            // match tier (rank runs after dedupe). With a keyword,
            // nickname/title come from the best-tier copy.
            val named = if (keyword.isBlank()) best else
                group.minWithOrNull(compareBy<RoomSummary> {
                    tier(it, keyword) ?: Int.MAX_VALUE }) ?: best
            best.copy(
                nickname = named.nickname.ifBlank {
                    best.nickname.ifBlank {
                        group.firstOrNull { it.nickname.isNotBlank() }
                            ?.nickname.orEmpty() } },
                title = named.title.ifBlank {
                    best.title.ifBlank {
                        group.firstOrNull { it.title.isNotBlank() }
                            ?.title.orEmpty() } },
                viewers = group.maxOf { it.viewers },
                cover = best.cover?.takeIf { it.isNotBlank() }
                    ?: group.firstOrNull { !it.cover.isNullOrBlank() }?.cover,
                avatar = best.avatar?.takeIf { it.isNotBlank() }
                    ?: group.firstOrNull { !it.avatar.isNullOrBlank() }?.avatar,
                streamUrls = (best.streamUrls +
                    group.flatMap { it.streamUrls }).distinct(),
                danmakuId = best.danmakuId.ifBlank {
                    group.firstOrNull { it.danmakuId.isNotBlank() }
                        ?.danmakuId.orEmpty() },
                qualities = best.qualities.ifEmpty {
                    group.firstOrNull { it.qualities.isNotEmpty() }
                        ?.qualities.orEmpty() },
            )
        }

    /**
     * Append-merge of one room seen again on a later page: the
     * fresh copy's fields win (viewers/title/cover actually
     * update), blank fresh fields keep the shown copy's, stream
     * urls union fresh-first. Unlike [dedupe] (best copy wins,
     * for search pools) this never resurrects stale fields.
     */
    fun mergeFresh(old: RoomSummary, fresh: RoomSummary): RoomSummary =
        fresh.copy(
            // A later page missing viewers (0) must not zero the
            // count already shown, like the blank-string fields.
            viewers = if (fresh.viewers > 0) fresh.viewers else old.viewers,
            title = fresh.title.ifBlank { old.title },
            nickname = fresh.nickname.ifBlank { old.nickname },
            cover = fresh.cover?.takeIf { it.isNotBlank() } ?: old.cover,
            avatar = fresh.avatar?.takeIf { it.isNotBlank() } ?: old.avatar,
            streamUrls = (fresh.streamUrls + old.streamUrls).distinct(),
            danmakuId = fresh.danmakuId.ifBlank { old.danmakuId },
            qualities = fresh.qualities.ifEmpty { old.qualities },
        )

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
    /**
     * Blank and all-zero ids ("0", "00", …) are missing-field
     * artefacts, not rooms. Alphanumeric ids containing zeros
     * ("0abc", huya host names) stay usable.
     */
    fun isUsableRoomId(id: String): Boolean =
        id.trim().let { it.isNotEmpty() && !it.all { c -> c == '0' } }

    /** Danmaku id to keep: trimmed, or empty for blank/all-zero. */
    fun cleanDanmakuId(id: String): String =
        id.trim().takeIf { isUsableRoomId(it) }.orEmpty()

    /** Room id to keep: trimmed, or empty for blank/all-zero.
     *  Parsers validated the trimmed value but stored the raw
     *  string, so a padded id (" 123 ") never matched the
     *  favorites layer's trimmed id (star stayed dark, duplicate
     *  favorites) and put a raw space into request URLs. */
    fun cleanRoomId(id: String): String =
        id.trim().takeIf { isUsableRoomId(it) }.orEmpty()
}
