package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Zhanqi (战旗) room info via the unsigned static API, ported from pure_live.
 * Media URLs require the H5 signer, which we do not replicate; room
 * status/title are shown and playback is left unimplemented.
 */
object Zhanqi {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val codeRegex = Regex("^[A-Za-z0-9_-]{1,64}$")

    fun parseCode(raw: String): String? {
        val text = raw.trim()
        if (codeRegex.matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("zhanqi.tv", "www.zhanqi.tv", "m.zhanqi.tv")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }
            .firstOrNull { codeRegex.matches(it) }
    }

    fun fetchRoom(rawCode: String): LiveRoom {
        val code = parseCode(rawCode) ?: throw IllegalArgumentException("房间号格式不对")
        val req = Request.Builder()
            .url("https://www.zhanqi.tv/api/static/v2.1/room/domain/$code.json")
            .header("User-Agent", UA).header("Referer", "https://www.zhanqi.tv/").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            val json = JSONObject(body)
            if (json.optInt("code", -1) != 0) throw IllegalStateException("房间不存在")
            val data = json.getJSONObject("data")
            val isLive = data.optString("status") == "4"
            val nick = data.optString("nickname")
            val title = data.optString("title")
            return LiveRoom(
                site = "战旗", roomId = data.optString("id", code),
                nickname = listOf(nick, title).filter { it.isNotEmpty() }.joinToString(" · ")
                    .ifEmpty { code },
                isLive = isLive, streamUrl = null,
                headers = mapOf("User-Agent" to UA, "Referer" to "https://www.zhanqi.tv/$code"),
                streamUrls = emptyList(),
            )
        }
    }
}
