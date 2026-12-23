package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Douyin (抖音) room: API first, HTML fallback (user order
 * 2026-12-18, same as pure_live). The web/enter API answers
 * unsigned with just the anonymous ttwid cookie (verified live
 * 2026-12-18: status_code=0, stream_url with FULL_HD1/HD1/SD
 * maps); no a_bogus signing is replicated. If the API fails or
 * carries no playable stream, fall back to the public live page
 * HTML render data.
 */
object Douyin {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    fun parseWebRid(raw: String): String? {
        val text = raw.trim()
        if (Regex("^[1-9][0-9]{0,19}$").matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in setOf("live.douyin.com", "www.douyin.com", "v.douyin.com")) return null
        return uri.path.split('/').filter { it.isNotEmpty() }
            .firstOrNull { Regex("^[1-9][0-9]{0,19}$").matches(it) }
    }

    private fun cookieFor(webRid: String): String {
        // HEAD usually sets ttwid, but some networks/regions
        // answer without it; im/fetch without ttwid returns an
        // empty JSON body and danmaku never arrives (emulator
        // smoke 2026-12-20). Fall back to a GET of the room page.
        fun collect(head: Boolean): String {
            val builder = Request.Builder().url("https://live.douyin.com/$webRid")
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
            if (head) builder.head()
            return runCatching {
                client.newCall(builder.build()).execute().use { resp ->
                    resp.headers("set-cookie")
                        .map { it.substringBefore(';') }
                        .filter { it.startsWith("ttwid=") || it.startsWith("UIFID_TEMP=") || it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
                        .joinToString("; ")
                }
            }.getOrDefault("")
        }
        val fromHead = collect(head = true)
        return if (fromHead.contains("ttwid=")) fromHead else collect(head = false)
    }

    private fun anonymousUserUniqueId(): String {
        val random = SecureRandom()
        val first = '7' + (3 + random.nextInt(7)).toString()
        val tail = (0 until 17).joinToString("") { random.nextInt(10).toString() }
        return first + tail
    }

    fun fetchRoom(rawWebRid: String): LiveRoom {
        val webRid = parseWebRid(rawWebRid) ?: throw IllegalArgumentException("房间号格式不对")
        var cookie = cookieFor(webRid)
        var anonymousRetried = false

        fun apiAttempt(): Result<LiveRoom> = runCatching { fetchRoomApi(webRid, cookie) }
            .onFailure {
                android.util.Log.i("PureLiveNative",
                    "douyin fetch via api fail reason=${it.message} fallback=html")
            }

        var apiResult = apiAttempt()
        val apiRiskCode = (apiResult.exceptionOrNull() as? DouyinRiskException)?.code
        if (DouyinRiskPolicy.shouldRetryAnonymous(apiRiskCode, anonymousRetried)) {
            anonymousRetried = true
            cookie = cookieFor(webRid)
            android.util.Log.i("PureLiveNative",
                "douyin fetch via api retry anonymous code=$apiRiskCode cookie=${cookie.isNotEmpty()}")
            apiResult = apiAttempt()
        }

        val apiRoom = apiResult.getOrNull()
        if (apiRoom != null && (!apiRoom.isLive || apiRoom.streamUrls.isNotEmpty())) {
            android.util.Log.i("PureLiveNative",
                "douyin fetch via api ok live=${apiRoom.isLive} " +
                    "qualities=${apiRoom.qualities.map { it.label }} lines=${apiRoom.streamUrls.size}")
            return apiRoom
        }

        val htmlRoom = try {
            fetchRoomHtml(webRid, cookie)
        } catch (e: DouyinRiskException) {
            if (!DouyinRiskPolicy.shouldRetryAnonymous(e.code, anonymousRetried)) throw e
            cookie = cookieFor(webRid)
            android.util.Log.i("PureLiveNative",
                "douyin fetch via html retry anonymous code=${e.code} cookie=${cookie.isNotEmpty()}")
            fetchRoomHtml(webRid, cookie)
        }
        // Live but no stream on the final path is a failure, not
        // a playable success (API path already falls through to
        // HTML for exactly this; HTML had no such check).
        if (htmlRoom.isLive && htmlRoom.streamUrls.isEmpty())
            throw IllegalStateException("抖音直播间未取到播放线路")
        android.util.Log.i("PureLiveNative",
            "douyin fetch via html ok live=${htmlRoom.isLive} " +
                "qualities=${htmlRoom.qualities.map { it.label }} lines=${htmlRoom.streamUrls.size}")
        return htmlRoom
    }

    /**
     * Enter-API query, 1:1 vs official page JS (2026-12-21):
     * c() params (web_rid/room_id_str/enter_source/
     * is_need_double_stream/insert_task_id/live_reason) +
     * common browser params (cookie_enabled/screen/browser fields/
     * os_name/os_version, browser_name=Chrome from UA parse) +
     * prefetch form version_code=251700/enter_type=1.
     * aid/app_name/live_id/language/device_platform/enter_from
     * are load-bearing here: the bare official c() shape
     * answers empty for anonymous visitors (probe 2026-12-21),
     * this full shape answers status_code=0 with stream_url.
     */
    internal fun enterApiUrl(webRid: String): String =
        "https://live.douyin.com/webcast/room/web/enter/" +
            "?aid=6383&app_name=douyin_web&live_id=1&device_platform=web" +
            "&language=zh-CN&enter_from=web_live&cookie_enabled=true" +
            "&screen_width=1920&screen_height=1080&browser_language=zh-CN" +
            "&browser_platform=Win32&browser_name=Chrome" +
            "&browser_version=138.0.0.0&os_name=Windows&os_version=10" +
            "&version_code=251700&enter_type=1&web_rid=$webRid&room_id_str=" +
            "&enter_source=&is_need_double_stream=false&insert_task_id=&live_reason="

    private fun fetchRoomApi(webRid: String, cookie: String): LiveRoom {
        val url = enterApiUrl(webRid)
        val builder = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", "https://live.douyin.com/$webRid")
        if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
        client.newCall(builder.build()).execute().use { resp ->
            if (DouyinRiskPolicy.isRiskHttp(resp.code)) throw DouyinRiskException(resp.code)
            if (!resp.isSuccessful) throw IllegalStateException("API HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) throw DouyinRiskException(444)
            val json = JSONObject(body)
            if (json.optInt("status_code", -1) != 0) {
                throw IllegalStateException("API status_code=${json.optInt("status_code")}")
            }
            val room = json.optJSONObject("data")?.optJSONArray("data")
                ?.optJSONObject(0) ?: throw IllegalStateException("API 无房间数据")
            return buildRoom(webRid, cookie, room, anonymousUserUniqueId())
        }
    }

    private fun fetchRoomHtml(webRid: String, cookie: String): LiveRoom {
        val builder = Request.Builder().url("https://live.douyin.com/$webRid")
            .header("User-Agent", UA)
            .header("Referer", "https://live.douyin.com/$webRid")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
        if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
        client.newCall(builder.build()).execute().use { resp ->
            if (DouyinRiskPolicy.isRiskHttp(resp.code)) throw DouyinRiskException(resp.code)
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            val html = resp.body?.string().orEmpty()
            if (html.isBlank()) throw DouyinRiskException(444)
            val state = parseHtmlState(html)
                ?: throw IllegalStateException("页面数据解析失败（可能被风控）")
            val roomInfo = state.getJSONObject("roomStore").getJSONObject("roomInfo")
            val room = roomInfo.getJSONObject("room")
            val anchor = roomInfo.optJSONObject("anchor")
            val anchorNick = anchor?.optString("nickname").orEmpty()
            val userUniqueId = state.optJSONObject("userStore")
                ?.optJSONObject("odin")?.optString("user_unique_id").orEmpty()
                .ifEmpty { anonymousUserUniqueId() }
            return buildRoom(webRid, cookie, room, userUniqueId, anchorNick)
        }
    }

    /**
     * Official page embeds state as a pace_f push:
     * self.__pace_f.push([1,"d:[\"$\",\"$L12\",null,
     * {\"state\":{\"appStore\":...},\"children\":[...]}]\n"])
     * (verified live 2026-12-21; the old regex expected a real
     * newline after ] and no longer matches). Decode the JSON
     * string, then the d:[...] array, state is element 3.
     * Falls back to the legacy inline shape.
     */
    internal fun parseHtmlState(html: String): JSONObject? {
        val push = Regex(
            """self\.__pace_f\.push\(\[1,("(?:[^"\\]|\\.)*")\]\)""")
        for (match in push.findAll(html)) {
            val decoded = runCatching {
                JSONObject("{\"v\":" + match.groupValues[1] + "}").getString("v")
            }.getOrNull() ?: continue
            if (!decoded.contains("\"state\"")) continue
            val arrayText = decoded.substringAfter(':', "")
            val state = runCatching {
                org.json.JSONArray(arrayText).getJSONObject(3).getJSONObject("state")
            }.getOrNull()
            if (state != null && state.has("roomStore")) return state
        }
        val legacy = Regex(
            """\{\\"state\\":\{\\"appStore.*?\]\\n""",
            RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val jsonText = SsrUnescapePolicy.singlePass(legacy.value.trim())
            .removeSuffix("]\\n")
        return runCatching { JSONObject(jsonText).getJSONObject("state") }.getOrNull()
    }

    /** Shared room builder for API and HTML payloads (same shape). */
    private fun buildRoom(
        webRid: String, cookie: String, room: JSONObject,
        userUniqueId: String, anchorNick: String = "",
    ): LiveRoom {
        val isLive = room.optInt("status", 0) == 2
        val owner = room.optJSONObject("owner")
        // Either source may be the empty one depending on path
        // (API anchorNick is always "", HTML owner may be absent).
        val nick = listOf(owner?.optString("nickname").orEmpty(), anchorNick)
            .firstOrNull { it.isNotEmpty() } ?: webRid
        val title = room.optString("title")
        val numericRoomId = DouyinDanmakuIdPolicy.normalize(
            room.optString("id_str"), room.optLong("id", 0L))
        val urls = mutableListOf<String>()
        val qualities: List<QualityOption>
        if (isLive) {
            val streamUrl = room.optJSONObject("stream_url")
            qualities = DouyinQualityLadder.fromStreamUrl(streamUrl)
            val candidates = DouyinQualityLadder.candidates(streamUrl)
            // HLS first: douyin streams are HEVC; Media3's FLV extractor
            // cannot decode HEVC-in-FLV (black screen with audio,
            // verified 2026-12-15 by probing 6 rooms: all hevc+aac).
            // HEVC in HLS/TS plays via MediaCodec hardware decoding.
            for (key in listOf("hls_pull_url_map", "flv_pull_url")) {
                val map = streamUrl?.optJSONObject(key) ?: continue
                val keys = map.keys().asSequence().toList()
                // Same ranking as the quality ladder: ORIGIN/lowercase
                // keys used to sort after SD1 and start low-res.
                val ordered = keys.sortedByDescending { DouyinQualityLadder.rank(it) }
                for (k in ordered) {
                    if (!DouyinQualityLadder.sdkKeyAllowed(k, candidates)) continue
                    map.optString(k).takeIf { it.startsWith("http") && it !in urls }?.let(urls::add)
                }
            }
            // Legacy maps empty but stream_data ladder has lines:
            // default stream comes from the ladder, not nothing.
            if (urls.isEmpty()) {
                for (q in qualities) for (u in q.urls)
                    if (u.startsWith("http") && u !in urls) urls.add(u)
            }
        } else {
            qualities = emptyList()
        }
        // CDN line headers: UA/Referer only. The login/ttwid cookie
        // is for the room/danmaku APIs (extra["cookie"] below); on
        // every segment request it is needless weight and a
        // risk-control fingerprint.
        val headers = mapOf(
            "User-Agent" to UA,
            "Referer" to "https://live.douyin.com/$webRid",
        )
        return LiveRoom(
            site = "抖音", roomId = webRid,
            nickname = nick, title = title,
            cover = room.optJSONObject("cover")?.optJSONArray("url_list")
                ?.optString(0)?.ifEmpty { null },
            avatar = owner?.optJSONObject("avatar_thumb")
                ?.optJSONArray("url_list")?.optString(0)?.ifEmpty { null },
            isLive = isLive, streamUrl = urls.firstOrNull(),
            headers = headers,
            streamUrls = urls.distinct(),
            qualities = qualities,
            danmakuId = numericRoomId,
            extra = mapOf(
                "webRid" to webRid,
                "userId" to userUniqueId,
                "cookie" to cookie,
            ),
        )
    }
}
