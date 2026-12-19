package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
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
    // Session guard like the WebSocket engines: an in-flight poll for
    // the previous room must not emit its messages, move the new
    // room's cursor, or overwrite its status after a room switch
    // (stopped flips true->false again on the new start, so the
    // boolean alone cannot tell the sessions apart).
    @Volatile private var generation = 0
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
        if (liveStreamId.isBlank()) {
            // Reset dedupe first: the same status in the previous
            // room otherwise swallowed this room's explanation.
            lastStatus = null; status("快手弹幕缺少直播ID"); return
        }
        stopped = false
        val gen = generation
        cursor = ""; seen.clear(); lastStatus = null
        status("快手弹幕连接中…")
        task = scheduler.scheduleWithFixedDelay({
            if (!stopped && gen == generation) runCatching { poll(liveStreamId, gen) }
                .onFailure {
                    if (!stopped && gen == generation)
                        status("快手弹幕拉取失败，重试中…")
                }
        }, 0, 3, TimeUnit.SECONDS)
    }

    fun stop() {
        stopped = true
        generation++
        task?.cancel(false); task = null
    }

    private fun poll(liveStreamId: String, gen: Int) {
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
                    if (stopped || gen != generation) return
                    cursor = KuaishouDanmakuPolicy.mergeCursor(
                        cursor, payload.optString("cursor"))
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
                            // Dedupe on the RAW author name: feeding
                            // the display fallback defeated the
                            // policy's empty-author no-dedupe rule
                            // and ate identical anonymous messages.
                            val rawAuthorName = author?.optString("userName").orEmpty()
                                .ifEmpty { author?.optString("name").orEmpty() }
                            val authorName = rawAuthorName.ifEmpty { "快手用户" }
                            val id = KuaishouDanmakuPolicy.dedupeKey(
                                feed.optString("id"), timestamp, userId,
                                rawAuthorName, content)
                            // Cap the dedupe set on long watches; the
                            // cursor already prevents replaying old feeds.
                            if (seen.size > 5000) seen.clear()
                            if (id != null && !seen.add(id)) continue
                            if (stopped || gen != generation) return
                            onMessage?.invoke(DanmakuMessage(
                                id = ++nextId,
                                user = authorName,
                                text = content, colorRgb = 0xFFFFFF,
                            ))
                        }
                    }
                    if (stopped || gen != generation) return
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

}
