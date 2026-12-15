package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Huya (虎牙) room contract via mp.huya.com profileRoom, ported from pure_live.
 * Uses only the server-issued multiLine stream URLs as returned; the anti-leech
 * signing algorithm (buildAntiCode) is not replicated.
 */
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

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()

    /** True if the line actually serves media right now. */
    private fun probeLine(url: String): Boolean = runCatching {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", "https://www.huya.com/")
            .header("Origin", "https://www.huya.com")
            .header("Range", "bytes=0-8191").build()
        probeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use false
            val body = resp.body?.bytes() ?: return@use false
            if (url.contains(".m3u8")) {
                val text = String(body, Charsets.UTF_8)
                if (!text.contains("#EXTM3U")) return@use false
                val seg = text.lineSequence().map { it.trim() }
                    .lastOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@use false
                val segUrl = if (seg.startsWith("http")) seg
                    else url.substringBeforeLast('/') + "/" + seg
                val segReq = Request.Builder().url(segUrl)
                    .header("User-Agent", UA).header("Referer", "https://www.huya.com/")
                    .header("Origin", "https://www.huya.com")
                    .header("Range", "bytes=0-1023").build()
                probeClient.newCall(segReq).execute().use { it.isSuccessful }
            } else {
                body.size > 4 && String(body.copyOfRange(0, 3), Charsets.US_ASCII) == "FLV"
            }
        }
    }.getOrDefault(false)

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
            // HLS first: server-issued FLV lines get cut by the CDN after a
            // few seconds without anti-code params (verified 2026-12-15:
            // FLV closed at 3.3s), HLS playlists/segments stay alive.
            val urls = mutableListOf<String>()
            if (isLive) {
                val stream = data.optJSONObject("stream")
                for (kind in listOf("hls", "flv")) {
                    val lines = stream?.optJSONObject(kind)?.optJSONArray("multiLine") ?: continue
                    for (i in 0 until lines.length()) {
                        val u = lines.optJSONObject(i)?.optString("url").orEmpty().trim()
                        if (u.startsWith("http") && u !in urls) urls += u.replace("http://", "https://")
                    }
                }
                if (urls.isEmpty()) throw IllegalStateException("未解析到播放地址")
                // Huya CDN lines are flaky per-line (verified 2026-12-15,
                // 6 rooms: many lines 403/404 while siblings work).
                // Probe each line and put working ones first so playback
                // starts on a live line instead of failing over slowly.
                // Parallel probe: sequential probing of flaky lines can
                // take >20s and looks like a hang / black screen.
                val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
                val probed = try {
                    urls.map { u -> u to pool.submit<Boolean> { probeLine(u) } }
                        .map { (u, fut) -> u to runCatching { fut.get(6, TimeUnit.SECONDS) }.getOrDefault(false) }
                } finally { pool.shutdownNow() }
                val ordered = probed.filter { it.second }.map { it.first } +
                    probed.filter { !it.second }.map { it.first }
                urls.clear(); urls.addAll(ordered)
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
