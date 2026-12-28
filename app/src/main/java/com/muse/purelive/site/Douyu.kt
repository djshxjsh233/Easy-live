package com.muse.purelive.site

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Douyu (斗鱼) room info via the unsigned betard endpoint + play URLs via
 * the signed H5 play API (ported from pure_live's DouyuUtils / DouyuSite).
 *
 * getH5PlayV1 needs a per-request signature: a DID-bound encryption
 * descriptor from /wgapi/livenc/liveweb/websec/getEncryption (`key`,
 * `rand_str`, `enc_time`, `enc_data`) feeds md5 rounds ->
 * `auth = md5(secret + key + roomId + tt)`, sent with `did`, `tt`,
 * `enc_data`, `cdn`, `rate`. Verified live 2026-12-17: unsigned play URL
 * is absent (old code returned none), signed response yields
 * rtmp_url + rtmp_live and the FLV stream opens (video/x-flv).
 */
object Douyu {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    // One browser-like device id for the whole process: Douyu issues the
    // encryption descriptor to a DID and validates the signature against it.
    private val did: String by lazy {
        val rnd = SecureRandom()
        (0 until 32).joinToString("") { "0123456789abcdef"[rnd.nextInt(16)].toString() }
    }

    private val lock = Any()
    @Volatile private var encKey: JSONObject? = null

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun cookieHeader() = "dy_did=$did; acf_did=$did"

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,11}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("douyu.com", "www.douyu.com", "m.douyu.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }
            .firstOrNull { Regex("^[1-9][0-9]{0,11}$").matches(it) }
    }

    private fun isEncryptionUsable(enc: JSONObject, nowSeconds: Long): Boolean {
        val expireAt = enc.optLong("expire_at", 0L)
        val encTime = enc.optInt("enc_time", 0)
        return expireAt > nowSeconds + 30 &&
            encTime in 1..16 &&
            enc.optString("key").isNotEmpty() &&
            enc.optString("rand_str").isNotEmpty() &&
            enc.optString("enc_data").isNotEmpty()
    }

    private fun encryption(roomId: String, force: Boolean = false): JSONObject {
        synchronized(lock) {
            val nowSeconds = System.currentTimeMillis() / 1000
            val cached = encKey
            if (!force && cached != null && isEncryptionUsable(cached, nowSeconds)) return cached
            val req = Request.Builder()
                .url("https://www.douyu.com/wgapi/livenc/liveweb/websec/getEncryption?did=$did")
                .header("User-Agent", UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                .header("Origin", "https://www.douyu.com")
                .header("Referer", "https://www.douyu.com/$roomId")
                .header("Cookie", cookieHeader())
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("斗鱼加密参数 HTTP ${resp.code}")
                val json = JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
                val data = json.optJSONObject("data")
                    ?: throw IllegalStateException("斗鱼加密参数缺失")
                if (!isEncryptionUsable(data, nowSeconds)) {
                    throw IllegalStateException("斗鱼加密参数无效")
                }
                encKey = data
                return data
            }
        }
    }

    private fun buildSignedData(
        enc: JSONObject, roomId: String, timestampSeconds: Long, rate: Int, cdn: String,
    ): String {
        val key = enc.optString("key")
        val randStr = enc.optString("rand_str")
        val encTime = enc.optInt("enc_time")
        val salt = if (enc.optInt("is_special") == 1) "" else "$roomId$timestampSeconds"
        var secret = randStr
        repeat(encTime) { secret = md5("$secret$key") }
        val auth = md5("$secret$key$salt")
        val pairs = listOf(
            "enc_data" to enc.optString("enc_data"),
            "tt" to timestampSeconds.toString(),
            "did" to did,
            "auth" to auth,
            "cdn" to cdn,
            "rate" to rate.toString(),
            "hevc" to "0",
            "fa" to "0",
            "ive" to "0",
            "ver" to "Douyu_new",
            "iar" to "0",
        )
        return pairs.joinToString("&") { (k, v) ->
            "$k=" + URLEncoder.encode(v, "UTF-8")
        }
    }

    private fun requestPlayData(
        roomId: String, rate: Int, cdn: String,
        probeDeadlineMs: Long = 0L,
    ): JSONObject {
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            try {
                val enc = encryption(roomId, force = attempt > 0)
                val ts = System.currentTimeMillis() / 1000
                val body = buildSignedData(enc, roomId, ts, rate, cdn)
                val req = Request.Builder()
                    .url("https://www.douyu.com/lapi/live/getH5PlayV1/$roomId")
                    .header("User-Agent", UA)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                    .header("Origin", "https://www.douyu.com")
                    .header("Referer", "https://www.douyu.com/$roomId")
                    .header("Cookie", cookieHeader())
                    .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                    .build()
                // Probe requests shrink to the remaining budget
                // (two attempts at a flat 20s could run ~40s past
                // the 15s probe deadline behind a playable line).
                val callClient = if (probeDeadlineMs > 0)
                    client.newBuilder().callTimeout(
                        DouyuProbePolicy.remainingMs(
                            probeDeadlineMs, System.currentTimeMillis()),
                        TimeUnit.MILLISECONDS).build()
                else client
                callClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("斗鱼取流 HTTP ${resp.code}")
                    val text = resp.body?.string() ?: throw IllegalStateException("空响应")
                    val json = JSONObject(text)
                    val err = if (json.has("error")) json.optInt("error", -1) else json.optInt("code", -1)
                    if (err != 0) {
                        val msg = json.optString("msg").trim()
                        throw IllegalStateException("斗鱼取流失败($err)${if (msg.isNotEmpty()) ": $msg" else ""}")
                    }
                    return json.optJSONObject("data") ?: throw IllegalStateException("斗鱼取流响应缺少 data")
                }
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw IllegalStateException(lastError?.message ?: "斗鱼取流失败")
    }

    private fun htmlUnescape(s: String): String =
        s.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")

    private fun isPlayableUrl(value: String): Boolean =
        value.startsWith("http://") || value.startsWith("https://") || value.startsWith("rtmp://")

    private fun isDirectMediaUrl(value: String): Boolean =
        isPlayableUrl(value) && (value.contains(".flv") || value.contains(".m3u8"))

    private fun parsePlayUrl(data: JSONObject): String? {
        val live = htmlUnescape(data.optString("rtmp_live").trim())
        if (isPlayableUrl(live)) return patchLease(live)
        val flvDirect = htmlUnescape(data.optString("flv_url").trim())
        if (isDirectMediaUrl(flvDirect)) return patchLease(flvDirect)
        for (baseKey in listOf("rtmp_url", "flv_url")) {
            val base = htmlUnescape(data.optString(baseKey).trim()).trimEnd('/')
            if (base.isEmpty() || live.isEmpty()) continue
            val combined = "$base/${live.trimStart('/')}"
            if (isPlayableUrl(combined)) return patchLease(combined)
        }
        for (key in listOf("player_1", "stream_url", "url")) {
            val v = htmlUnescape(data.optString(key).trim())
            if (isPlayableUrl(v)) return patchLease(v)
        }
        return null
    }

    /** Anonymous/overseas ws CDN lines carry expire=300; expire=0 extends. */
    private fun patchLease(url: String): String =
        if (url.contains("expire=300") && url.contains("fcdn=ws")) "$url&expire=0" else url

    /**
     * Resolve all qualities (multirates) and CDN lines: each line URL is a
     * signed getH5PlayV1 response for (rate, cdn). The first request uses
     * the server default so the room always has a playable URL even if the
     * ladder probes partially fail.
     */
    private fun resolvePlay(roomId: String): Pair<List<String>, List<QualityOption>> {
        val first = requestPlayData(roomId, -1, "")
        val primaryAck = first.optInt("rate", 0)
        // multirates: {name, rate, highBit, bit(kbps)} -- bit is
        // dynamic per room (origin 3088..12680 measured
        // 2026-12-28) and drives the entry cap.
        data class Tier(val rate: Int, val name: String, val bit: Int)
        val multirates = mutableListOf<Tier>()
        first.optJSONArray("multirates")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val rate = m.optInt("rate", -1)
                val name = m.optString("name").trim()
                if (rate >= 0 && name.isNotEmpty() &&
                    multirates.none { it.rate == rate })
                    multirates += Tier(rate, name, m.optInt("bit", 0))
            }
        }
        val cdns = mutableListOf<String>()
        first.optJSONArray("cdnsWithName")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i)?.optString("cdn")?.trim().orEmpty()
                if (c.isNotEmpty() && c !in cdns) cdns += c
            }
        }
        val buckets = LinkedHashMap<Int, MutableList<String>>()
        fun add(data: JSONObject?, fallbackRate: Int) {
            val url = data?.let { parsePlayUrl(it) } ?: return
            val ack = data.optInt("rate", fallbackRate)
            val list = buckets.getOrPut(ack) { mutableListOf() }
            if (url !in list) list += url
        }
        add(first, primaryAck)
        // Probe budget (DouyuProbePolicy): first line already
        // plays; slow extra probes must not hold room open.
        // Parallel probes (v0.10.6): serial per-tier/per-CDN
        // probes were the startup bottleneck (resolve measured
        // 3.0-5.5s while first frame is 0.9-1.6s). All probes
        // share the encryption descriptor and run concurrently
        // under one budget; failures just shrink the menu.
        // CDN failover lines are probed for the entry tier
        // (capped tier when the cap applies, else server
        // default) -- that is the tier that actually plays.
        val probeDeadline = DouyuProbePolicy.deadlineMs(
            System.currentTimeMillis())
        val entryRate = run {
            val probeQualities = multirates.map {
                QualityOption(it.name, listOf("x"), id = "rate:${it.rate}",
                    bitrateKbps = it.bit)
            }
            val capIdx = DouyuQualityPolicy.cappedDefaultIndex(probeQualities)
            if (capIdx >= 0) multirates[capIdx].rate else primaryAck
        }
        val jobs = mutableListOf<Pair<Int, String>>()
        for (tier in multirates) {
            if (tier.rate != primaryAck) jobs += tier.rate to ""
        }
        for (cdn in cdns) jobs += entryRate to cdn
        if (jobs.isNotEmpty()) {
            val pool = Executors.newFixedThreadPool(
                minOf(jobs.size, 8))
            try {
                val futures = jobs.map { (rate, cdn) ->
                    pool.submit(Callable {
                        runCatching {
                            requestPlayData(roomId, rate, cdn, probeDeadline)
                        }.getOrNull()
                    })
                }
                val waitMs = DouyuProbePolicy.remainingMs(
                    probeDeadline, System.currentTimeMillis())
                for ((index, future) in futures.withIndex()) {
                    val data = runCatching {
                        future.get(waitMs, TimeUnit.MILLISECONDS)
                    }.getOrNull() ?: continue
                    add(data, data.optInt("rate", jobs[index].first))
                }
            } finally {
                pool.shutdownNow()
            }
        }
        val names = multirates.associate { it.rate to it.name }
        val bits = multirates.associate { it.rate to it.bit }
        // No codec metadata: play requests send hevc=0, so lines
        // are AVC and never force libmpv; unmarked = user kernel.
        val qualities = mutableListOf<QualityOption>()
        for (tier in multirates) {
            val urls = buckets[tier.rate] ?: continue
            if (urls.isNotEmpty()) qualities += QualityOption(
                tier.name, urls.distinct(), id = "rate:${tier.rate}",
                bitrateKbps = tier.bit)
        }
        for ((rate, urls) in buckets) {
            if (names.containsKey(rate)) continue
            val opt = QualityOption(if (rate == 0) "原画" else "画质$rate",
                urls.distinct(), id = "rate:$rate",
                bitrateKbps = bits[rate] ?: 0)
            // Unknown rate=0 is source quality: front, not tail
            // (position-based preference picked it as "smooth").
            if (rate == 0) qualities.add(0, opt) else qualities += opt
        }
        // Default tier by stable id, not label: same-name tiers
        // at different rates matched the wrong bucket by label.
        val capIdx = DouyuQualityPolicy.cappedDefaultIndex(qualities)
        val defaultUrls = (if (capIdx >= 0) qualities[capIdx].urls else null)
            ?: qualities.firstOrNull {
                it.effectiveId == "rate:$primaryAck" }?.urls
            ?: buckets[primaryAck]
            ?: qualities.firstOrNull()?.urls
            ?: emptyList()
        return defaultUrls to qualities
    }

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val roomId = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        val fetchStartMs = System.currentTimeMillis()
        // Speculative parallel resolve (v0.10.6): betard (~0.6s)
        // and the signed play resolve (~0.7s + probes) used to
        // run serially. Start the resolve on the entered id
        // while betard loads; discard it if the room is offline
        // or betard resolves a different real id (alias rooms),
        // then resolve the real id. Stream URLs are still
        // fetched fresh on every entry -- nothing is cached.
        val speculative = Executors.newSingleThreadExecutor()
        val speculativeFuture = speculative.submit(Callable {
            runCatching { resolvePlay(roomId) }
        })
        try {
        val req = Request.Builder().url("https://www.douyu.com/betard/$roomId")
            .header("User-Agent", UA).header("Referer", "https://www.douyu.com/$roomId").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            // Nonexistent rooms return HTTP 200 HTML, not JSON.
            val room = runCatching { JSONObject(body) }.getOrNull()
                ?.optJSONObject("room")
                ?: throw IllegalStateException("房间不存在")
            val isLive = room.optInt("show_status", 0) == 1 && room.optInt("videoLoop", 0) != 1
            val title = room.optString("room_name")
            val nick = room.optString("owner_name")
            // "0"/"00" is a missing-field artefact, not a room:
            // adopting it made favorites/history write-drop the
            // entry and alias migration move it onto "0".
            val realRoomId = RoomIdPolicy.cleanRoomId(
                room.optString("room_id")).ifEmpty { roomId }
            var urls: List<String> = emptyList()
            var qualities: List<QualityOption> = emptyList()
            if (isLive) {
                val resolved = if (realRoomId == roomId) {
                    speculativeFuture.get(30, TimeUnit.SECONDS)
                        .getOrElse { resolvePlay(realRoomId) }
                } else resolvePlay(realRoomId)
                urls = resolved.first
                qualities = resolved.second
                if (urls.isEmpty()) throw IllegalStateException("未解析到斗鱼播放地址")
            }
            android.util.Log.i("PureLiveNative",
                "douyuFetch room=$realRoomId live=$isLive " +
                    "ms=${System.currentTimeMillis() - fetchStartMs} " +
                    "qualities=${qualities.map { it.label + ':' + it.bitrateKbps }}")
            return LiveRoom(
                site = "斗鱼", roomId = realRoomId,
                nickname = nick.ifEmpty { realRoomId }, title = title,
                cover = room.optString("room_pic").ifEmpty { null },
                avatar = room.optString("owner_avatar").ifEmpty { null }
                    ?: room.optJSONObject("avatar")?.optString("big")?.ifEmpty { null }
                    ?: room.optString("avatar_mid").ifEmpty { null },
                isLive = isLive, streamUrl = urls.firstOrNull(),
                headers = mapOf(
                    "User-Agent" to UA,
                    "Referer" to "https://www.douyu.com/$realRoomId",
                    "Origin" to "https://www.douyu.com",
                ),
                streamUrls = urls,
                qualities = qualities,
                extra = mapOf("isVertical" to room.optInt("isVertical", 0).toString()),
            )
        }
        } finally {
            speculative.shutdownNow()
        }
    }
}