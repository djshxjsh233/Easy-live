package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.net.URLEncoder

/**
 * Kuaishou danmaku via the public mobile incremental feed (no signing),
 * ported from pure_live. Polls live/feed with cursor.
 */
class KuaishouDanmaku {
    var onMessage: ((DanmakuMessage) -> Unit)? = null
    var onStatus: ((String) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null
    @Volatile private var stopped = true
    private var cursor = ""
    private var nextId = 0L
    private val seen = mutableSetOf<String>()
    private var lastStatus: String? = null
    private fun status(text: String) {
        // Polling runs every 3s; only surface actual changes so the UI
        // does not recompose on an identical status forever.
        if (text != lastStatus) { lastStatus = text; onStatus?.invoke(text) }
    }

    fun start(liveStreamId: String) {
        stop()
        if (liveStreamId.isBlank()) { status("快手弹幕缺少直播ID"); return }
        stopped = false
        cursor = ""; seen.clear(); lastStatus = null
        status("快手弹幕连接中…")
        task = scheduler.scheduleWithFixedDelay({
            if (!stopped) runCatching { poll(liveStreamId) }
                .onFailure { if (!stopped) status("快手弹幕拉取失败，重试中…") }
        }, 0, 3, TimeUnit.SECONDS)
    }

    fun stop() {
        stopped = true
        task?.cancel(false); task = null
    }

    private fun poll(liveStreamId: String) {
        val urls = listOf(
            "https://livev.m.chenzhongtech.com/wap/live/feed",
            "https://m.gifshow.com/wap/live/feed",
        )
        var lastError: Exception? = null
        for (base in urls) {
            try {
                // Cursor is server-issued and may contain reserved
                // characters; unencoded it would corrupt the query and
                // silently break incremental danmaku polling.
                val url = base + "?liveStreamId=" +
                    URLEncoder.encode(liveStreamId, "UTF-8") +
                    if (cursor.isNotEmpty())
                        "&cursor=" + URLEncoder.encode(cursor, "UTF-8") else ""
                val req = Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 16; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36")
                    .header("Referer", "https://livev.m.chenzhongtech.com/")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string() ?: "{}")
                    val payload = json.optJSONObject("data") ?: json
                    if (payload.optInt("result", -1) != 1) throw IllegalStateException("feed rejected")
                    cursor = payload.optString("cursor", cursor)
                    val feeds = feedsArray(payload)
                    if (feeds != null) {
                        for (i in 0 until feeds.length()) {
                            val feed = feeds.optJSONObject(i) ?: continue
                            if (!feed.optString("type").equals("comment", true)) continue
                            val content = feed.optString("content").trim()
                            if (content.isEmpty()) continue
                            val timestamp = feed.optLong("time", 0L)
                            val author = feed.optJSONObject("author")
                            val userId = author?.optString("userId").orEmpty()
                            val authorName = author?.optString("userName").orEmpty()
                                .ifEmpty { author?.optString("name").orEmpty() }
                                .ifEmpty { "快手用户" }
                            val rawId = feed.optString("id").trim()
                            val id = rawId.ifEmpty { digest(timestamp, userId, content) }
                            // Cap the dedupe set on long watches; the
                            // cursor already prevents replaying old feeds.
                            if (seen.size > 5000) seen.clear()
                            if (!seen.add(id)) continue
                            onMessage?.invoke(DanmakuMessage(
                                id = ++nextId,
                                user = authorName,
                                text = content, colorRgb = 0xFFFFFF,
                            ))
                        }
                    }
                    if (lastStatus != "快手弹幕已连接") Log.i("PureLiveNative", "danmaku_connected site=kuaishou")
                    status("快手弹幕已连接")
                    return
                }
            } catch (e: Exception) { lastError = e }
        }
        throw lastError ?: IllegalStateException("feed failed")
    }

    private fun feedsArray(payload: JSONObject): JSONArray? {
        payload.optJSONArray("liveStreamFeeds")?.let { return it }
        val encoded = payload.optString("liveStreamFeeds").trim()
        if (!encoded.startsWith("[")) return null
        return runCatching { JSONArray(encoded) }.getOrNull()
    }

    private fun digest(timestamp: Long, userId: String, content: String): String {
        val raw = "$timestamp\u0000$userId\u0000$content"
        val bytes = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
