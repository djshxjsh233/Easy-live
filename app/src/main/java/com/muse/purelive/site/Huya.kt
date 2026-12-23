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
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Huya (虎牙) viewer identity for the web anti-leech signature.
 *
 * The play URLs Huya returns from profileRoom carry an unsigned AntiCode
 * template (`fm` base64 of a `$0_$1_$2_$3` template). `wsSecret` in that
 * template is bound to a viewer uid and the issue instant: replaying the
 * server-issued string verbatim (what this app did before) gets the CDN to
 * close the FLV connection after ~1-5 seconds (verified 2026-12-17: raw
 * token play lasted 1.2s, signed token lasted 124.5s). The official web
 * player asks anonymousLogin for a viewer uid and signs every line per
 * open, exactly like pure_live's buildAntiCode.
 */
object HuyaViewer {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/90.0.4430.91 Mobile Safari/537.36 Edg/117.0.0.0"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS).build()

    @Volatile private var officialUid: Long = 0L
    @Volatile private var officialUidAtMs: Long = 0L
    @Volatile private var fallbackUid: Long = 0L
    @Volatile private var lastAttemptAt: Long = 0L

    /** Anonymous viewer uid used by Huya's current web signature. */
    fun uid(): Long {
        // 6h TTL: a risk-controlled uid cached forever never
        // re-logged in within the process.
        if (officialUid > 0 &&
            System.currentTimeMillis() - officialUidAtMs < 6 * 3600_000L)
            return officialUid
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (officialUid > 0 && now - officialUidAtMs < 6 * 3600_000L)
                return officialUid
            // A failed anonymousLogin must not hammer the endpoint on every
            // line; retry after 60s with the stable fallback uid in between.
            // Negative cache even when an expired official uid is
            // being served: otherwise every open retried a failing
            // anonymousLogin inside the lock.
            if (now - lastAttemptAt < 60_000 && lastAttemptAt > 0) {
                if (officialUid > 0) return officialUid
                if (fallbackUid > 0) return fallbackUid
            }
            lastAttemptAt = now
            val fetched = runCatching { anonymousLogin() }.getOrNull()
            if (fetched != null && fetched > 0) {
                officialUid = fetched; officialUidAtMs = now
                return fetched
            }
            // Expired uid + failed re-login: keep serving the old
            // uid rather than dropping to the random fallback.
            if (officialUid > 0) return officialUid
            if (fallbackUid == 0L) {
                val random = SecureRandom()
                fallbackUid = 1400000000000L +
                    random.nextInt(1000000) * 100000L + random.nextInt(100000)
            }
            return fallbackUid
        }
    }

    private fun anonymousLogin(): Long {
        val body = """{"appId":5002,"byPass":3,"context":"","version":"2.4","data":{}}"""
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("https://udblgn.huya.com/web/anonymousLogin")
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .header("Origin", "https://www.huya.com")
            .header("Referer", "https://www.huya.com/")
            .post(body).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("anonymousLogin HTTP ${resp.code}")
            val json = JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
            val uid = json.optJSONObject("data")?.optString("uid")?.toLongOrNull() ?: 0L
            if (uid <= 0) throw IllegalStateException("anonymousLogin 无 uid")
            return uid
        }
    }
}

