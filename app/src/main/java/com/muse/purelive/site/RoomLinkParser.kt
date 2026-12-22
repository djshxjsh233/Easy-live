package com.muse.purelive.site

/**
 * Parses what the user pastes into the search box: a plain room id, a
 * room page link from one of the five sites, or a direct stream URL.
 * Pure string logic (no Android types) so it is JVM unit-testable.
 *
 * A pasted link also determines the site, overriding the chip the user
 * happened to leave selected; an unrecognised link is rejected with a
 * clear message instead of being sent to a site fetcher as a garbage
 * room id that fails with a confusing network error.
 */
object RoomLinkParser {

    sealed interface Result {
        data class Room(val site: String, val roomId: String) : Result
        data class Stream(val url: String) : Result
        data class Invalid(val message: String) : Result
    }

    // host suffix -> site name; path segment index holding the room id
    // (kuaishou room links are /u/<authorId>).
    // Apex entries cover www./m. subdomains by suffix match, the
    // same hosts each site's own parser accepts (Bilibili/Douyin/
    // Kuaishou accept www.+apex, but this parser used to reject
    // www.douyin.com/www.kuaishou.com/www.bilibili.com links the
    // fetchers would have taken). Live-subdomain entries stay
    // first so they win over their apex.
    private val siteHosts = listOf(
        Triple("live.bilibili.com", "哔哩哔哩", 0),
        Triple("bilibili.com", "哔哩哔哩", 0),
        Triple("douyu.com", "斗鱼", 0),
        Triple("huya.com", "虎牙", 0),
        Triple("live.douyin.com", "抖音", 0),
        Triple("douyin.com", "抖音", 0),
        Triple("live.kuaishou.com", "快手", -1), // /u/<id> or /<id>
        Triple("kuaishou.com", "快手", -1),
    )

    private val plainId = Regex("[A-Za-z0-9_-]+")

    // Share sheets paste surrounding text around the link
    // ("【主播】正在直播 https://live.douyin.com/123 复制打开…");
    // pull the first URL-shaped token out instead of rejecting the
    // whole paste. Trailing CJK punctuation is not part of the URL.
    // CJK and bracket characters terminate the URL even with no
    // space: share text glues the suffix straight on
    // ("https://live.douyin.com/123复制打开抖音") and bracketed
    // pastes wrap it ("[https://live.douyin.com/123]"); without
    // this the room id absorbed the suffix and never matched.
    private val embeddedUrl = Regex(
        "https?://[^\\s，。；、）】》\"'\\[\\]{}<>\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]+",
        RegexOption.IGNORE_CASE)

    fun parse(input: String, selectedSite: String): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.Invalid("请输入房间号或链接")
        val text = if (plainId.matches(trimmed)) trimmed
            else embeddedUrl.find(trimmed)?.value
                ?.trimEnd('.', ',', ')', ']', '}', '>', ';', '!', ':')
                ?: trimmed

