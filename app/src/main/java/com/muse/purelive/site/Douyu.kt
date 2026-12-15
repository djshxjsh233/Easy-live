package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Douyu (斗鱼) room info via the unsigned betard endpoint, ported from pure_live.
 * Play URL endpoint getH5PlayV1 requires request signing, which we do not
 * replicate; room status/title are shown and playback is left unimplemented.
 */
object Douyu {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,11}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("douyu.com", "www.douyu.com", "m.douyu.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }
            .firstOrNull { Regex("^[1-9][0-9]{0,11}$").matches(it) }
    }

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val roomId = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        val req = Request.Builder().url("https://www.douyu.com/betard/$roomId")
            .header("User-Agent", UA).header("Referer", "https://www.douyu.com/$roomId").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            val room = JSONObject(body).optJSONObject("room")
                ?: throw IllegalStateException("房间不存在")
            val isLive = room.optInt("show_status", 0) == 1 && room.optInt("videoLoop", 0) != 1
            val title = room.optString("room_name")
            val nick = room.optString("owner_name")
            return LiveRoom(
                site = "斗鱼", roomId = room.optString("room_id", roomId),
                nickname = listOf(nick, title).filter { it.isNotEmpty() }.joinToString(" · ")
                    .ifEmpty { roomId },
                isLive = isLive, streamUrl = null,
                headers = mapOf("User-Agent" to UA, "Referer" to "https://www.douyu.com/$roomId"),
                streamUrls = emptyList(),
            )
        }
    }
}
