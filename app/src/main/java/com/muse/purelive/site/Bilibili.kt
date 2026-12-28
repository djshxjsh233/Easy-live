package com.muse.purelive.site

import com.muse.purelive.danmaku.DanmakuArgs
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Bilibili Live (哔哩哔哩直播) public web room contract, ported from pure_live.
 * Uses the unsigned getRoomPlayInfo endpoint only; no WBI signing replicated.
 */
object Bilibili {
    private const val REFERER = "https://live.bilibili.com/"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"

    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var buvidCookie: String = ""
    @Volatile private var buvidAttemptAtMs = 0L
    @Volatile private var buvidAtMs: Long = 0L

    fun parseRoomId(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,11}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("live.bilibili.com", "www.bilibili.com", "bilibili.com")) return null
        val seg = uri.path.split('/').filter { it.isNotEmpty() }
        val id = seg.firstOrNull { Regex("^[1-9][0-9]{0,11}$").matches(it) } ?: return null
        return id
    }

    private fun getJson(url: String, timeoutMs: Long = 0L): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .apply { if (buvidCookie.isNotEmpty()) header("Cookie", buvidCookie) }
            .build()
        // Probe calls shrink to the remaining probe budget: the
        // budget was only checked before starting, so the last
        // tier could still run a full 20s past it.
        val callClient = if (timeoutMs > 0)
            client.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        else client
        callClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("空响应")
            return JSONObject(body)
        }
    }

    private fun ensureBuvid() {
        // 6h TTL: a permanently cached buvid that starts being
        // rejected never recovered within the process.
        if (buvidCookie.isNotEmpty() &&
            System.currentTimeMillis() - buvidAtMs < 6 * 3600_000L) return
        // Negative cache: a failing spi must not be retried on
        // every room open.
        if (System.currentTimeMillis() - buvidAttemptAtMs < 60_000) return
        buvidAttemptAtMs = System.currentTimeMillis()
        runCatching {
            val json = getJson("https://api.bilibili.com/x/frontend/finger/spi")
            if (json.optInt("code", -1) != 0) return@runCatching
            val data = json.optJSONObject("data")
            val b3 = data?.optString("b_3").orEmpty()
            val b4 = data?.optString("b_4").orEmpty()
            if (b3.isNotEmpty()) {
                buvidCookie = if (b4.isNotEmpty()) "buvid3=$b3;buvid4=$b4;"
                    else "buvid3=$b3;"
                buvidAtMs = System.currentTimeMillis()
            }
        }
    }

    // CDN lines carry their own signed extra; no cookie to CDN hosts.
    fun mediaHeaders() = mapOf("User-Agent" to UA, "Referer" to REFERER)

    fun fetchRoom(rawRoomId: String): LiveRoom {
        val shortId = parseRoomId(rawRoomId) ?: throw IllegalArgumentException("房间号格式不对")
        ensureBuvid()

        // Resolve short id -> real room id + live status (unsigned public API).
        val init = getJson("https://api.live.bilibili.com/room/v1/Room/room_init?id=$shortId")
        if (init.optInt("code", -1) != 0) {
            throw IllegalStateException("房间不存在或接口拒绝 code=${init.optInt("code")}")
        }
        val initData = init.getJSONObject("data")
        val roomId = initData.optLong("room_id").takeIf { it > 0 }?.toString() ?: shortId
        val isLive = initData.optInt("live_status", 0) == 1
        val anchorUid = initData.optLong("uid", 0L)

        var streamUrls: List<String> = emptyList()
        var qualities: List<QualityOption> = emptyList()
        var nickname = roomId
        var roomTitle = ""
        var cover: String? = null
        var avatar: String? = null
        if (isLive) {
            fun playInfo(qn: Long, timeoutMs: Long = 0L): JSONObject? {
                val play = getJson(
                    "https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo" +
                        "?room_id=$roomId&protocol=0,1&format=0,1,2&codec=0,1,2&qn=$qn" +
                        "&platform=web&ptype=8&dolby=5&panorama=1&mask=0&no_playurl=0&eotf=0,1,2",
                    timeoutMs,
                )
                if (play.optInt("code", -1) != 0) {
                    throw IllegalStateException("取流失败 code=${play.optInt("code")} ${play.optString("message")}")
                }
                return play.optJSONObject("data")
                    ?.optJSONObject("playurl_info")
                    ?.optJSONObject("playurl")
            }
            // Quality ladder like pure_live: the tiers are the codecs'
            // accept_qn union, NOT only current_qn. Grouping by
            // current_qn alone collapsed the menu to the single tier
            // the server happened to return (user 2026-12-18:
            // 清晰度没获取到). Fetch each accepted tier's own lines.
            val first = playInfo(0)
            val accept = BilibiliQualities.acceptQns(first)
            val descriptions = BilibiliQualities.descriptions(first)
            val fetched = mutableListOf<QualityOption>()
            val currentByQn = mutableListOf<String>()
            // All accepted tiers (dolby/eotf can make 7; take(6)
            // silently cut the lowest), but bounded: serial
            // probes at 20s callTimeout each could stall room
            // open for minutes -- past the probe budget, keep
            // the tiers already fetched.
            val probeDeadline = System.currentTimeMillis() + 15_000L
            for (qn in accept) {
                if (fetched.isNotEmpty() &&
                    System.currentTimeMillis() > probeDeadline) break
                // A failed/downgraded tier must not enter the menu
                // wearing its label over the first tier's stream:
                // "原画/超清" then played the identical lines.
                val playUrl = runCatching {
                    playInfo(qn, (probeDeadline -
                        System.currentTimeMillis()).coerceAtLeast(1_000L))
                }.getOrNull()
                    ?: continue
                val currents = BilibiliQualities.currentQns(playUrl)
                if (currents.isNotEmpty() && qn !in currents) continue
                val lines = parseStreamLines(playUrl, qn)
                if (lines.isEmpty()) continue
                currentByQn += "$qn->${BilibiliQualities.currentQns(playUrl)}"
                // Per-line server codec_name + format_name ride
                // along: an FLV line whose codec_name is hevc must
                // force libmpv (CodecKernelPolicy), HLS/AVC lines
                // stay on the user's kernel.
                // Official media_info size frames the portrait box
                // before the decoder reports (hint only, decoder
                // authoritative). First line with a real size wins;
                // avc/hevc tiers share the ratio.
                val sized = lines.firstOrNull {
                    it.width > 0 && it.height > 0 }
                fetched += QualityOption(
                    descriptions[qn] ?: "画质 $qn",
                    lines.map { it.url },
                    lines.map { it.codecName },
                    lines.map { it.format },
                    id = "qn:$qn",
                    width = sized?.width ?: 0,
                    height = sized?.height ?: 0,
                )
            }
            qualities = fetched.ifEmpty { BilibiliQualities.fromPlayUrl(first) }
            streamUrls = qualities.firstOrNull()?.urls
                ?: parseStreamLines(first).map { it.url }
            android.util.Log.i("PureLiveNative",
                "bilibili qualities=${qualities.map { it.label }} accept=$accept current=$currentByQn")
            if (streamUrls.isEmpty()) throw IllegalStateException("未解析到播放地址")
        }
        // Title/anchor via unsigned room info when available; failure is non-fatal.
        runCatching {
            val info = getJson("https://api.live.bilibili.com/room/v1/Room/get_info?room_id=$roomId")
            val d = info.optJSONObject("data")
            // nickname is the anchor, not the room title (the
            // player header showed the title as the anchor name).
            roomTitle = d?.optString("title").orEmpty()
            cover = d?.optString("user_cover")?.ifEmpty { null }
                ?: d?.optString("keyframe")?.ifEmpty { null }
        }
        // get_info has no uname/face (verified 2026-12-21); anchor
        // name/avatar come from Master/info by uid (unsigned, code=0).
        if (anchorUid > 0) runCatching {
            val master = getJson(
                "https://api.live.bilibili.com/live_user/v1/Master/info?uid=$anchorUid")
            val info = master.optJSONObject("data")?.optJSONObject("info")
            info?.optString("uname")?.takeIf { it.isNotEmpty() }?.let { nickname = it }
            avatar = info?.optString("face")?.ifEmpty { null }
        }
        return LiveRoom(
            site = "哔哩哔哩", roomId = roomId, nickname = nickname,
            isLive = isLive, streamUrl = streamUrls.firstOrNull(),
            headers = mediaHeaders(), streamUrls = streamUrls, qualities = qualities,
            title = roomTitle, cover = cover, avatar = avatar,
        )
    }

    /**
     * Danmaku credentials from the unsigned legacy getConf endpoint.
     * getDanmuInfo requires WBI signing, which we do not replicate.
     */
    fun fetchDanmaku(roomId: String): DanmakuArgs {
        ensureBuvid()
        val conf = getJson(
            "https://api.live.bilibili.com/room/v1/Danmu/getConf" +
                "?room_id=$roomId&platform=pc&player=web"
        )
        if (conf.optInt("code", -1) != 0) {
            throw IllegalStateException("弹幕信息获取失败 code=${conf.optInt("code")}")
        }
        val data = conf.getJSONObject("data")
        val token = data.optString("token")
        if (token.isEmpty()) throw IllegalStateException("弹幕 token 为空")
        val urls = mutableListOf<String>()
        val hosts = data.optJSONArray("host_server_list")
        if (hosts != null) {
            for (i in 0 until hosts.length()) {
                val h = hosts.optJSONObject(i) ?: continue
                val host = h.optString("host").trim()
                // A malformed host/port makes Request.Builder.url()
                // throw inside connect(), killing the reconnect
                // chain silently; skip bad entries here.
                if (!DanmakuHostPolicy.isValidHost(host)) continue
                val port = h.optInt("wss_port", 443)
                if (port !in 1..65535) continue
                val url = "wss://$host${if (port == 443) "" else ":$port"}/sub"
                if (url !in urls) urls += url
            }
        }
        // Official order: host_list first, broadcastlv as fallback.
        urls += "wss://broadcastlv.chat.bilibili.com/sub"
        val buvid3 = Regex("buvid3=([^;]+)").find(buvidCookie)?.groupValues?.get(1).orEmpty()
        return DanmakuArgs(
            roomId = roomId.toLongOrNull() ?: throw IllegalArgumentException("房间号格式不对"),
            token = token, buvid = buvid3, serverUrls = urls, cookie = buvidCookie,
        )
    }

    /** One ranked line with its server format_name + codec_name.
     *  [width]/[height] are the official playurl media_info size
     *  for this codec (verified 2026-12-28 on room 22490788:
     *  avc 720x1280, hevc 1080x1920, data.is_portrait=true);
     *  0x0 when the server omits it. Geometry hint only. */
    data class StreamLine(
        val url: String, val protocol: String,
        val format: String, val codecName: String, val seq: Int,
        val width: Int = 0, val height: Int = 0,
    )

    /** Rank candidates like pure_live: http_stream > hls, flv > ts > fmp4, avoid mcdn. */
    fun parseStreamLines(playUrl: JSONObject?, targetQn: Long = 0L): List<StreamLine> {
        playUrl ?: return emptyList()
        val cands = mutableListOf<StreamLine>()
        val streams = playUrl.optJSONArray("stream") ?: return emptyList()
        for (i in 0 until streams.length()) {
            val stream = streams.optJSONObject(i) ?: continue
            val protocol = stream.optString("protocol_name")
            val formats = stream.optJSONArray("format") ?: continue
            for (j in 0 until formats.length()) {
                val format = formats.optJSONObject(j) ?: continue
                val formatName = format.optString("format_name")
                val codecs = format.optJSONArray("codec") ?: continue
                for (k in 0 until codecs.length()) {
                    val codec = codecs.optJSONObject(k) ?: continue
                    // With codec=0,1,2 a tier response also carries
                    // other tiers' codecs; keep only this tier's.
                    if (targetQn > 0 && codec.optLong("current_qn", 0L) != targetQn) continue
                    val media = codec.optJSONObject("media_info")
                    codecUrls(codec).forEach { url ->
                        cands += StreamLine(url, protocol, formatName,
                            codec.optString("codec_name"), cands.size,
                            media?.optInt("width", 0) ?: 0,
                            media?.optInt("height", 0) ?: 0)
                    }
                }
            }
        }
        fun protocolRank(p: String) = if (p == "http_stream") 0 else 1
        fun formatRank(f: String) = when (f) { "flv" -> 0; "ts" -> 1; "fmp4" -> 2; else -> 3 }
        // Keep every ranked CDN line: player fails over to the next line on
        // error instead of re-resolving, mirroring official multi-line retry.
        // Distinct by url, first (best-ranked) metadata wins.
        return cands.sortedWith(
            compareBy<StreamLine> { protocolRank(it.protocol) }
                .thenBy { formatRank(it.format) }
                .thenBy { if (it.codecName == "hevc") 1 else 0 }
                .thenBy { if (it.url.contains("mcdn")) 1 else 0 }
                .thenBy { it.seq }
        ).distinctBy { it.url }
    }

    fun codecUrls(codec: JSONObject): List<String> {
        val baseUrl = codec.optString("base_url")
        if (baseUrl.isEmpty()) return emptyList()
        val urlInfos = codec.optJSONArray("url_info") ?: return emptyList()
        val out = mutableListOf<String>()
        for (m in 0 until urlInfos.length()) {
            val info = urlInfos.optJSONObject(m) ?: continue
            val url = (info.optString("host") + baseUrl + info.optString("extra")).trim()
            if (url.startsWith("http")) out += url
        }
        return out
    }
}

