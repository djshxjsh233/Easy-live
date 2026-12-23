package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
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
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        // Total cap per host attempt (see DouyinDanmaku).
        .callTimeout(15, TimeUnit.SECONDS).build()
    // In-flight poll call, cancelled by stop() (see DouyinDanmaku).
    @Volatile private var activeCall: Call? = null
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
    // start() clears from the main thread while a poll may still be
    // adding on the scheduler thread; a plain HashSet could corrupt.
    private val seen: MutableSet<String> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())
    private var lastStatus: String? = null
    private var pollDelayMs = 3_000L
    private var receivedCount = 0
    private var pollCount = 0
    private var failStreak = 0
    private var emptyStreak = 0
    private var hostFlip = false

    private fun status(
        text: String,
        cb: ((String) -> Unit)? = onStatus,
    ) {
        // Polling runs every few seconds; only surface actual changes so the UI
        // does not recompose on an identical status forever.
        if (text != lastStatus) { lastStatus = text; cb?.invoke(text) }
    }

    @Synchronized fun start(liveStreamId: String) {
        stop()
        if (liveStreamId.isBlank()) {
            // Reset dedupe first: the same status in the previous
            // room otherwise swallowed this room's explanation.
            lastStatus = null; status("快手弹幕缺少直播ID"); return
        }
        stopped = false
        val gen = generation
        cursor = ""; seen.clear(); lastStatus = null; pollDelayMs = 3_000L
        receivedCount = 0; pollCount = 0; failStreak = 0
        emptyStreak = 0; hostFlip = false
        // Session callback snapshot (see DouyinDanmaku): emit must
        // not read properties a room switch already rebound.
        val sessionOnMessage = onMessage
        val sessionOnStatus = onStatus
        status("快手弹幕连接中…", sessionOnStatus)
        scheduleNext(liveStreamId, gen, 0L, sessionOnMessage, sessionOnStatus)
    }

    @Synchronized fun stop() {
        stopped = true
        generation++
        task?.cancel(false); task = null
        activeCall?.cancel(); activeCall = null
    }

    private fun scheduleNext(
        liveStreamId: String, gen: Int, delayMs: Long,
        sessionOnMessage: ((DanmakuMessage) -> Unit)?,
        sessionOnStatus: ((String) -> Unit)?,
    ) {
        if (stopped || gen != generation) return
        task = scheduler.schedule({
            if (!stopped && gen == generation) {
                val nextDelay = runCatching {
                    poll(liveStreamId, gen, sessionOnMessage, sessionOnStatus) }
                    .onFailure {
                        if (gen == generation) failStreak++
                        // Failure used to retry at the normal poll
                        // delay on both hosts (~40 req/min when
                        // rejected) with no log at all.
                        Log.w("PureLiveNative",
                            "kuaishou danmaku poll failed streak=$failStreak err=${it.message}")
                        if (!stopped && gen == generation)
                            status("快手弹幕拉取失败，重试中…", sessionOnStatus)
                    }.getOrElse {
                        DanmakuReconnectPolicy.backoffMs(failStreak - 1)
                    }
                scheduleNext(liveStreamId, gen, nextDelay, sessionOnMessage, sessionOnStatus)
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun poll(
        liveStreamId: String, gen: Int,
        sessionOnMessage: ((DanmakuMessage) -> Unit)?,
        sessionOnStatus: ((String) -> Unit)?,
    ): Long {
        // A host returning result==1 with eternally empty feeds
        // never fell through to the second host; rotate after a
        // run of empty polls.
        val urls = if (hostFlip) listOf(
            "https://m.gifshow.com/wap/live/feed",
            "https://livev.m.chenzhongtech.com/wap/live/feed",
        ) else listOf(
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
                val call = client.newCall(req)
                if (gen == generation) activeCall = call
                try {
                    call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val root = KuaishouDanmakuPolicy.parseBody(resp.body.string())
                    val payload = KuaishouDanmakuPolicy.payload(root)
                    if (payload.optInt("result", -1) != 1) throw IllegalStateException("feed rejected")
                    if (stopped || gen != generation) return pollDelayMs
                    cursor = KuaishouDanmakuPolicy.mergeCursor(
                        cursor, payload.optString("cursor"))
                    pollDelayMs = KuaishouDanmakuPolicy.pollDelayMs(payload)
                    val feeds = KuaishouDanmakuPolicy.feedsArray(payload)
                    var comments = 0; var emitted = 0; var deduped = 0
                    if (feeds != null) {
                        for (i in 0 until feeds.length()) {
                            val feed = feeds.optJSONObject(i) ?: continue
                            if (!feed.optString("type").equals("comment", true)) continue
                            comments++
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
                            // Gen check BEFORE touching shared
                            // dedupe state: old-room ids written
                            // after a switch poisoned the new
                            // room's seen set.
                            if (stopped || gen != generation) return pollDelayMs
                            // Cap the dedupe set on long watches; the
                            // cursor already prevents replaying old feeds.
                            if (seen.size > 5000) seen.clear()
                            if (id != null && !seen.add(id)) { deduped++; continue }
                            emitted++; receivedCount++
                            if (receivedCount == 1 || receivedCount % 50 == 0)
                                Log.i("PureLiveNative",
                                    "danmaku_received site=kuaishou count=$receivedCount")
                            sessionOnMessage?.invoke(DanmakuMessage(
                                id = ++nextId,
                                user = authorName,
                                text = content, colorRgb = 0xFFFFFF,
                            ))
                        }
                    }
                    if (stopped || gen != generation) return pollDelayMs
                    failStreak = 0
                    pollCount++
                    if (emitted == 0) {
                        if (++emptyStreak >= 10) { emptyStreak = 0; hostFlip = !hostFlip }
                    } else emptyStreak = 0
                    // "Connected" only meant result==1; log the
                    // actual feed/comment/emitted split so a field
                    // mismatch is distinguishable from a quiet room.
                    // Denser early logging: v0.9.98 logged only
                    // poll 1 (feeds=0) per room, so "both hosts
                    // empty" (source/region) vs "feeds>0, comments
                    // filtered" (field mismatch) was undecidable
                    // and the host rotation at emptyStreak=10 was
                    // invisible.
                    if (pollCount == 1 || pollCount == 5 ||
                        pollCount == 10 || pollCount % 20 == 0 ||
                        emitted > 0)
                        Log.i("PureLiveNative",
                            "kuaishou danmaku poll host=${base.substringAfter("://").substringBefore("/")} " +
                                "feeds=${feeds?.length() ?: -1} comments=$comments " +
                                "emitted=$emitted deduped=$deduped cursorLen=${cursor.length} " +
                                "nextDelay=$pollDelayMs pollCount=$pollCount " +
                                "emptyStreak=$emptyStreak hostFlip=$hostFlip")
                    if (lastStatus != "快手弹幕已连接") Log.i("PureLiveNative", "danmaku_connected site=kuaishou")
                    status("快手弹幕已连接", sessionOnStatus)
                    return pollDelayMs
                    }
                } finally {
                    if (activeCall === call) activeCall = null
                }
            } catch (e: Exception) {
                // stop()/room switch cancelled this call: trying
                // the second host would re-fire the old room's
                // poll after the switch.
                if (stopped || gen != generation) throw e
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("feed failed")
    }

}
