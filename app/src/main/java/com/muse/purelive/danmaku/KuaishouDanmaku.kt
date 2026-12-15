package com.muse.purelive.danmaku

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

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

    fun start(liveStreamId: String) {
        stop()
        if (liveStreamId.isBlank()) { onStatus?.invoke("快手弹幕缺少直播ID"); return }
        stopped = false
        cursor = ""; seen.clear()
        onStatus?.invoke("快手弹幕连接中…")
        task = scheduler.scheduleWithFixedDelay({
            if (!stopped) runCatching { poll(liveStreamId) }
                .onFailure { if (!stopped) onStatus?.invoke("快手弹幕拉取失败") }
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
                val url = base + "?liveStreamId=" + liveStreamId +
                    if (cursor.isNotEmpty()) "&cursor=" + cursor else ""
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
                    val feeds = payload.optJSONArray("liveStreamFeeds")
                    if (feeds != null) {
                        for (i in 0 until feeds.length()) {
                            val feed = feeds.optJSONObject(i) ?: continue
                            if (!feed.optString("type").equals("comment", true)) continue
                            val content = feed.optString("content").trim()
                            if (content.isEmpty()) continue
                            val id = feed.optString("id")
                            if (id.isNotEmpty() && !seen.add(id)) continue
                            val author = feed.optJSONObject("author")
                            onMessage?.invoke(DanmakuMessage(
                                id = ++nextId,
                                user = author?.optString("name").orEmpty(),
                                text = content, colorRgb = 0xFFFFFF,
                            ))
                        }
                    }
                    onStatus?.invoke("快手弹幕已连接")
                    return
                }
            } catch (e: Exception) { lastError = e }
        }
        throw lastError ?: IllegalStateException("feed failed")
    }
}