/**
 * Bilibili quality ladder from `g_qn_desc` and each codec's `current_qn`.
 * Only groups that actually carry URLs are emitted; a qn advertised by
 * `accept_qn` but unavailable to the anonymous session is not shown as a
 * dead button.
 */
object BilibiliQualities {
    /** Tier labels from g_qn_desc. */
    fun descriptions(playUrl: JSONObject?): Map<Long, String> {
        val out = mutableMapOf<Long, String>()
        val descArray = playUrl?.optJSONArray("g_qn_desc") ?: return out
        for (i in 0 until descArray.length()) {
            val desc = descArray.optJSONObject(i) ?: continue
            if (desc.optInt("eotf", 0) != 0) continue
            val qn = desc.optLong("qn", 0L)
            val label = desc.optString("desc")
            if (qn > 0 && label.isNotEmpty()) out[qn] = label
        }
        return out
    }

    /** Accepted quality tiers (codec accept_qn union + current), desc. */
    fun acceptQns(playUrl: JSONObject?): List<Long> {
        val accepted = sortedSetOf<Long>(compareByDescending { it })
        val streams = playUrl?.optJSONArray("stream") ?: return emptyList()
        for (i in 0 until streams.length()) {
            val formats = streams.optJSONObject(i)?.optJSONArray("format") ?: continue
            for (j in 0 until formats.length()) {
                val codecs = formats.optJSONObject(j)?.optJSONArray("codec") ?: continue
                for (k in 0 until codecs.length()) {
                    val codec = codecs.optJSONObject(k) ?: continue
                    val accept = codec.optJSONArray("accept_qn")
                    if (accept != null) for (m in 0 until accept.length()) {
                        val qn = accept.optLong(m, 0L)
                        if (qn > 0) accepted += qn
                    }
                    val current = codec.optLong("current_qn", 0L)
                    if (current > 0) accepted += current
                }
            }
        }
        return accepted.toList()
    }