/**
 * Huya (虎牙) room contract via mp.huya.com profileRoom, ported from pure_live.
 *
 * Stream URLs are signed per open with the web AntiCode algorithm
 * (HuyaViewer uid + server-issued fm/wsTime template): an unsigned token
 * only holds for a few seconds. Even signed, the CDN closes a connection
 * ~125s after the signature was issued (seqid = viewerUid + issueMillis),
 * so [signedAtMs] lets the player refresh URLs at ~100s before the cut.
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
        // Official iWebPriorityRate: higher is preferred, -1 means the
        // official player drops the line (verified 2026-12-21).
        val webPriorityRate: Int = 0,
        val flvSuffix: String = "flv",
        val hlsSuffix: String = "m3u8",
    )

    private fun https(url: String) = url.trim().replaceFirst("http://", "https://")

    fun rotateViewerUid32(value: Long): Long {
        val low = value and 0xffffffffL
        val high = value and 0xffffffffL.inv()
        val rotatedLow = ((low shl 8) or (low ushr 24)) and 0xffffffffL
        return high or rotatedLow
    }

    fun unrotateViewerUid32(value: Long): Long {
        val low = value and 0xffffffffL
        val high = value and 0xffffffffL.inv()
        val originalLow = ((low ushr 8) or (low shl 24)) and 0xffffffffL
        return high or originalLow
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Percent-decode `%XX` only; a literal '+' stays '+' (base64 fm). */
    private fun percentDecode(raw: String): String {
        if (!raw.contains('%')) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3)
                val v = hex.toIntOrNull(16)
                if (v != null) {
                    out.append(v.toChar())
                    i += 3
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun percentEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun parseQuery(query: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val sep = part.indexOf('=')
            val key = if (sep < 0) part else part.substring(0, sep)
            val value = if (sep < 0) "" else percentDecode(part.substring(sep + 1))
            map[key] = value
        }
        return map
    }

    /**
     * Build the per-open AntiCode from the room snapshot's template:
     * seqid = uid + nowMillis; secretHash = md5("seqid|ctype|t"); the
     * decoded `fm` template's $0..$3 become (rotated uid, stream name,
     * secretHash, wsTime) and wsSecret = md5(template). fm is signing
     * material only and is not emitted in the CDN URL.
     */
    fun buildAntiCode(
        stream: String,
        viewerUid: Long,
        antiCode: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val original = parseQuery(antiCode.trim().trimStart('?'))
        val encodedFm = original["fm"]?.trim().orEmpty()
        if (encodedFm.isEmpty()) return antiCode

        val ctype = original["ctype"]?.trim()?.takeIf { it.isNotEmpty() } ?: "tars_mp"
        val platformId = original["t"]?.trim()?.takeIf { it.isNotEmpty() } ?: "102"
        val isWap = platformId == "103"
        val uid = if (viewerUid > 0) viewerUid else 1400000000000L

        val wsTimeRaw = original["wsTime"]?.trim().orEmpty()
        val wsTimeSeconds = wsTimeRaw.toLongOrNull(16)
            ?: throw IllegalArgumentException("Huya AntiCode has no valid wsTime")
        if (nowMs / 1000 > wsTimeSeconds + 300) {
            throw IllegalStateException("Huya AntiCode lease expired")
        }
        val wsTime = wsTimeRaw.lowercase()
        val seqId = uid + nowMs
        val secretHash = md5("$seqId|$ctype|$platformId")

        val convertUid = rotateViewerUid32(uid)
        val calcUid = if (isWap) uid else convertUid

        val fmPadded = encodedFm + "=".repeat((4 - encodedFm.length % 4) % 4)
        val template = String(Base64.getDecoder().decode(fmPadded), Charsets.UTF_8)
        if (!listOf("\$0", "\$1", "\$2", "\$3").all { template.contains(it) }) {
            throw IllegalArgumentException("Huya AntiCode fm template is incomplete")
        }
        val secretStr = template
            .replaceFirst("\$0", calcUid.toString())
            .replaceFirst("\$1", stream)
            .replaceFirst("\$2", secretHash)
            .replaceFirst("\$3", wsTime)
        val wsSecret = md5(secretStr)

        val random = SecureRandom()
        val ct = ((wsTimeSeconds + random.nextDouble()) * 1000).toLong()
        val uuid = ((((ct % 1e10) + random.nextDouble()) * 1e3) % 4294967295.0).toLong().toString()

        val out = LinkedHashMap<String, String>()
        for ((k, v) in original) {
            if (k in setOf("wsSecret", "seqid", "u", "uid", "uuid", "fm")) continue
            out[k] = v
        }
        out["wsSecret"] = wsSecret
        out["wsTime"] = wsTime
        out["seqid"] = seqId.toString()
        out["ctype"] = ctype
        out["ver"] = "1"
        out["fs"] = original["fs"] ?: "bgct"
        out["t"] = platformId
        if (isWap) {
            out["uid"] = uid.toString()
            out["uuid"] = uuid
        } else {
            out["u"] = convertUid.toString()
        }
        return out.entries.joinToString("&") { (k, v) -> "$k=${percentEncode(v)}" }
    }

    // Force AVC: a server template carrying codec=265 must not
    // leak through (that line would be HEVC with no metadata and
    // black-screen in Media3); rewrite any existing value.
    private fun withCodec(anti: String): String = when {
        anti.isEmpty() -> "codec=264"
        anti.contains("codec=") ->
            anti.replace(Regex("codec=[^&]*"), "codec=264")
        else -> "$anti&codec=264"
    }

    private fun signOrFallback(
        streamName: String, antiCode: String, viewerUid: Long, nowMs: Long,
    ): String {
        val raw = antiCode.trim().trimStart('?')
        if (!raw.contains("fm=")) return raw
        // A malformed/expired template keeps the old verbatim behaviour
        // instead of dropping the line.
        return runCatching { buildAntiCode(streamName, viewerUid, raw, nowMs) }
            .getOrElse { raw }
    }

    private fun assemble(
        base: String, streamName: String, ext: String, antiCode: String,
        viewerUid: Long = 0L, nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val b = https(base).trimEnd('/')
        val name = streamName.trim()
        if (!b.startsWith("http") || name.isEmpty()) return null
        val anti = signOrFallback(name, antiCode, viewerUid, nowMs)
        return "$b/$name.$ext?${withCodec(anti)}"
    }

    /** Sign a complete server-issued line URL (multiLine carries raw fm too). */
    private fun signCompleteUrl(url: String, viewerUid: Long, nowMs: Long): String {
        val u = https(url)
        val uri = runCatching { URI(u) }.getOrNull() ?: return u
        val host = uri.host ?: return u
        if (host != "huya.com" && !host.endsWith(".huya.com")) return u
        val path = uri.path ?: return u
        val query = uri.rawQuery
            ?: return "$u?codec=264"
        // Unsigned complete line: still force AVC like signed ones.
        if (!query.contains("fm="))
            return "https://${uri.authority}$path?${withCodec(query)}" 
        val name = path.substringAfterLast('/').substringBeforeLast('.')
        if (name.isEmpty()) return u
        val signed = runCatching { buildAntiCode(name, viewerUid, query, nowMs) }
            .getOrElse { return u }
        return "https://${uri.authority}$path?${withCodec(signed)}"
    }

    /**
     * All FLV lines (baseSteamInfoList first, then multiLine fallback),
     * then all HLS lines the same way, de-duplicated. Every line with an
     * `fm` template is signed for the current open.
     */
    fun build(
        base: List<BaseStream>,
        flvMultiLine: List<String>,
        hlsMultiLine: List<String>,
        viewerUid: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): List<String> {
        val usable = base.filter { it.webPriorityRate >= 0 }.ifEmpty { base }
            .sortedByDescending { it.webPriorityRate }
        val flv = usable.mapNotNull {
            assemble(it.flvUrl, it.streamName, it.flvSuffix.ifEmpty { "flv" }, it.flvAntiCode, viewerUid, nowMs)
        } + flvMultiLine.map { signCompleteUrl(it, viewerUid, nowMs) }.filter { it.startsWith("http") }
        val hls = usable.mapNotNull {
            assemble(it.hlsUrl, it.streamName, it.hlsSuffix.ifEmpty { "m3u8" }, it.hlsAntiCode, viewerUid, nowMs)
        } + hlsMultiLine.map { signCompleteUrl(it, viewerUid, nowMs) }.filter { it.startsWith("http") }
        return (flv + hls).distinct()
    }

    fun isHls(url: String) = url.contains(".m3u")

    /**
     * Replace the CDN `ratio` (transcode bitrate) in an already-signed
     * AntiCode query. Huya's web player removes this parameter for source
     * quality (`bitRate = 0`); the signature itself does not bind ratio.
     */
    fun replaceRatio(url: String, bitRate: Int): String {
        val u = https(url)
        val uri = runCatching { URI(u) }.getOrNull() ?: return u
        val host = uri.host ?: return u
        val rawQuery = uri.rawQuery ?: return u
        val query = parseQuery(rawQuery)
        if (bitRate > 0) query["ratio"] = bitRate.toString() else query.remove("ratio")
        val rebuilt = query.entries.joinToString("&") { (k, v) -> "$k=${percentEncode(v)}" }
        return "https://${uri.authority}${uri.path}?$rebuilt"
    }

    /**
     * Issue instant encoded in a signed Huya URL (`seqid = uid + issueMs`).
     * The CDN closes a signed transport ~125s after this point even though
     * wsTime is still valid; null for unsigned / non-Huya URLs.
     */
    fun signedAtMs(url: String): Long? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "huya.com" && !host.endsWith(".huya.com")) return null
        val path = uri.path?.lowercase() ?: return null
        if (!path.endsWith(".flv") && !path.endsWith(".m3u8")) return null
        val q = parseQuery(uri.rawQuery ?: return null)
        val seq = q["seqid"]?.toLongOrNull() ?: return null
        val t = q["t"] ?: "100"
        val uid = if (t == "103") q["uid"]?.toLongOrNull()
        else q["u"]?.toLongOrNull()?.let { unrotateViewerUid32(it) }
        if (uid == null || uid <= 0 || seq <= uid) return null
        val issued = seq - uid
        val now = System.currentTimeMillis()
        if (issued < now - 24 * 3600_000L || issued > now + 3600_000L) return null
        return issued
    }

    /** Working lines first, but never move HLS ahead of FLV. */
    fun orderProbed(urls: List<String>, working: Set<String>): List<String> {
        val flv = urls.filter { !isHls(it) }
        val hls = urls.filter { isHls(it) }
        return flv.filter { it in working } + flv.filter { it !in working } +
            hls.filter { it in working } + hls.filter { it !in working }
    }
}

