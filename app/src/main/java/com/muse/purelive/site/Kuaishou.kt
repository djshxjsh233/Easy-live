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
 * in the public list therefore report that clearly instead of faking play.
 */
object Kuaishou {
    private const val REFERER = "https://live.kuaishou.com/"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    fun parseAuthorId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[A-Za-z0-9_-]{2,40}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("live.kuaishou.com", "www.kuaishou.com", "kuaishou.com")) return null
        val seg = uri.path.split('/').filter { it.isNotEmpty() }
        return seg.getOrNull(1)?.takeIf { seg.firstOrNull() == "u" }
    }

    fun fetchRoom(raw: String): LiveRoom {
        val authorId = parseAuthorId(raw) ?: throw IllegalArgumentException("快手ID或链接格式不对")
        // Scan the public unsigned home list for this author.
        for (page in 1..3) {
            val req = Request.Builder()
                .url("https://live.kuaishou.com/live_api/home/list?page=$page&size=20")
                .header("User-Agent", UA).header("Referer", REFERER).build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
                resp.body?.string() ?: throw IllegalStateException("空响应")
            }
            val found = findAuthor(JSONObject(body), authorId)
            if (found != null) return found
        }
        throw IllegalStateException(
            "公开列表里没找到该主播（可能未开播）；快手房间页取流需要请求签名，已跳过，暂不能播放"
        )
    }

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
                        // with playUrls (measured 2026-12-17); stream
                        // urls are the only truthful live signal.
                        isLive = urls.isNotEmpty(),
                        streamUrl = urls.firstOrNull(),
                        headers = mapOf("User-Agent" to UA, "Referer" to REFERER),
                        streamUrls = urls, qualities = qualities,
                        danmakuId = RoomIdPolicy.cleanDanmakuId(
                            room.optString("liveStreamId")
                                .ifEmpty { room.optString("id") }),
                    )
                }
            }
        }
        return null
    }

    fun parseQualities(room: JSONObject): List<QualityOption> {
        val byLabel = linkedMapOf<String, MutableList<String>>()
        val playUrls = room.optJSONArray("playUrls") ?: return emptyList()
        for (i in 0 until playUrls.length()) {
            val reps = playUrls.optJSONObject(i)?.optJSONObject("adaptationSet")
                ?.optJSONArray("representation") ?: continue
            for (j in 0 until reps.length()) {
                val rep = reps.optJSONObject(j) ?: continue
                if (rep.optBoolean("hidden", false)) continue
                val url = rep.optString("url").trim()
                if (!url.startsWith("http")) continue
                val label = rep.optString("name").ifEmpty { rep.optString("shortName") }
                    .ifEmpty { "清晰度${rep.optInt("level")}" }
                byLabel.getOrPut(label) { mutableListOf() } += url
            }
        }
        // Highest level first as returned order is ascending quality.
        return byLabel.entries.reversed().map { QualityOption(it.key, it.value.distinct()) }
    }
}
