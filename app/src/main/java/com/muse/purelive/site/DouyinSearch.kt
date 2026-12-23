package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Anonymous Douyin live keyword search. The two web search endpoints need
 * the same `a_bogus` signature as the room enter API; the hot-list scan
 * remains the fallback when the signed index returns nothing.
 */
/** Pure classification for douyin search responses: 2483 is the
 * anonymous login wall, not "no results" and not a network error.
 * It used to be swallowed into emptyList, so logs could not tell
 * login-wall / offline / parse-empty / genuinely-no-hit apart, and
 * every search burned a second signed request after the wall. */
internal object DouyinSearchPolicy {
    const val LOGIN_WALL = 2483
    const val LOGIN_WALL_TTL_MS = 10 * 60_000L
    fun classify(statusCode: Int): String = when (statusCode) {
        0 -> "ok"
        LOGIN_WALL -> "login-wall-2483"
        else -> "status-$statusCode"
    }
    fun shouldTryNextEndpoint(statusCode: Int): Boolean =
        statusCode != LOGIN_WALL

    /**
     * Endpoint status merge: once an endpoint answered normally
     * (status_code=0, even with zero hits), a later endpoint's
     * error / login wall must not rewrite the conclusion -- the
     * index did answer, so "未找到" is honest and "接口失败 /
     * 登录墙" (plus the 10-minute login-wall cache) is not.
     */
    fun mergeStatus(current: String, incoming: String): String =
        if (current == "ok" && incoming != "ok") current else incoming

    fun shouldRecordLoginWall(anyEndpointOk: Boolean): Boolean =
        !anyEndpointOk
    fun loginWallFresh(seenAtMs: Long, nowMs: Long): Boolean =
        seenAtMs > 0L && nowMs - seenAtMs in 0 until LOGIN_WALL_TTL_MS

    fun isLoginWallStatus(lastStatus: String): Boolean =
        lastStatus.startsWith("login-wall")

    /**
     * Empty ranked results after a login wall are NOT "anchor not
     * found": the native index never answered and only the hot
     * pool was searched. Say so, with the way out, instead of the
     * generic not-found the dialog showed before.
     */
    fun loginWallEmptyFailure(
        site: String, rankedEmpty: Boolean, lastStatus: String,
    ): String? =
        if (site == "抖音" && rankedEmpty && isLoginWallStatus(lastStatus))
            "抖音搜索被登录墙拦截（未登录无法用官方搜索），热门/分区列表里也没找到；" +
                "可从热门/分区打开，或直接输入房间号/链接"
        else null

    /**
     * Native search hard failure (both endpoints errored, or a
     * non-zero non-login-wall status_code) is swallowed into the
     * status string by searchWithStatus, so RoomList.search saw a
     * successful empty native result and reported "未找到" -- an
     * API failure dressed as anchor-offline, the exact misreport
     * emptyResultFailure prevents for the other four sites.
     */
    fun nativeFailure(
        site: String, rankedEmpty: Boolean, lastStatus: String,
    ): String? =
        if (site == "抖音" && rankedEmpty &&
            (lastStatus.startsWith("error:") ||
                lastStatus.startsWith("status-")))
            "抖音搜索接口失败（$lastStatus），热门/分区列表里也没找到；" +
                "不能断定主播未开播，请稍后重试或直接输入房间号/链接"
        else null
}

internal object DouyinSearch {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    private const val HOST = "https://live.douyin.com"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    private val random = SecureRandom()

    @Volatile private var cookieCache: String = ""
    @Volatile private var cookieCacheAtMs: Long = 0L
    @Volatile private var loginWallAtMs: Long = 0L
    /** Last native-search outcome for RoomList logging. */
    @Volatile var lastStatus: String = "none"
        private set

    internal fun parseForTest(data: Any?): List<RoomSummary> = extract(data)

    fun search(keyword: String, page: Int = 1, pageSize: Int = 30): List<RoomSummary> =
        searchWithStatus(keyword, page, pageSize).first