/**
 * Huya quality ladder from `liveData.bitRateInfo` (a JSON-encoded array on
 * the current web endpoint) or `stream.flv.rateArray` as the legacy
 * fallback. Each quality receives the same signed CDN lines with its
 * `ratio` query applied; source quality (`bitRate = 0`) removes ratio.
 */
object HuyaQualities {
    private data class Rate(val name: String, val bitRate: Int)

    fun fromUrls(urls: List<String>, liveData: JSONObject?, stream: JSONObject?): List<QualityOption> {
        val rates = parseRates(liveData, stream).ifEmpty { listOf(Rate("原画", 0)) }
        return rates.sortedWith(
            compareByDescending<Rate> { if (it.bitRate == 0) Int.MAX_VALUE else it.bitRate },
        ).map { rate ->
            // No codec metadata: every signed line requests
            // codec=264 (HuyaStreamUrls.withCodec), so FLV here is
            // AVC and never forces libmpv; unmarked = user kernel.
            QualityOption(
                label = rate.name.ifEmpty { if (rate.bitRate == 0) "原画" else "画质 ${rate.bitRate}" },
                urls = urls.map { HuyaStreamUrls.replaceRatio(it, rate.bitRate) }.distinct(),
                id = "bitrate:${rate.bitRate}",
            )
        }
    }

