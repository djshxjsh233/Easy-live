package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class QualityOption(val label: String, val urls: List<String>)

data class LiveRoom(
    val site: String,
    val roomId: String,
    val nickname: String,
    val isLive: Boolean,
    val streamUrl: String?,
    val headers: Map<String, String>,
    val streamUrls: List<String> = listOfNotNull(streamUrl),
    val qualities: List<QualityOption> = emptyList(),
    val danmakuId: String = "",
)

/** Lang Live (浪Live) public web room contract, ported from pure_live. No signing required. */
object LangLive {
    private const val ORIGIN = "https://www.lang.live"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,11}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("lang.live", "www.lang.live")) return null
        val seg = uri.path.split('/').filter { it.isNotEmpty() }
        if (seg.size != 2 || seg[0].lowercase() !in setOf("main", "room")) return null
        return seg[1].takeIf { Regex("^[1-9][0-9]{0,11}$").matches(it) }
    }

    fun mediaHeaders(roomId: String) = mapOf(
        "User-Agent" to UA, "Origin" to ORIGIN, "Referer" to "$ORIGIN/main/$roomId",
    )

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val roomId = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        val req = Request.Builder()
            .url("https://api.lang.live/langweb/v1/room/liveinfo?room_id=$roomId")
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/main/$roomId")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            val json = JSONObject(body)
            if (json.optInt("ret_code", -1) != 0) throw IllegalStateException("接口返回错误")
            val info = json.getJSONObject("data").getJSONObject("live_info")
            val isLive = info.optInt("live_status", 0) == 1
            val flv = info.optString("liveurl").takeIf { it.endsWith(".flv") }
            val hls = info.optString("liveurl_hls").takeIf { it.endsWith(".m3u8") }
            return LiveRoom(
                site = "浪Live", roomId = roomId,
                nickname = info.optString("nickname", roomId),
                isLive = isLive,
                streamUrl = if (isLive) (flv ?: hls) else null,
                headers = mediaHeaders(roomId),
            )
        }
    }
}