    /** Status travels with the result: the global lastStatus was
     *  overwritten by a superseded search still running in the
     *  background, so RoomList could misreport login-wall vs
     *  not-found for the current search. */
    fun searchWithStatus(
        keyword: String, page: Int = 1, pageSize: Int = 30,
    ): Pair<List<RoomSummary>, String> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList<RoomSummary>() to "empty-keyword"
        val count = pageSize.coerceIn(1, 50)
        val offset = count * (page - 1).coerceAtLeast(0)
        val endpoints = listOf(
            "https://www.douyin.com/aweme/v1/web/live/search/" to linkedMapOf(
                "device_platform" to "webapp", "aid" to "6383",
                "channel" to "channel_pc_web", "search_channel" to "aweme_live",
                "search_source" to "switch_tab", "query_correct_type" to "1",
                "need_filter_settings" to "1", "list_type" to "single",
                "keyword" to kw, "offset" to offset.toString(),
                "count" to count.toString(), "os_version" to "10",
            ),
            "https://www.douyin.com/aweme/v1/web/general/search/stream/" to linkedMapOf(
                "device_platform" to "webapp", "aid" to "6383",
                "channel" to "channel_pc_web", "search_channel" to "aweme_live",
                "keyword" to kw, "offset" to offset.toString(),
                "count" to count.toString(), "os_version" to "10",
            ),
        )
        if (DouyinSearchPolicy.loginWallFresh(
                loginWallAtMs, System.currentTimeMillis())) {
            lastStatus = "login-wall-2483-cached"
            return emptyList<RoomSummary>() to lastStatus
        }
        var status = "none"
        var anyOk = false
        for ((base, params) in endpoints) {
            var statusCode = -1
            val rooms = runCatching {
                val json = getJson(signedUrl(base, params), kw)
                statusCode = json.optInt("status_code", -1)
                if (statusCode != 0) return@runCatching emptyList()
                extract(json.opt("data"))
            }.onFailure {
                status = DouyinSearchPolicy.mergeStatus(
                    status, "error:${it.message}"); lastStatus = status
            }.getOrDefault(emptyList())
            if (statusCode >= 0) {
                if (statusCode == 0) anyOk = true
                status = DouyinSearchPolicy.mergeStatus(
                    status, DouyinSearchPolicy.classify(statusCode))
                lastStatus = status
            }
            if (rooms.isNotEmpty()) return rooms to status
            if (statusCode == DouyinSearchPolicy.LOGIN_WALL) {
                if (DouyinSearchPolicy.shouldRecordLoginWall(anyOk))
                    loginWallAtMs = System.currentTimeMillis()
                break
            }
            if (!DouyinSearchPolicy.shouldTryNextEndpoint(statusCode)) break
        }
        return emptyList<RoomSummary>() to status
    }

    private fun signedUrl(base: String, params: LinkedHashMap<String, String>): String {
        val queryParams = LinkedHashMap(params)
        queryParams["aid"] = "6383"
        queryParams["compress"] = "gzip"
        queryParams["device_platform"] = "web"
        queryParams["browser_language"] = "zh-CN"
        queryParams["browser_platform"] = "Win32"
        queryParams["browser_name"] = "Edge"
        queryParams["browser_version"] = "125.0.0.0"
        queryParams["msToken"] = msToken()
        val query = queryParams.map { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.joinToString("&")
        return "$base?${DouyinAbogus.sign(query)}"
    }

    private fun getJson(url: String, keyword: String): JSONObject {
        val cookie = cookie()
        val referer = "https://www.douyin.com/search/${URLEncoder.encode(keyword, "UTF-8")}?source=switch_tab&type=live"
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", referer)
            .header("Origin", "https://www.douyin.com")
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) throw IllegalStateException("抖音搜索 HTTP ${resp.code}")
            return JSONObject(body)
        }
    }

    private fun cookie(): String {
        // A partial first cookie used to be cached for the whole
        // process lifetime; refresh after 30 minutes.
        if (cookieCache.isNotEmpty() &&
            System.currentTimeMillis() - cookieCacheAtMs < 30 * 60_000L)
            return cookieCache
        val req = Request.Builder().url("$HOST/?from_nav=1").header("User-Agent", UA).build()
        val fresh = runCatching {
            client.newCall(req).execute().use { resp ->
                resp.headers("set-cookie").map { it.substringBefore(';') }
                    .filter { it.startsWith("ttwid=") || it.startsWith("UIFID_TEMP=") ||
                        it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
                    .joinToString("; ")
            }
        }.getOrDefault("")
        // A failed refresh must not overwrite a good cached
        // cookie with "" and break search until the next refresh.
        if (fresh.isNotEmpty()) {
            cookieCache = fresh
            cookieCacheAtMs = System.currentTimeMillis()
        }
        return cookieCache
    }

    private fun extract(data: Any?): List<RoomSummary> {
        val array = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("lives") ?: data.optJSONArray("list") ?: return emptyList()
            else -> return emptyList()
        }
        val out = mutableListOf<RoomSummary>()
        val seen = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val raw = rawCandidate(item) ?: continue
            val room = raw.optJSONObject("room") ?: JSONObject()
            val roomOwner = room.optJSONObject("owner") ?: JSONObject()
            val owner = raw.optJSONObject("owner") ?: roomOwner
            val roomId = firstNonEmpty(
                raw.optString("id_str"), raw.optString("room_id_str"),
                room.optString("id_str"), room.optString("id"),
                raw.optString("room_id"), raw.optString("roomId"),
            )
            if (!RoomIdPolicy.isUsableRoomId(roomId)) continue
            // No usable web_rid: drop the entry instead of
            // minting a card keyed by the numeric room id, which
            // can never open as a web_rid (see
            // RoomIdPolicy.douyinWebRid). roomId stays danmakuId.
            val rid = RoomIdPolicy.douyinWebRid(listOf(
                owner.optString("web_rid"), raw.optString("web_rid"),
                roomOwner.optString("web_rid")))
            if (rid.isEmpty()) continue
            if (!seen.add(rid)) continue
            val nickname = firstNonEmpty(owner.optString("nickname"), raw.optString("nickname"), roomOwner.optString("nickname"))
            val title = firstNonEmpty(raw.optString("title"), room.optString("title"), nickname)
            val cover = firstUrl(room.optJSONObject("cover")) ?: firstUrl(raw.optJSONObject("cover"))
                ?: raw.optString("cover_url").ifEmpty { null }
            val avatar = firstUrl(owner.optJSONObject("avatar_thumb")) ?: firstUrl(owner.optJSONObject("avatar_large"))
            val viewers = viewers(room) ?: viewers(raw) ?: 0L
            // Blank stays blank: the "抖音直播" placeholder was
            // non-blank, so opening the room overwrote the saved
            // real nickname in favorites/history (merge only
            // protects blanks / roomId fallbacks). Display layers
            // already fall back to title/roomId.
            out += RoomSummary(
                site = "抖音", roomId = rid, title = title,
                nickname = nickname, viewers = viewers,
                cover = cover, avatar = avatar,
                danmakuId = RoomIdPolicy.cleanDanmakuId(roomId),
            )
        }
        return out
    }

    private fun rawCandidate(item: JSONObject): JSONObject? {
        val nested = listOf(
            listOf("lives", "rawdata"), listOf("lives", "raw_data"),
            listOf("live", "rawdata"), listOf("live_info", "rawdata"),
            listOf("aweme_info", "live_info", "rawdata"), listOf("data", "rawdata"),
        )
        for (path in nested) {
            var current: JSONObject? = item
            path.forEachIndexed { index, key ->
                if (current == null) return@forEachIndexed
                if (index == path.lastIndex) {
                    when (val value = current.opt(key)) {
                        is JSONObject -> return decodeRaw(value)
                        is String -> if (value.startsWith("{"))
                            return runCatching { JSONObject(value) }.getOrNull()
                    }
                } else {
                    current = current.optJSONObject(key)
                }
            }
        }
        listOf("rawdata", "lives", "live", "live_info", "aweme_info", "data").forEach { key ->
            item.optJSONObject(key)?.let { return decodeRaw(it) }
        }
        return item
    }

    private fun decodeRaw(raw: JSONObject): JSONObject {
        val encoded = raw.optString("rawdata").trim()
        if (encoded.startsWith("{")) return runCatching { JSONObject(encoded) }.getOrDefault(raw)
        return raw
    }

    private fun firstUrl(obj: JSONObject?): String? {
        val list = obj?.optJSONArray("url_list") ?: return null
        return list.optString(0).ifEmpty { null }
    }

    private fun viewers(obj: JSONObject): Long? {
        val direct = obj.optLong("user_count")
        if (direct > 0) return direct
        val stats = obj.optJSONObject("stats") ?: return null
        val total = stats.optLong("total_user")
        return if (total > 0) total else null
    }

    private fun firstNonEmpty(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }.orEmpty()

    private fun msToken(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789="
        return buildString { repeat(184) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }
}