    private fun parseRates(liveData: JSONObject?, stream: JSONObject?): List<Rate> {
        val encoded = liveData?.optString("bitRateInfo").orEmpty().trim()
        val raw: JSONArray? =
            (if (encoded.startsWith("[")) runCatching { JSONArray(encoded) }.getOrNull() else null)
                ?: stream?.optJSONObject("flv")?.optJSONArray("rateArray")
        if (raw == null) return emptyList()
        val seen = mutableSetOf<Int>()
        val out = mutableListOf<Rate>()
        for (i in 0 until raw.length()) {
            val item = raw.optJSONObject(i) ?: continue
            val name = item.optString("sDisplayName").ifEmpty { item.optString("name") }.trim()
            val bitRate = item.optInt("iBitRate", item.optInt("bitRate", -1))
            if (name.isEmpty() || bitRate < 0 || !seen.add(bitRate)) continue
            out += Rate(name, bitRate)
        }
        return out
    }
}

object Huya {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        // Pure-alpha aliases (e.g. "lol") are valid huya rooms;
        // requiring a digit rejected those rooms outright.
        if (Regex("^[A-Za-z0-9_-]{1,32}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("huya.com", "www.huya.com", "m.huya.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }.firstOrNull()
    }

    /** Alias rooms (huya.com/baozha): profileRoom only accepts the
     * numeric id, so resolve via the room page's TT_PROFILE_INFO. */
    private fun resolveAlias(alias: String): String? {
        val req = Request.Builder().url("https://www.huya.com/$alias")
            .header("User-Agent", UA).header("Referer", "https://www.huya.com/").build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                val html = resp.body?.string().orEmpty()
                Regex(""""profileRoom"\s*:\s*"?(\d+)""").find(html)?.groupValues?.get(1)
            }
        }.getOrNull()
    }

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val parsed = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        val roomId = if (parsed.all { it.isDigit() }) parsed
            else resolveAlias(parsed) ?: throw IllegalStateException("该主播不存在！")
        val url = "https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=$roomId" +
            "&showSecret=1&_=${System.currentTimeMillis()}"
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Origin", "https://www.huya.com")
            .header("Referer", "https://www.huya.com/").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            val json = JSONObject(body)
            if (json.optInt("status", -1) != 200) throw IllegalStateException(json.optString("message").ifEmpty { "接口返回错误" })
            val data = json.optJSONObject("data") ?: throw IllegalStateException("房间不存在")
            val isLive = data.optString("liveStatus").uppercase() == "ON"
            val nick = data.optJSONObject("profileInfo")?.optString("nick").orEmpty()
            val liveData = data.optJSONObject("liveData")
            val title = liveData?.optString("introduction").orEmpty()
            val urls = mutableListOf<String>()
            var qualities: List<QualityOption> = emptyList()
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
                            flvAntiCode = e.optString("sFlvAntiCode")
                                .ifEmpty { e.optString("newCFlvAntiCode") },
                            hlsAntiCode = e.optString("sHlsAntiCode"),
                            webPriorityRate = e.optInt("iWebPriorityRate", 0),
                            flvSuffix = e.optString("sFlvUrlSuffix").ifEmpty { "flv" },
                            hlsSuffix = e.optString("sHlsUrlSuffix").ifEmpty { "m3u8" },
                        )
                    }
                }
                fun multiLine(kind: String): List<String> {
                    val lines = stream?.optJSONObject(kind)?.optJSONArray("multiLine")
                        ?: return emptyList()
                    val items = (0 until lines.length()).mapNotNull { lines.optJSONObject(it) }
                    val usable = items.filter { it.optInt("webPriorityRate", 0) >= 0 }
                        .ifEmpty { items }.sortedByDescending { it.optInt("webPriorityRate", 0) }
                    return usable.mapNotNull {
                        it.optString("url").trim().takeIf { u -> u.startsWith("http") }
                    }
                }
                // Sign every line with the anonymous viewer uid: an
                // unsigned template is cut by the CDN after ~1-5s.
                val viewerUid = HuyaViewer.uid()
                urls += HuyaStreamUrls.build(base, multiLine("flv"), multiLine("hls"), viewerUid)
                qualities = HuyaQualities.fromUrls(urls, liveData, stream)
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
                nickname = nick.ifEmpty { roomId }, title = title,
                cover = liveData?.optString("screenshot")
                    ?.replace("http://", "https://")?.ifEmpty { null },
                avatar = data.optJSONObject("profileInfo")
                    ?.optString("avatar180")
                    ?.replace("http://", "https://")?.ifEmpty { null },
                isLive = isLive, streamUrl = urls.firstOrNull(),
                headers = mapOf("User-Agent" to UA, "Referer" to "https://www.huya.com/", "Origin" to "https://www.huya.com"),
                streamUrls = urls,
                qualities = qualities,
                // uid 0/absent must stay empty: "0" would start danmaku
                // for a nonexistent anchor instead of reporting it missing.
                danmakuId = data.optJSONObject("profileInfo")?.optLong("uid")
                    ?.takeIf { it > 0 }?.toString().orEmpty(),
            )
        }
    }
}
