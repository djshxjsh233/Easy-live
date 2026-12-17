package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Douyin (抖音) room via the public live page HTML render data, ported from
 * pure_live's HTML path. The web/enter API requires a_bogus request signing,
 * which we do not replicate; the page itself embeds stream_url unsigned.
 */
object Douyin {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    fun parseWebRid(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,19}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("live.douyin.com", "www.douyin.com", "v.douyin.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }
            .firstOrNull { Regex("^[1-9][0-9]{0,19}$").matches(it) }
    }

    private fun cookieFor(webRid: String): String {
        val req = Request.Builder().url("https://live.douyin.com/$webRid")
            .header("User-Agent", UA).head().build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                resp.headers("set-cookie")
                    .map { it.substringBefore(';') }
                    .filter { it.startsWith("ttwid=") || it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
                    .joinToString("; ")
            }
        }.getOrDefault("")
    }

    private fun anonymousUserUniqueId(): String {
        val random = SecureRandom()
        val first = '7' + (3 + random.nextInt(7)).toString()
        val tail = (0 until 17).joinToString("") { random.nextInt(10).toString() }
        return first + tail
    }

    fun fetchRoom(rawWebRid: String): LiveRoom {
        val webRid = parseWebRid(rawWebRid) ?: throw IllegalArgumentException("房间号格式不对")
        val cookie = cookieFor(webRid)
        val builder = Request.Builder().url("https://live.douyin.com/$webRid")
            .header("User-Agent", UA)
            .header("Referer", "https://live.douyin.com/")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val html = resp.body?.string() ?: throw IllegalStateException("空响应")
            val match = Regex("""\{\\\"state\\\":\{\\\"appStore.*?\]\n""", RegexOption.DOT_MATCHES_ALL)
                .find(html) ?: throw IllegalStateException("页面数据解析失败（可能被风控）")
            val jsonText = match.value.trim()
                .replace("\\\"", "\"").replace("\\\\", "\\").removeSuffix("]\n")
            val state = JSONObject(jsonText).getJSONObject("state")
            val roomInfo = state.getJSONObject("roomStore").getJSONObject("roomInfo")
            val room = roomInfo.getJSONObject("room")
            val isLive = room.optInt("status", 0) == 2
            val owner = room.optJSONObject("owner")
            val anchor = roomInfo.optJSONObject("anchor")
            val nick = (if (isLive) owner?.optString("nickname") else anchor?.optString("nickname"))
                ?.takeIf { it.isNotEmpty() } ?: webRid
            val title = room.optString("title")
            val numericRoomId = room.optString("id_str")
                .ifEmpty { room.optLong("id", 0L).toString() }
            val userUniqueId = state.optJSONObject("userStore")
                ?.optJSONObject("odin")?.optString("user_unique_id").orEmpty()
                .ifEmpty { anonymousUserUniqueId() }
            val urls = mutableListOf<String>()
            val qualities: List<QualityOption>
            if (isLive) {
                val streamUrl = room.optJSONObject("stream_url")
                qualities = DouyinQualityLadder.fromStreamUrl(streamUrl)
                val candidates = DouyinQualityLadder.candidates(streamUrl)
                // HLS first: douyin streams are HEVC; Media3's FLV extractor
                // cannot decode HEVC-in-FLV (black screen with audio,
                // verified 2026-12-15 by probing 6 rooms: all hevc+aac).
                // HEVC in HLS/TS plays via MediaCodec hardware decoding.
                for (key in listOf("hls_pull_url_map", "flv_pull_url")) {
                    val map = streamUrl?.optJSONObject(key) ?: continue
                    val keys = map.keys().asSequence().toList()
                    val ordered = keys.sortedBy { k -> when(k) { "FULL_HD1" -> 0; "HD1" -> 1; "SD2" -> 2; "SD1" -> 3; else -> 4 } }
                    for (k in ordered) {
                        if (!DouyinQualityLadder.sdkKeyAllowed(k, candidates)) continue
                        map.optString(k).takeIf { it.startsWith("http") && it !in urls }?.let(urls::add)
                    }
                }
            } else {
                qualities = emptyList()
            }
            val headers = mutableMapOf(
                "User-Agent" to UA,
                "Referer" to "https://live.douyin.com/$webRid",
            )
            if (cookie.isNotEmpty()) headers["Cookie"] = cookie
            return LiveRoom(
                site = "抖音", roomId = webRid,
                nickname = listOf(nick, title).filter { it.isNotEmpty() }.joinToString(" · "),
                isLive = isLive, streamUrl = urls.firstOrNull(),
                headers = headers,
                streamUrls = urls.distinct(),
                qualities = qualities,
                danmakuId = numericRoomId,
                extra = mapOf(
                    "webRid" to webRid,
                    "userId" to userUniqueId,
                    "cookie" to cookie,
                ),
            )
        }
    }
}