/**
 * Which douyin partitions join the search pool when the native
 * index is login-walled and the hot feed (~43 unique rooms over
 * 10 samples; the feed set itself is that small, more sampling
 * adds <1 room) missed. Category SSR pages carry 15 rooms each
 * with nickname/title/tag, no signature needed. Keyword-matched
 * sub-partitions first (deepest relevance), then every parent
 * partition, then remaining sub-partitions, capped so one search
 * cannot fan out into a hundred SSR requests.
 */
internal object DouyinCategoryPoolPolicy {
    const val MAX_CATEGORIES = 16
    const val CATEGORY_LIST_TTL_MS = 10 * 60_000L

    fun select(
        categories: List<LiveCategory>,
        keyword: String,
        cap: Int = MAX_CATEGORIES,
    ): List<LiveCategory> {
        if (cap <= 0) return emptyList()
        val k = RoomSearch.norm(keyword)
        val parents = categories.filter { it.id == it.parentId }
        val subs = categories.filter { it.id != it.parentId }
        fun matches(c: LiveCategory): Boolean {
            if (k.isEmpty()) return false
            val name = RoomSearch.norm(c.name)
            val parent = RoomSearch.norm(c.parentName)
            return name.contains(k) || k.contains(name) ||
                parent.contains(k) || k.contains(parent)
        }
        val ordered = subs.filter { matches(it) } + parents +
            subs.filter { !matches(it) }
        return ordered.distinctBy { it.id }.take(cap)
    }

    /** Deepen into the category pool only without an exact hit
     *  and with real budget left; exact already answers. */
    fun shouldDeepen(
        site: String,
        hasExact: Boolean,
        remainingMs: Long,
    ): Boolean = site == "抖音" && !hasExact && remainingMs > 5_000L

    fun categoryListFresh(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs > 0L &&
            nowMs - fetchedAtMs in 0 until CATEGORY_LIST_TTL_MS
}
