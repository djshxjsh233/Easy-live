package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Huya (虎牙) room contract via mp.huya.com profileRoom, ported from pure_live.
 * Stream URLs are assembled exactly like the original project: the
 * server-issued sFlvAntiCode/sHlsAntiCode strings are appended verbatim
 * (they carry ctype/fs/t); the anti-leech signing algorithm
 * (buildAntiCode) itself is not replicated.
 *
 * FLV lines come first, HLS after: on a real device the bare multiLine
 * HLS playlist only holds ~3 segments (~9s window) and playback died
 * after ~8s when the playlist failed to roll over, while the original
 * project's FLV-first lines play continuously.
 */
object HuyaStreamUrls {
    data class BaseStream(
        val flvUrl: String,
        val hlsUrl: String,
        val streamName: String,
        val flvAntiCode: String,
        val hlsAntiCode: String,
    )

    private fun https(url: String) = url.trim().replaceFirst("http://", "https://")

    private fun assemble(base: String, streamName: String, ext: String, antiCode: String): String? {
        val b = https(base).trimEnd('/')
        val name = streamName.trim()
        if (!b.startsWith("http") || name.isEmpty()) return null
        val anti = antiCode.trim().trimStart('?')
        val query = when {
            anti.isEmpty() -> "codec=264"
            anti.contains("codec=") -> anti
            else -> "$anti&codec=264"
        }
        return "$b/$name.$ext?$query"
    }

    /**
     * All FLV lines (baseSteamInfoList first, then multiLine fallback),
     * then all HLS lines the same way, de-duplicated.
     */
    fun build(
        base: List<BaseStream>,
        flvMultiLine: List<String>,
        hlsMultiLine: List<String>,
    ): List<String> {
        val flv = base.mapNotNull { assemble(it.flvUrl, it.streamName, "flv", it.flvAntiCode) } +
            flvMultiLine.map { https(it) }.filter { it.startsWith("http") }
        val hls = base.mapNotNull { assemble(it.hlsUrl, it.streamName, "m3u8", it.hlsAntiCode) } +
            hlsMultiLine.map { https(it) }.filter { it.startsWith("http") }
        return (flv + hls).distinct()
    }

    fun isHls(url: String) = url.contains(".m3u")

    /** Working lines first, but never move HLS ahead of FLV. */
    fun orderProbed(urls: List<String>, working: Set<String>): List<String> {
        val flv = urls.filter { !isHls(it) }
        val hls = urls.filter { isHls(it) }
        return flv.filter { it in working } + flv.filter { it !in working } +
            hls.filter { it in working } + hls.filter { it !in working }
    }
}
object Huya {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[A-Za-z0-9_-]{1,32}$").matches(text) && text.any { it.isDigit() }) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("huya.com", "www.huya.com", "m.huya.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }.firstOrNull()
    }

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val roomId = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        val url = "https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=$roomId" +
            "&showSecret=1&_=${System.currentTimeMillis()}"
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Origin", "https://www.huya.com")
            .header("Referer", "https://www.huya.com/").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            val json = JSONObject(body)
            if (json.optInt("status", -1) != 200) throw IllegalStateException("接口返回错误")
            val data = json.optJSONObject("data") ?: throw IllegalStateException("房间不存在")
            val isLive = data.optString("liveStatus").uppercase() == "ON"
            val nick = data.optJSONObject("profileInfo")?.optString("nick").orEmpty()
            val title = data.optJSONObject("liveData")?.optString("introduction").orEmpty()
            val urls = mutableListOf<String>()
            if (isLive) {
                val stream = data.optJSONObject("stream")
                val base = mutableListOf<HuyaStreamUrls.BaseStream>()
                val baseList = stream?.optJSONArray("baseSteamInfoList")
                if (baseList != null) {
                    for (i in 0 until baseList.length()) {
                        val e = baseList.optJSONObject(i) ?: continue
                        base += HuyaStreamUrls.BaseStream(
                            flvUrl = e.optString("sFlvUrl"),
                            hlsUrl = e.optString("sHlsUrl"),
                            streamName = e.optString("sStreamName"),
                            flvAntiCode = e.optString("sFlvAntiCode"),
                            hlsAntiCode = e.optString("sHlsAntiCode"),
                        )
                    }
                }
                fun multiLine(kind: String): List<String> {
                    val lines = stream?.optJSONObject(kind)?.optJSONArray("multiLine")
                        ?: return emptyList()
                    return (0 until lines.length()).mapNotNull {
                        lines.optJSONObject(it)?.optString("url")?.trim()
                            ?.takeIf { u -> u.startsWith("http") }
                    }
                }
                urls += HuyaStreamUrls.build(base, multiLine("flv"), multiLine("hls"))
                if (urls.isEmpty()) throw IllegalStateException("未解析到播放地址")
                // No line probing: opening an FLV line to probe it
                // may consume its one-shot anti-leech token, after
                // which the player reusing the same URL gets cut
                // seconds in (real-device drops persisted after the
                // FLV-first fix). Server order stands; the player's
                // failover + line cycling handles dead lines.
            }
            return LiveRoom(
                site = "虎牙", roomId = roomId,
                nickname = listOf(nick, title).filter { it.isNotEmpty() }.joinToString(" · ")
                    .ifEmpty { roomId },
                isLive = isLive, streamUrl = urls.firstOrNull(),
                headers = mapOf("User-Agent" to UA, "Referer" to "https://www.huya.com/", "Origin" to "https://www.huya.com"),
                streamUrls = urls,
                danmakuId = data.optJSONObject("profileInfo")?.optLong("uid")?.toString().orEmpty(),
            )
        }
    }
}