        val lowerText = text.lowercase()
        val looksLikeUrl = text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true) ||
            siteHosts.any { (host, _, _) ->
                // Any subdomain schemeless too (m.douyu.com/room/123
                // was rejected though the wrapper handling exists).
                val hostPart = text.substringBefore('/').lowercase()
                "/" in text && (hostPart == host ||
                    hostPart.endsWith(".$host")) } ||
            // Schemeless direct stream (cdn.example.com/live/a.flv?...)
            ("/" in text && (".flv" in lowerText || ".m3u8" in lowerText))

        if (!looksLikeUrl) {
            // "0"/"00" is a missing-field artefact, not a room:
            // opening it only fails confusingly in the fetcher.
            return if (plainId.matches(text) &&
                RoomIdPolicy.isUsableRoomId(text))
                Result.Room(selectedSite, text)
            else Result.Invalid("房间号格式不对，请输入房间号或直播间链接")
        }

        val withoutScheme = text.substringAfter("://", text)
        val host = withoutScheme.substringBefore('/').substringBefore('?')
            .substringAfter('@').substringBefore(':').lowercase()
        val path = withoutScheme.substringAfter('/', "")
            .substringBefore('?').substringBefore('#')
        val segments = path.split('/').filter { it.isNotEmpty() }

        // Direct stream URL (extension in the path, query may follow).
        val lowerPath = path.lowercase()
        if (lowerPath.endsWith(".flv") || lowerPath.endsWith(".m3u8")) {
            return Result.Stream(
                if ("://" in text) text else "https://$text")
        }

        // Share short links first: v.douyin.com suffix-matches the
        // douyin.com apex entry and would otherwise open a room
        // named by the short code.
        if (host in setOf("v.douyin.com", "www.v.douyin.com",
                "v.kuaishou.com", "www.v.kuaishou.com",
                "b23.tv", "www.b23.tv", "dwz.cn", "t.cn"))
            return Result.Invalid("这是分享短链，里面没有房间号；请在浏览器打开后复制直播间链接再粘贴")
        // Host whitelist: apex suffix matching accepted any
        // subdomain (space./passport.bilibili.com, creator.
        // douyin.com) as a live room. Only live/www/m/apex.
        val allowedHosts = setOf(
            "live.bilibili.com", "www.bilibili.com", "m.bilibili.com",
            "bilibili.com", "www.douyu.com", "m.douyu.com", "douyu.com",
            "www.huya.com", "m.huya.com", "huya.com",
            "live.douyin.com", "www.douyin.com", "m.douyin.com",
            "douyin.com", "live.kuaishou.com", "www.kuaishou.com",
            "m.kuaishou.com", "kuaishou.com")
        if (host !in allowedHosts)
            return Result.Invalid("暂不支持这个链接，请输入五站直播间链接或房间号")
        for ((hostSuffix, site, segmentIndex) in siteHosts) {
            if (host != hostSuffix && !host.endsWith(".$hostSuffix")) continue
            // Mobile/share links wrap the id in a fixed segment
            // (live.bilibili.com/h5/<id>, m.douyu.com/room/<id>,
            // live.kuaishou.com/u/<id>); taking the first segment
            // verbatim opened a room literally called "h5"/"room".
            val wrapper = setOf("blanc", "h5", "room", "u", "live")
            val roomId = when {
                segments.isEmpty() -> null
                // Kuaishou profile links are /profile/<authorId>:
                // the id is the second segment (profile alone was
                // rejected as a section, losing a valid room link).
                site == "快手" && host != "live.kuaishou.com" &&
                    segments.first().lowercase() == "profile" ->
                    segments.getOrNull(1)
                // Case-insensitive: /H5/123 opened a room called H5.
                segments.first().lowercase() in wrapper -> segments.getOrNull(1)
                segmentIndex >= 0 -> segments.getOrNull(segmentIndex)
                else -> segments.firstOrNull()
            }
            // Site home / directory / category pages are not rooms
            // (douyin's official partition route is
            // /categorynew/<type>_<id>: without intercepting it the
            // parser opened a room literally called "categorynew").
            // All-zero ids are missing-field artefacts, not rooms.
            // Bilibili/Douyu/Douyin room ids are numeric: an
            // alphabetic first segment is a site section
            // (anime/topic/abc123), not a room. Huya/Kuaishou
            // aliases are alphanumeric and stay accepted.
            if (roomId.isNullOrEmpty() || !plainId.matches(roomId) ||
                (site in setOf("哔哩哔哩", "斗鱼", "抖音") &&
                    !roomId.all { it.isDigit() }) ||
                !RoomIdPolicy.isUsableRoomId(roomId) ||
                roomId.lowercase() in setOf("directory", "gapi", "category",
                    "categorynew", "all", "video", "user", "note",
                    "blanc", "h5", "room", "u", "live", "search", "index",
                    "profile", "g", "read", "discover", "following",
                    "follow", "fans", "space", "article", "column",
                    "short-video", "photo", "fw", "profile-feed")
            ) {
                return Result.Invalid("这个链接里没有房间号，请打开直播间后复制链接")
            }
            return Result.Room(site, roomId)
        }
        return Result.Invalid("暂不支持这个链接，请输入五站直播间链接或房间号")
    }
}
