package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Kuaishou Live via the official public web home/list contract only.
 * That endpoint is unsigned and returns playUrls with quality
 * representations for listed rooms. Room-page stream APIs require request
 * signing (sig/sig3/xfalcon), which we do not replicate; rooms not present
 * in the public lists therefore report that clearly instead of faking play.
 * Lookup scans the random home sample first, then the deterministic
 * category boards (see KsRoomLookupPolicy).
 */
object Kuaishou {
    private const val REFERER = "https://live.kuaishou.com/"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    fun parseAuthorId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[A-Za-z0-9_-]{2,40}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("live.kuaishou.com", "www.kuaishou.com", "kuaishou.com")) return null
        val seg = uri.path.split('/').filter { it.isNotEmpty() }
        // Non-live sections are not author ids (short-video/<id>
        // used to scan the boards for an author "short-video").
        if (seg.firstOrNull()?.lowercase() in
            setOf("short-video", "photo", "fw", "profile-feed"))
            return null
        // /u/<id> is the official shape; a bare /<id> is what
        // RoomLinkParser already accepted, so accept it here too
        // instead of the two parsers disagreeing on the same link.
        return if (seg.firstOrNull() == "u" ||
            (uri.host?.lowercase() != "live.kuaishou.com" &&
                seg.firstOrNull()?.lowercase() == "profile"))
            seg.getOrNull(1)
            else seg.firstOrNull()
    }

    fun fetchRoom(raw: String): LiveRoom {
        val authorId = parseAuthorId(raw) ?: throw IllegalArgumentException("快手ID或链接格式不对")
        val deadline = System.currentTimeMillis() + KsRoomLookupPolicy.LOOKUP_BUDGET_MS
        var failed = 0
        var total = 0
        // Line-less copy of the room: kept as fallback, but the
        // scan continues -- another copy may carry stream lines.
        var lineless: LiveRoom? = null
        // Phase 1: random home sample (cheap; hot rooms land here).
        // A failed page no longer aborts the lookup -- the boards
        // below are the deterministic path anyway.
        for (page in 1..KsRoomLookupPolicy.HOME_PAGES) {
            if (KsRoomLookupPolicy.expired(deadline, System.currentTimeMillis())) {
                // A line-less copy already found proves the room
                // is listed; throwing the timeout here discarded
                // that proof (phase 2 already returned it).
                if (KsRoomLookupPolicy.returnLinelessOnExpiry(lineless != null))
                    return lineless!!
                throw IllegalStateException(KsRoomLookupPolicy.timeoutMessage())
            }
            total++
            val found = runCatching {
                val req = Request.Builder()
                    .url("https://live.kuaishou.com/live_api/home/list?page=$page&size=20")
                    .header("User-Agent", UA).header("Referer", REFERER).build()
                val remaining = KsRoomLookupPolicy.remainingMs(
                    deadline, System.currentTimeMillis())
                val body = client.newBuilder()
                    .callTimeout(minOf(20_000L, remaining.coerceAtLeast(1L)),
                        TimeUnit.MILLISECONDS)
                    .build().newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
                    resp.body?.string() ?: throw IllegalStateException("空响应")
                }
                findAuthor(JSONObject(body), authorId)
            }.onFailure { failed++ }.getOrNull()
            if (found != null) {
                if (KsRoomLookupPolicy.hasLines(
                        found.streamUrls, found.qualities.map { it.urls }))
                    return found
                if (lineless == null) lineless = found
            }
        }
        // Phase 2: deterministic category boards, page 1 then 2,
        // the same pool kuaishou search scans. Parallel with one
        // retry per board (boards intermittently drop connections).
        if (KsRoomLookupPolicy.expired(deadline, System.currentTimeMillis()))
            return lineless ?: throw IllegalStateException(
                KsRoomLookupPolicy.timeoutMessage())
        val categories = runCatching { Categories.fetch("快手") }
            .recoverCatching {
                // Retry only inside the budget: the retry used to
                // run past the 45s deadline unchecked.
                if (KsRoomLookupPolicy.expired(
                        deadline, System.currentTimeMillis())) throw it
                Categories.fetch("快手")
            }
            .onFailure { failed++; total++ }
            .getOrDefault(emptyList())
        if (categories.isNotEmpty()) {
            val exec = java.util.concurrent.Executors.newFixedThreadPool(16)
            try {
                for (boardPage in KsRoomLookupPolicy.BOARD_PAGES) {
                    val futs = categories.map { cat ->
                        exec.submit<Result<List<RoomSummary>>> {
                            runCatching { Categories.rooms(cat, boardPage) }
                                .recoverCatching {
                                    if (KsRoomLookupPolicy.expired(
                                            deadline,
                                            System.currentTimeMillis()))
                                        throw it
                                    Categories.rooms(cat, boardPage)
                                }
                        }
                    }
                    // Scan finished boards first: waiting on the
                    // first slow board in list order burned the
                    // whole budget while a later board already
                    // held the author (with lines) done.
                    for (fut in futs) {
                        if (!fut.isDone) continue
                        val doneRooms = runCatching { fut.get() }
                            .getOrElse { Result.failure(it) }
                            .getOrDefault(emptyList())
                        val doneHit = KsRoomLookupPolicy
                            .findAuthor(doneRooms, authorId) ?: continue
                        val doneRoom = summaryToRoom(doneHit)
                        if (KsRoomLookupPolicy.hasLines(
                                doneRoom.streamUrls,
                                doneRoom.qualities.map { it.urls }))
                            return doneRoom
                        if (lineless == null) lineless = doneRoom
                    }
                    for (fut in futs) {
                        total++
                        val left = KsRoomLookupPolicy.remainingMs(
                            deadline, System.currentTimeMillis())
                        if (left <= 0 && !fut.isDone)
                            return lineless ?: throw IllegalStateException(
                                KsRoomLookupPolicy.timeoutMessage())
                        val rooms = runCatching {
                            if (fut.isDone) fut.get()
                            else fut.get(left, TimeUnit.MILLISECONDS)
                        }
                            .getOrElse { Result.failure(it) }
                            .onFailure { failed++ }
                            .getOrDefault(emptyList())
                        val hit = KsRoomLookupPolicy.findAuthor(rooms, authorId)
                        if (hit != null) {
                            val room = summaryToRoom(hit)
                            if (KsRoomLookupPolicy.hasLines(
                                    room.streamUrls,
                                    room.qualities.map { it.urls }))
                                return room
                            if (lineless == null) lineless = room
                        }
                    }
                }
            } finally {
                exec.shutdownNow()
            }
        }
        // Whole scan done: a line-less copy at least proves the
        // room exists; report it (no lines) instead of not-found.
        lineless?.let { return it }
        throw IllegalStateException(
            KsRoomLookupPolicy.notFoundMessage(failed, total))
    }

    private fun summaryToRoom(summary: RoomSummary): LiveRoom = LiveRoom(
        site = "快手", roomId = summary.roomId,
        nickname = summary.nickname,
        // A board entry is a live room; without stream urls it
        // is live-but-unplayable ("暂未取到线路"), not offline.
        isLive = true,
        streamUrl = summary.streamUrls.firstOrNull()
            ?: summary.qualities.firstOrNull()?.urls?.firstOrNull(),
        headers = mapOf("User-Agent" to UA, "Referer" to REFERER),
        streamUrls = summary.streamUrls.ifEmpty {
            summary.qualities.flatMap { it.urls }.distinct() },
        qualities = summary.qualities,
        danmakuId = summary.danmakuId,
        title = summary.title, cover = summary.cover,
        avatar = summary.avatar,
    )

    private fun findAuthor(root: JSONObject, authorId: String): LiveRoom? {
        val list = root.optJSONObject("data")?.optJSONArray("list") ?: return null
        for (i in 0 until list.length()) {
            val groups = list.optJSONObject(i)?.optJSONArray("gameLiveInfo") ?: continue
            for (j in 0 until groups.length()) {
                val rooms = groups.optJSONObject(j)?.optJSONArray("liveInfo") ?: continue
                for (k in 0 until rooms.length()) {
                    val room = rooms.optJSONObject(k) ?: continue
                    val author = room.optJSONObject("author") ?: continue
                    if (author.optString("id") != authorId) continue
                    val qualities = parseQualities(room)
                    val urls = qualities.flatMap { it.urls }.distinct()
                    return LiveRoom(
                        site = "快手", roomId = authorId,
                        nickname = author.optString("name", authorId),
                        // living is always false in this payload even
                        // with playUrls (measured 2026-12-17). Being
                        // listed in the live home sample at all is
                        // the live signal: a line-less copy is live
                        // but unplayable, and reporting it not-live
                        // showed "未开播" for a room on the board.
                        isLive = true,
                        streamUrl = urls.firstOrNull(),
                        headers = mapOf("User-Agent" to UA, "Referer" to REFERER),
                        streamUrls = urls, qualities = qualities,
                        danmakuId = RoomIdPolicy.cleanDanmakuId(
                            room.optString("liveStreamId")
                                .ifEmpty { room.optString("id") }),
                        title = room.optString("caption")
                            .ifEmpty { room.optString("title") },
                        cover = room.optString("poster").ifEmpty { null },
                        avatar = author.optString("avatar").ifEmpty { null },
                    )
                }
            }
        }
        return null
    }

    fun parseQualities(room: JSONObject): List<QualityOption> {
        data class Rep(val label: String, val url: String,
            val level: Int, val bitrate: Int, val hidden: Boolean,
            val codec: String, val width: Int, val height: Int)
        val reps = mutableListOf<Rep>()
        val playUrls = room.optJSONArray("playUrls") ?: return emptyList()
        for (i in 0 until playUrls.length()) {
            val arr = playUrls.optJSONObject(i)?.optJSONObject("adaptationSet")
                ?.optJSONArray("representation") ?: continue
            for (j in 0 until arr.length()) {
                val rep = arr.optJSONObject(j) ?: continue
                val url = rep.optString("url").trim()
                if (!url.startsWith("http")) continue
                val label = rep.optString("name").ifEmpty { rep.optString("shortName") }
                    .ifEmpty { "清晰度${rep.optInt("level")}" }
                // Server codec descriptor when the representation
                // carries one (descriptor / codec spellings, values
                // like h264/hevc); absent -> "" unknown, never
                // guessed from the url. Container likewise comes
                // from the url suffix in the kernel policy (these
                // lines are HLS in practice, so HEVC here still
                // hardware-decodes on the user's kernel).
                val codec = listOf("descriptor", "codec", "codec_name",
                    "videoCodec", "video_codec")
                    .firstNotNullOfOrNull {
                        rep.optString(it).trim().takeIf { v -> v.isNotEmpty() }
                    }.orEmpty()
                // Declared size when the representation carries one
                // (width/height, absent in today's payload -- probed
                // 2026-12-24); the room landscape flag below is the
                // geometry hint that actually arrives.
                reps += Rep(label, url, rep.optInt("level"),
                    rep.optInt("bitrate"), rep.optBoolean("hidden", false),
                    codec, rep.optInt("width"), rep.optInt("height"))
            }
        }
        // Hidden reps are backup only: all-hidden used to yield
        // no quality (and no lines) at all.
        val visible = reps.filter { !it.hidden }.ifEmpty { reps }
        // Order by server level/bitrate, not insertion order
        // reversed (server order is not guaranteed ascending).
        // Group by (label, level), not label alone: the same
        // name at two levels is two tiers; label grouping folded
        // the lower tier into the higher one's line list.
        return visible.groupBy { it.label to it.level }.entries
            .sortedWith(compareByDescending<Map.Entry<Pair<String, Int>, List<Rep>>> {
                it.value.maxOf { r -> r.level }
            }.thenByDescending { it.value.maxOf { r -> r.bitrate } })
            .map { (labelLevel, group) ->
                val ordered = group.sortedWith(
                    compareByDescending<Rep> { it.level }
                        .thenByDescending { it.bitrate })
                    .distinctBy { it.url }
                // Geometry hint: representation size if declared,
                // else the room's own landscape flag as the
                // conventional shape (portrait rooms open in a
                // portrait box before the first frame; the decoder
                // ratio replaces it). No flag -> 0x0 unknown.
                val declared = ordered.firstOrNull {
                    com.muse.purelive.player.StreamGeometryPolicy
                        .validatedHint(it.width, it.height) }
                val (hintW, hintH) = when {
                    declared != null -> declared.width to declared.height
                    room.has("landscape") -> com.muse.purelive.player
                        .StreamGeometryPolicy.conventional(
                            portrait = !room.optBoolean("landscape"))
                    else -> 0 to 0
                }
                QualityOption(labelLevel.first, ordered.map { it.url },
                    ordered.map { it.codec },
                    id = "level:${labelLevel.second}:${labelLevel.first}",
                    width = hintW, height = hintH)
            }
    }
}