    fun currentQns(playUrl: JSONObject?): List<Long> {
        val out = sortedSetOf<Long>()
        val streams = playUrl?.optJSONArray("stream") ?: return emptyList()
        for (i in 0 until streams.length()) {
            val formats = streams.optJSONObject(i)?.optJSONArray("format") ?: continue
            for (j in 0 until formats.length()) {
                val codecs = formats.optJSONObject(j)?.optJSONArray("codec") ?: continue
                for (k in 0 until codecs.length()) {
                    val qn = codecs.optJSONObject(k)?.optLong("current_qn", 0L) ?: 0L
                    if (qn > 0) out += qn
                }
            }
        }
        return out.toList()
    }

    fun fromPlayUrl(playUrl: JSONObject?): List<QualityOption> {
        playUrl ?: return emptyList()
        val descriptions = mutableMapOf<Long, String>()
        val descArray = playUrl.optJSONArray("g_qn_desc")
        if (descArray != null) {
            for (i in 0 until descArray.length()) {
                val desc = descArray.optJSONObject(i) ?: continue
                if (desc.optInt("eotf", 0) != 0) continue
                val qn = desc.optLong("qn", 0L)
                val label = desc.optString("desc")
                if (qn > 0 && label.isNotEmpty()) descriptions[qn] = label
            }
        }

        // qn -> url -> (codec_name, format_name), server order kept.
        val groups = LinkedHashMap<Long, LinkedHashMap<String, Pair<String, String>>>()
        val sizes = mutableMapOf<Long, Pair<Int, Int>>()
        val streams = playUrl.optJSONArray("stream") ?: return emptyList()
        for (i in 0 until streams.length()) {
            val stream = streams.optJSONObject(i) ?: continue
            val formats = stream.optJSONArray("format") ?: continue
            for (j in 0 until formats.length()) {
                val format = formats.optJSONObject(j) ?: continue
                val codecs = format.optJSONArray("codec") ?: continue
                for (k in 0 until codecs.length()) {
                    val codec = codecs.optJSONObject(k) ?: continue
                    val qn = codec.optLong("current_qn", 0L)
                    if (qn <= 0) continue
                    val urls = Bilibili.codecUrls(codec)
                    if (urls.isEmpty()) continue
                    val bucket = groups.getOrPut(qn) { linkedMapOf() }
                    val media = codec.optJSONObject("media_info")
                    val mw = media?.optInt("width", 0) ?: 0
                    val mh = media?.optInt("height", 0) ?: 0
                    if (mw > 0 && mh > 0) sizes.putIfAbsent(qn, mw to mh)
                    for (url in urls) bucket.putIfAbsent(url,
                        codec.optString("codec_name") to
                            format.optString("format_name"))
                }
            }
        }
        return groups.entries.sortedByDescending { it.key }.map { (qn, lines) ->
            QualityOption(
                descriptions[qn] ?: "画质 $qn",
                lines.keys.toList(),
                lines.values.map { it.first },
                lines.values.map { it.second },
                id = "qn:$qn",
                width = sizes[qn]?.first ?: 0,
                height = sizes[qn]?.second ?: 0,
            )
        }
    }
}
