package com.muse.purelive.site

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RoomSummary(
    val site: String,
    val roomId: String,
    val title: String,
    val nickname: String,
    val viewers: Long,
    val cover: String?,
    val avatar: String? = null,
    val streamUrls: List<String> = emptyList(),
    // Site-specific danmaku key when it differs from roomId (kuaishou
    // polls by liveStreamId, not author id); empty = use roomId.
    val danmakuId: String = "",
    val qualities: List<QualityOption> = emptyList(),
    // Partition/tag name when the source carries one (douyin SSR
    // tag_name): search matches it so a category keyword finds the
    // rooms actually in that category.
    val category: String = "",
)

/**
 * Public unsigned room-list endpoints (desktop UA), verified live:
 * bilibili getRoomList, huya getLiveListByPage, douyu directory, kuaishou
 * home/list. Douyin has no unsigned public list (risk control), so it is
 * intentionally absent here rather than faked.
 */
object RoomList {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    val sites = listOf("哔哩哔哩", "斗鱼", "虎牙", "抖音", "快手")

    // Douyin partition list for the search pool: changes slowly,
    // cached so a search does not re-fetch the homepage SSR (and
    // force a cookie refresh) every time.
    @Volatile private var douyinCategoriesCache: List<LiveCategory> =
        emptyList()
    @Volatile private var douyinCategoriesAtMs: Long = 0L

    fun fetch(site: String, page: Int = 1): List<RoomSummary> = when (site) {
        "哔哩哔哩" -> bilibili(page)
        "虎牙" -> huya(page)
        "斗鱼" -> douyu(page)
        "快手" -> kuaishou(page)
        "抖音" -> douyin(page)
        else -> throw IllegalArgumentException("不支持的站点")
    }

    private fun getJson(url: String, referer: String, cookie: String = ""): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", referer)
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }.build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
        }
    }

    /**
     * Keyword search by anchor name / room title over the site's live
     * hot-list pool (the unsigned keyword endpoints reject anonymous
     * visitors, verified on pure_live; the hot pool is what is really
     * live right now). Pages are fetched in parallel; a partial pool
     * still searches, only a total failure throws. Douyin's feed has
     * no paging and rotates rooms per call, so it is sampled repeatedly
     * and de-duplicated.
     */
    /**
     * [seq]/[isLatest]: the caller's search sequence. Cancelling
     * the search coroutine does not interrupt blocking IO already
     * in flight, so a superseded search checks [isLatest] between
     * phases and before writing the kuaishou pool cache; only the
     * latest search may write shared state. Defaults keep the
     * unsequenced smoke/self-test path working.
     */
    fun search(
        site: String, keyword: String,
        seq: Long = 0L, isLatest: () -> Boolean = { true },
    ): List<RoomSummary> {
        if (site == "快手") return kuaishouSearch(keyword, seq, isLatest)
        val pages = when (site) {
            "哔哩哔哩" -> (1..4).toList()
            "虎牙", "斗鱼" -> (1..3).toList()
            "抖音" -> (1..10).toList()
            else -> throw IllegalArgumentException("不支持的站点")
        }
        // Native site search first: bilibili with buvid cookie, douyu
        // searchShow, huya search.cdn, kuaishou author search, and
        // Douyin's signed anonymous index; the hot pool is
        // merged in so a currently-live room is found even when the
        // native index lags; exact matches rank first either way.
        // Searching only the hot pool (the old behaviour) missed
        // every anchor outside the top ~100 rooms, which is why no
        // site search felt effective on device.
        val deadline = SearchDeadlinePolicy.deadlineMs(
            System.currentTimeMillis(), SearchDeadlinePolicy.SEARCH_BUDGET_MS)
        // True cancellation: tasks run under a registry token so
        // a superseded/deadline-expired search aborts its actual
        // OkHttp calls, not just its result application.
        val token = SearchCallRegistry.newToken()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(7)
        val nativeFut = pool.submit<Result<Pair<List<RoomSummary>, String>>> {
            SearchCallRegistry.withToken(token) {
                runCatching { nativeSearchWithStatus(site, keyword) } }
        }
        val pageFuts = pages.map { p -> pool.submit<Result<List<RoomSummary>>> {
            SearchCallRegistry.withToken(token) {
                runCatching { fetch(site, p) } }
        } }
        // Every wait draws from the one search deadline instead of
        // stacking a fresh 25s per future serially.
        fun <T> awaitRooms(
            fut: java.util.concurrent.Future<Result<T>>,
        ): Result<T> {
            // Poll in slices so a superseded search is noticed
            // while blocking IO runs, and its calls are aborted
            // instead of running to callTimeout behind the new
            // search (rate-limit budget + socket/thread pile-up).
            while (true) {
                if (!isLatest()) {
                    SearchCallRegistry.cancel(token)
                    throw java.util.concurrent.CancellationException(
                        "搜索已被新搜索取代 seq=$seq")
                }
                val left = SearchDeadlinePolicy.remainingMs(
                    deadline, System.currentTimeMillis())
                // Past the deadline, a future that already finished
                // is still in hand: discarding it threw away
                // completed pool pages when the native search ate
                // the budget. Unfinished calls are aborted.
                if (left <= 0 && !fut.isDone) {
                    SearchCallRegistry.cancel(token)
                    return Result.failure(
                        IllegalStateException("搜索超时"))
                }
                try {
                    return if (fut.isDone) fut.get()
                    else fut.get(minOf(left, 500L),
                        TimeUnit.MILLISECONDS)
                } catch (e: java.util.concurrent.TimeoutException) {
                    // Slice expired; re-check latest/deadline.
                } catch (e: Exception) {
                    return Result.failure(e)
                }
            }
        }
        val native: Result<Pair<List<RoomSummary>, String>>
        val results: List<Result<List<RoomSummary>>>
        try {
            native = awaitRooms(nativeFut)
            results = pageFuts.map { awaitRooms(it) }
        } finally {
            pool.shutdownNow()
        }
        if (!isLatest()) {
            SearchCallRegistry.cancel(token)
            throw java.util.concurrent.CancellationException(
                "搜索已被新搜索取代 seq=$seq")
        }
        val nativeRooms = native.getOrNull()?.first ?: emptyList()
        val nativeStatus = native.getOrNull()?.second ?: "n/a"
        val poolRooms = results.flatMap { it.getOrDefault(emptyList()) }
        android.util.Log.i("PureLiveNative",
            "searchNative site=$site nativeHits=${nativeRooms.size} " +
                "poolRooms=${poolRooms.size} " +
                "poolUnique=${poolRooms.map { it.roomId }.distinct().size} " +
                "poolPagesOk=${results.count { it.isSuccess }}/${results.size} " +
                "nativeStatus=$nativeStatus " +
                "nativeError=${native.exceptionOrNull()?.message}")
        var rooms = nativeRooms + poolRooms
        if (rooms.isEmpty()) {
            SearchCallRegistry.clear(token)
            throw native.exceptionOrNull()
                ?: results.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("热门列表为空")
        }
        var ranked = RoomSearch.rank(RoomSearch.dedupe(rooms, keyword), keyword)
        // Douyin category pool: login wall + hot feed (~43 unique)
        // structurally misses anchors outside the hot set. When
        // nothing exact landed and budget remains, merge partition
        // SSR rooms (keyword-matched sub-partitions, then parents,
        // capped) and re-rank. Partial category failure only
        // narrows the pool; it never fails a search that already
        // has pool answers.
        if (DouyinCategoryPoolPolicy.shouldDeepen(site,
                ranked.any { (RoomSearch.tier(it, keyword) ?: 99) <= 0 },
                SearchDeadlinePolicy.remainingMs(
                    deadline, System.currentTimeMillis())) &&
            isLatest()) {
            val categoryRooms = runCatching {
                douyinCategoryPool(keyword, deadline, isLatest, token)
            }.getOrDefault(emptyList())
            if (categoryRooms.isNotEmpty()) {
                rooms = rooms + categoryRooms
                ranked = RoomSearch.rank(
                    RoomSearch.dedupe(rooms, keyword), keyword)
            }
            android.util.Log.i("PureLiveNative",
                "searchNative site=抖音 categoryPoolRooms=" +
                    "${categoryRooms.size} categoryUnique=" +
                    "${categoryRooms.map { it.roomId }.distinct().size} " +
                    "ranked=${ranked.size}")
        }
        // Login wall + no hot-pool hit is not "not found" either.
        DouyinSearchPolicy.loginWallEmptyFailure(
            site, ranked.isEmpty(), nativeStatus)
            ?.let { SearchCallRegistry.clear(token)
                throw IllegalStateException(it) }
        DouyinSearchPolicy.nativeFailure(
            site, ranked.isEmpty(), nativeStatus)
            ?.let { SearchCallRegistry.clear(token)
                throw IllegalStateException(it) }
        // Partial failure + no hits is not "not found": a failed
        // native search / pool page may have held the anchor.
        RoomSearch.emptyResultFailure(ranked.isEmpty(),
            listOf(native.exceptionOrNull()) +
                results.map { it.exceptionOrNull() })?.let {
                    SearchCallRegistry.clear(token); throw it }
        SearchCallRegistry.clear(token)
        return ranked
    }

    /** Partition SSR rooms for the douyin search pool, bounded by
     *  the search deadline; failures narrow the pool, not fail it. */
    private fun douyinCategoryPool(
        keyword: String,
        deadline: Long,
        isLatest: () -> Boolean,
        token: Long,
    ): List<RoomSummary> {
        val now = System.currentTimeMillis()
        val categories = if (DouyinCategoryPoolPolicy
                .categoryListFresh(douyinCategoriesAtMs, now) &&
            douyinCategoriesCache.isNotEmpty()) douyinCategoriesCache
        else Categories.fetch("抖音").also {
            if (it.isNotEmpty()) {
                douyinCategoriesCache = it
                douyinCategoriesAtMs = System.currentTimeMillis()
            }
        }
        val selected = DouyinCategoryPoolPolicy.select(categories, keyword)
        if (selected.isEmpty() || !isLatest()) return emptyList()
        val exec = java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            val futs = selected.map { cat ->
                exec.submit<Result<List<RoomSummary>>> {
                    SearchCallRegistry.withToken(token) {
                        runCatching { Categories.rooms(cat, 1) } }
                }
            }
            val out = mutableListOf<RoomSummary>()
            for (fut in futs) {
                val left = SearchDeadlinePolicy.remainingMs(
                    deadline, System.currentTimeMillis())
                if (left <= 0 && !fut.isDone) {
                    SearchCallRegistry.cancel(token); break }
                if (!isLatest()) {
                    SearchCallRegistry.cancel(token); break }
                runCatching {
                    if (fut.isDone) fut.get()
                    else fut.get(left, TimeUnit.MILLISECONDS)
                }.getOrNull()?.getOrNull()?.let { out += it }
            }
            return out
        } finally {
            exec.shutdownNow()
        }
    }

    // Kuaishou search pool cache: board pages are deterministic, so a
    // pool built seconds ago still answers the next keyword without
    // another ~100 requests. The entry carries how deep the pool
    // went and whether that depth was fetched completely: a shallow
    // or partial pool must not answer an empty/fuzzy hit (the anchor
    // may sit on a failed board or a deeper page), see
    // KsSearchCachePolicy. fetchedAtMs is when the fetch *started*,
    // so a slow build does not extend the pool's life.
    private data class KsPool(
        val fetchedAtMs: Long,
        val depth: Int,
        val complete: Boolean,
        val pool: List<RoomSummary>,
    )
    @Volatile private var ksPoolCache: KsPool? = null

    /**
     * Kuaishou keyword search. Measured 2026-12-17: the anonymous
     * author-search endpoint returns an empty list even for a live
     * anchor's exact name, and home/list is a random sample per call
     * (48 rooms, ~10% overlap between calls), so scanning 4 home
     * pages only finds a given live anchor ~1 time in 3 -- that is
     * why kuaishou search kept hitting 0. The category boards
     * (gameboard/non-gameboard) are deterministic paginated lists:
     * page 1 of all 50 categories is ~940 live rooms, page 2 another
     * ~770 (1350 unique combined, 9/10 sampled hot anchors found,
     * vs ~3/10 for the home pool). Phase 1 fetches every category's
     * first page (plus author search, in case it ever answers) and
     * stops early on an exact anchor match; phase 2 adds page 2 and
     * home samples. Boards intermittently drop connections, so each
     * board retries once; a partial pool still searches.
     */
    private fun kuaishouSearch(
        keyword: String, seq: Long, isLatest: () -> Boolean,
    ): List<RoomSummary> {
        val fetchStartedAt = System.currentTimeMillis()
        ksPoolCache?.let { cached ->
            val ranked = RoomSearch.rank(cached.pool, keyword)
            val exact = ranked.any { RoomSearch.tier(it, keyword) == 0 }
            val action = KsSearchCachePolicy.cacheHitAction(
                ageMs = fetchStartedAt - cached.fetchedAtMs,
                depth = cached.depth, complete = cached.complete,
                hasExactHit = exact, hasAnyHit = ranked.isNotEmpty())
            android.util.Log.i("PureLiveNative",
                "searchNative site=快手 poolRooms=${cached.pool.size} " +
                    "phase=cache action=$action depth=${cached.depth} " +
                    "complete=${cached.complete} exact=$exact hits=${ranked.size}")
            if (action == KsSearchCachePolicy.CacheHitAction.USE)
                return ranked
            // DEEPEN/MISS fall through to a real search: answering
            // empty/fuzzy from a shallow pool hid live anchors.
        }
        // Deadline first: the category fetch (with its retry) is
        // part of the search the user waits for, so it draws from
        // the same 90s budget instead of preceding it.
        val deadline = SearchDeadlinePolicy.deadlineMs(
            fetchStartedAt, SearchDeadlinePolicy.KUAISHOU_BUDGET_MS)
        val token = SearchCallRegistry.newToken()
        val categories = try {
            SearchCallRegistry.withToken(token) {
                runCatching { Categories.fetch("快手") }
                    .recoverCatching { Categories.fetch("快手") }
                    .getOrThrow()
            }
        } catch (e: Exception) {
            SearchCallRegistry.clear(token); throw e
        }
        val exec = java.util.concurrent.Executors.newFixedThreadPool(16)
        // First source failure, for the empty-result rule below:
        // swallowing every board/native error made a partial
        // failure look exactly like "anchor not found".
        // Board failures only: author-search/home-sample errors
        // are tracked apart and never block caching or turn an
        // empty result into a thrown failure (see
        // KsSearchCachePolicy.decisionError).
        var firstError: Throwable? = null
        var firstAuxError: Throwable? = null
        // Between phases only: blocking board requests already in
        // flight cannot be un-sent, but a superseded search stops
        // deepening and never writes the cache.
        fun checkLatest() {
            if (!isLatest()) {
                SearchCallRegistry.cancel(token)
                throw java.util.concurrent
                    .CancellationException("搜索已被新搜索取代 seq=$seq")
            }
        }
        // boardFlags[i] marks a deterministic board task; aux
        // tasks (author search, home samples) may fail without
        // poisoning the cache/empty-result decisions.
        fun <T> parallel(
            tasks: List<() -> T>,
            boardFlags: List<Boolean> = List(tasks.size) { true },
        ): List<T> {
            val futs = tasks.map { t -> exec.submit<Result<T>> {
                SearchCallRegistry.withToken(token) {
                    runCatching { t() } } } }
            return futs.mapIndexedNotNull { i, fut ->
                val isBoard = boardFlags.getOrElse(i) { true }
                // Poll in slices: a superseded search aborts
                // its board calls instead of leaving ~50
                // requests running behind the new search.
                var result: Result<T>? = null
                while (result == null) {
                    if (!isLatest()) {
                        SearchCallRegistry.cancel(token)
                        throw java.util.concurrent
                            .CancellationException(
                                "搜索已被新搜索取代 seq=$seq")
                    }
                    val left = SearchDeadlinePolicy.remainingMs(
                        deadline, System.currentTimeMillis())
                    // Same rule as the other sites: finished
                    // boards past the deadline still count.
                    if (left <= 0 && !fut.isDone) {
                        SearchCallRegistry.cancel(token)
                        if (isBoard && firstError == null)
                            firstError =
                                IllegalStateException("快手搜索超时")
                        break
                    }
                    result = try {
                        if (fut.isDone) fut.get()
                        else fut.get(minOf(left, 500L),
                            TimeUnit.MILLISECONDS)
                    } catch (e: java.util.concurrent
                        .TimeoutException) {
                        null
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
                if (result == null) {
                    null
                } else {
                    val err = result.exceptionOrNull()
                    if (err != null) {
                        if (isBoard) {
                            if (firstError == null) firstError = err
                        } else if (firstAuxError == null) {
                            firstAuxError = err
                            android.util.Log.i("PureLiveNative",
                                "searchNative site=快手 auxSourceFailed err=${err.message}")
                        }
                    }
                    result.getOrNull()
                }
            }
        }
        fun board(cat: LiveCategory, page: Int): List<RoomSummary> {
            // One retry: overseas probes saw frequent dropped
            // connections that succeed immediately on retry. A
            // second failure propagates so parallel records it.
            return runCatching { Categories.rooms(cat, page) }
                .recoverCatching {
                    // A superseded/expired search must not fire a
                    // second round of board requests nobody waits
                    // for (they stack up and invite rate limits).
                    if (!isLatest() || SearchDeadlinePolicy.expired(
                            deadline, System.currentTimeMillis())) throw it
                    Categories.rooms(cat, page)
                }
                .getOrThrow()
        }
        fun finish(ranked: List<RoomSummary>): List<RoomSummary> {
            RoomSearch.emptyResultFailure(
                ranked.isEmpty(), listOf(firstError))?.let { throw it }
            return ranked
        }
        // Only the latest search writes the cache, and only a pool
        // fetched without any source failure; the timestamp is the
        // fetch start, not the (possibly much later) finish.
        fun writeCache(pool: List<RoomSummary>, depth: Int) {
            if (!isLatest()) return
            if (!KsSearchCachePolicy.shouldCache(
                    KsSearchCachePolicy.decisionError(firstError != null),
                    pool.isEmpty())) return
            ksPoolCache = KsPool(
                fetchedAtMs = fetchStartedAt, depth = depth,
                complete = KsSearchCachePolicy.isComplete(
                    depth, firstError != null),
                pool = pool)
        }
        try {
            val phase1 = parallel(
                categories.map { cat -> { board(cat, 1) } } +
                    listOf({ nativeSearch("快手", keyword) }),
                boardFlags = List(categories.size) { true } + false)
            val pool1 = RoomSearch.dedupe(phase1.flatten())
            val exact = pool1.any { RoomSearch.tier(it, keyword) == 0 }
            android.util.Log.i("PureLiveNative",
                "searchNative site=快手 poolRooms=${pool1.size} phase=1 exact=$exact")
            // Exact anchor found: answer now. Do not cache the
            // phase-1 pool -- it is only half the boards, and the
            // next keyword's anchor may live on page 2.
            if (exact) return RoomSearch.rank(pool1, keyword)
            checkLatest()
            if (SearchDeadlinePolicy.expired(
                    deadline, System.currentTimeMillis())) {
                if (pool1.isEmpty()) throw IllegalStateException("快手搜索超时")
                return finish(RoomSearch.rank(pool1, keyword))
            }
            val phase2 = parallel(
                categories.map { cat -> { board(cat, 2) } } +
                    (1..4).map { p -> { fetch("快手", p) } },
                boardFlags = List(categories.size) { true } +
                    List(4) { false })
            val pool = RoomSearch.dedupe(pool1 + phase2.flatten())
            android.util.Log.i("PureLiveNative",
                "searchNative site=快手 poolRooms=${pool.size} phase=2")
            if (pool.isEmpty()) throw IllegalStateException("快手分区列表为空")
            val ranked = RoomSearch.rank(pool, keyword)
            // Only an exact anchor match stops at phase 2: a
            // fuzzy-only hit used to return here and the exact
            // anchor on board page 3 was never reached.
            if (KsSearchCachePolicy.shouldStopAfterPhase2(
                    ranked.any { RoomSearch.tier(it, keyword) == 0 })) {
                // Depth-2 pool: cached with its depth so a later
                // empty/fuzzy hit deepens instead of trusting it.
                writeCache(pool, depth = 2)
                return ranked
            }
            checkLatest()
            if (SearchDeadlinePolicy.expired(
                    deadline, System.currentTimeMillis())) {
                // Out of budget: the fuzzy hits in hand still
                // answer (and cache at depth 2) instead of
                // throwing them away for a phase 3 that cannot run.
                if (ranked.isNotEmpty()) writeCache(pool, depth = 2)
                return finish(ranked)
            }
            // Phase 3 (2026-12-17 instability): a live anchor from
            // the random home sample can sit beyond board page 2,
            // giving nickname hits=0 -- or only fuzzy namesakes.
            // Deepen to board page 3 + more home samples instead
            // of answering empty/fuzzy.
            val phase3 = parallel(
                categories.map { cat -> { board(cat, 3) } } +
                    (5..12).map { p -> { fetch("快手", p) } },
                boardFlags = List(categories.size) { true } +
                    List(8) { false })
            val deep = RoomSearch.dedupe(pool + phase3.flatten())
            android.util.Log.i("PureLiveNative",
                "searchNative site=快手 poolRooms=${deep.size} phase=3")
            // finish first: an empty result with a source failure
            // throws, and that failed pool must not be cached as
            // if the anchor were proven absent.
            val deepRanked = finish(RoomSearch.rank(deep, keyword))
            writeCache(deep, depth = 3)
            return deepRanked
        } finally {
            exec.shutdownNow()
            SearchCallRegistry.clear(token)
        }
    }

    private fun bootstrapCookie(url: String): String = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { resp ->
            resp.headers("set-cookie").map { it.substringBefore(';') }
                .joinToString("; ")
        }
    }.getOrDefault("")

    private fun stripEm(s: String): String =
        s.replace(Regex("<[^>]*>"), "")

    private fun nativeSearchWithStatus(
        site: String, keyword: String,
    ): Pair<List<RoomSummary>, String> {
        if (site != "抖音") return nativeSearch(site, keyword) to "n/a"
        // Douyin native paging like the other sites: it used to
        // stop at page 1 (30 rows) even when the index answered
        // normally, burying an exact anchor on page 2/3. Login
        // wall / error status stops immediately (no extra signed
        // requests against the wall).
        var (rooms, status) = DouyinSearch.searchWithStatus(keyword, 1)
        var page = 1
        var prevCount = rooms.size
        while (status == "ok" && page < 3 &&
            NativeSearchPolicy.shouldFetchNextPage(site, prevCount,
                NativeSearchPolicy.hasExact(keyword,
                    rooms.map { it.nickname to it.title }),
                addedNew = true)) {
            page++
            val (next, nextStatus) =
                DouyinSearch.searchWithStatus(keyword, page)
            if (nextStatus != "ok" || next.isEmpty()) break
            val merged = (rooms + next)
                .distinctBy { it.site to it.roomId }
            if (merged.size == rooms.size) break
            prevCount = next.size
            rooms = merged
        }
        return rooms to status
    }

    private fun nativeSearch(site: String, keyword: String): List<RoomSummary> {
        val (rawFirst, first) = nativeSearchPage(site, keyword, 1)
        // Judge fullness on the RAW page: live filters dropping
        // >10 offline rows made a full 40-row page look short and
        // page 2 (with the target) was never fetched.
        if (!NativeSearchPolicy.shouldFetchSecondPage(site, rawFirst,
                NativeSearchPolicy.hasExact(keyword,
                    first.map { it.nickname to it.title }))) return first
        // Second-page failure propagates: swallowing it returned
        // fuzzy page-1 hits as a complete "success".
        val (rawSecond, second) = nativeSearchPage(site, keyword, 2)
        val merged = (first + second).distinctBy { it.site to it.roomId }
        // Page 3 under the same rule, judged on page 2's raw
        // fullness + exactness of everything so far + page 2
        // actually adding rooms (repeat-page sites stop here).
        if (!NativeSearchPolicy.shouldFetchNextPage(site, rawSecond,
                NativeSearchPolicy.hasExact(keyword,
                    merged.map { it.nickname to it.title }),
                addedNew = merged.size > first.size)) return merged
        val third = nativeSearchPage(site, keyword, 3).second
        return (merged + third).distinctBy { it.site to it.roomId }
    }

    private fun nativeSearchPage(
        site: String, keyword: String, page: Int,
    ): Pair<Int, List<RoomSummary>> {
        val kw = URLEncoder.encode(keyword, "UTF-8")
        return when (site) {
            "哔哩哔哩" -> {
                val cookie = bootstrapCookie("https://www.bilibili.com/")
                val json = getJson(
                    "https://api.bilibili.com/x/web-interface/search/type" +
                        "?context=&search_type=live&cover_type=user_cover" +
                        "&keyword=$kw&page=$page&page_size=40",
                    "https://search.bilibili.com/live?keyword=$kw", cookie)
                if (json.optInt("code", -1) != 0)
                    throw IllegalStateException("B站搜索接口错误")
                val list = json.optJSONObject("data")?.optJSONObject("result")
                    ?.optJSONArray("live_room")
                    ?: throw IllegalStateException("B站搜索接口错误")
                val rooms = (0 until list.length()).mapNotNull { i ->
                    val r = list.optJSONObject(i) ?: return@mapNotNull null
                    if (r.optInt("live_status") != 1) return@mapNotNull null
                    // Missing id field reads as 0; a "room 0" card
                    // only fails confusingly when tapped.
                    if (r.optLong("roomid") <= 0) return@mapNotNull null
                    RoomSummary(
                        site = site, roomId = r.optLong("roomid").toString(),
                        title = stripEm(r.optString("title")),
                        nickname = stripEm(r.optString("uname")),
                        viewers = r.optLong("online"),
                        cover = r.optString("cover").let {
                            if (it.startsWith("//")) "https:$it" else it.ifEmpty { null } },
                        avatar = r.optString("uface").let {
                            if (it.startsWith("//")) "https:$it" else it.ifEmpty { null } },
                    )
                }
                list.length() to rooms
            }
            "斗鱼" -> {
                val json = getJson(
                    "https://www.douyu.com/japi/search/api/searchShow" +
                        "?kw=$kw&page=$page&pageSize=40",
                    "https://www.douyu.com/search/")
                val list = json.optJSONObject("data")
                    ?.optJSONArray("relateShow")
                    ?: throw IllegalStateException("斗鱼搜索接口错误")
                val rooms = (0 until list.length()).mapNotNull { i ->
                    val r = list.optJSONObject(i) ?: return@mapNotNull null
                    if (r.optInt("isLive") != 1) return@mapNotNull null
                    if (r.optLong("rid") <= 0) return@mapNotNull null
                    RoomSummary(
                        site = site, roomId = r.optLong("rid").toString(),
                        title = r.optString("roomName"),
                        nickname = r.optString("nickName"),
                        viewers = r.optString("hot").toLongOrNull() ?: 0,
                        cover = r.optString("roomSrc").ifEmpty { null },
                        avatar = r.optString("avatar").ifEmpty { null },
                    )
                }
                list.length() to rooms
            }
            "虎牙" -> {
                val json = getJson(
                    "https://search.cdn.huya.com/?m=Search&do=getSearchContent" +
                        "&q=$kw&uid=0&v=4&typ=-5&livestate=0&rows=40&start=${(page - 1) * 40}",
                    "https://www.huya.com/")
                val docs = json.optJSONObject("response")?.optJSONObject("1")
                    ?.optJSONArray("docs")
                    ?: throw IllegalStateException("虎牙搜索接口错误")
                val rooms = (0 until docs.length()).mapNotNull { i ->
                    val r = docs.optJSONObject(i) ?: return@mapNotNull null
                    if (!r.optBoolean("gameLiveOn")) return@mapNotNull null
                    if (r.optLong("room_id") <= 0) return@mapNotNull null
                    val avatar = r.optString("game_avatarUrl180")
                        .replace("http://", "https://").ifEmpty { null }
                    RoomSummary(
                        site = site, roomId = r.optLong("room_id").toString(),
                        title = r.optString("live_intro"),
                        nickname = r.optString("game_nick"),
                        viewers = r.optLong("game_activityCount"),
                        cover = avatar, avatar = avatar,
                    )
                }
                docs.length() to rooms
            }
            "快手" -> {
                val cookie = bootstrapCookie("https://live.kuaishou.com/")
                val json = getJson(
                    "https://live.kuaishou.com/live_api/search/author" +
                        "?keyword=$kw&page=$page&lssid=",
                    "https://live.kuaishou.com/search?keyword=$kw", cookie)
                val list = json.optJSONObject("data")
                    ?.optJSONArray("list")
                    ?: throw IllegalStateException("快手搜索接口错误")
                val rooms = (0 until list.length()).mapNotNull { i ->
                    val r = list.optJSONObject(i) ?: return@mapNotNull null
                    // No living filter: kuaishou reports living=false
                    // even for rooms with playUrls (measured
                    // 2026-12-17, 48/48), so filtering on it would
                    // discard every real hit.
                    val id = RoomIdPolicy.cleanRoomId(r.optString("id"))
                    if (!RoomIdPolicy.isUsableRoomId(id)) return@mapNotNull null
                    RoomSummary(
                        site = site, roomId = id,
                        title = r.optString("name"),
                        nickname = r.optString("name"),
                        viewers = 0,
                        cover = r.optString("avatar").ifEmpty { null },
                        avatar = r.optString("avatar").ifEmpty { null },
                    )
                }
                list.length() to rooms
            }
            "抖音" -> DouyinSearch.search(keyword).let { it.size to it }
            else -> 0 to emptyList()
        }
    }

    private fun bilibili(page: Int): List<RoomSummary> {
        val json = getJson(
            "https://api.live.bilibili.com/room/v3/area/getRoomList" +
                "?platform=web&parent_area_id=0&cate_id=0&area_id=0&sort_type=online&page=$page&page_size=30",
            "https://live.bilibili.com/",
        )
        if (json.optInt("code", -1) != 0) throw IllegalStateException("列表接口错误")
        val list = json.optJSONObject("data")?.optJSONArray("list")
            ?: throw IllegalStateException("列表接口错误")
        return (0 until list.length()).mapNotNull { i ->
            val r = list.optJSONObject(i) ?: return@mapNotNull null
            if (r.optLong("roomid") <= 0) return@mapNotNull null
            RoomSummary(
                site = "哔哩哔哩", roomId = r.optLong("roomid").toString(),
                title = r.optString("title"), nickname = r.optString("uname"),
                viewers = r.optLong("online"),
                cover = r.optString("cover").ifEmpty { null }, avatar = r.optString("face").ifEmpty { null },
            )
        }
    }

    private fun huya(page: Int): List<RoomSummary> {
        val json = getJson(
            "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&page=$page",
            "https://www.huya.com/",
        )
        if (json.optInt("status", -1) != 200) throw IllegalStateException("列表接口错误")
        val datas = json.optJSONObject("data")?.optJSONArray("datas")
            ?: throw IllegalStateException("列表接口错误")
        return (0 until datas.length()).mapNotNull { i ->
            val r = datas.optJSONObject(i) ?: return@mapNotNull null
            val roomId = RoomIdPolicy.cleanRoomId(r.optString("profileRoom"))
                .ifEmpty { RoomIdPolicy.cleanRoomId(r.optString("privateHost")) }
            if (!RoomIdPolicy.isUsableRoomId(roomId)) return@mapNotNull null
            RoomSummary(
                site = "虎牙", roomId = roomId,
                title = r.optString("introduction"), nickname = r.optString("nick"),
                viewers = r.optString("totalCount").toLongOrNull() ?: 0,
                cover = r.optString("screenshot").replace("http://", "https://").ifEmpty { null }, avatar = r.optString("avatar180").replace("http://", "https://").ifEmpty { null },
            )
        }
    }

    private fun douyu(page: Int): List<RoomSummary> {
        val json = getJson(
            "https://www.douyu.com/gapi/rkc/directory/0_0/$page",
            "https://www.douyu.com/directory/all",
        )
        if (json.optInt("code", -1) != 0) throw IllegalStateException("列表接口错误")
        val rl = json.optJSONObject("data")?.optJSONArray("rl")
            ?: throw IllegalStateException("列表接口错误")
        return (0 until rl.length()).mapNotNull { i ->
            val r = rl.optJSONObject(i) ?: return@mapNotNull null
            if (r.optLong("rid") <= 0) return@mapNotNull null
            RoomSummary(
                site = "斗鱼", roomId = r.optLong("rid").toString(),
                title = r.optString("rn"), nickname = r.optString("nn"),
                viewers = r.optLong("ol"),
                cover = r.optString("rs16").ifEmpty { r.optString("rs1") }.ifEmpty { null }, avatar = r.optString("av").takeIf { it.isNotEmpty() }?.let { "https://apic.douyucdn.cn/upload/${it}_middle.jpg" },
            )
        }
    }

    private fun kuaishou(page: Int): List<RoomSummary> {
        val json = getJson(
            "https://live.kuaishou.com/live_api/home/list?page=$page&size=20",
            "https://live.kuaishou.com/",
        )
        val out = mutableListOf<RoomSummary>()
        val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        for (i in 0 until list.length()) {
            val groups = list.optJSONObject(i)?.optJSONArray("gameLiveInfo") ?: continue
            for (j in 0 until groups.length()) {
                val rooms = groups.optJSONObject(j)?.optJSONArray("liveInfo") ?: continue
                for (k in 0 until rooms.length()) {
                    val room = rooms.optJSONObject(k) ?: continue
                    val author = room.optJSONObject("author") ?: continue
                    val authorId = RoomIdPolicy.cleanRoomId(author.optString("id"))
                    if (!RoomIdPolicy.isUsableRoomId(authorId)) continue
                    out += RoomSummary(
                        site = "快手", roomId = authorId,
                        title = room.optString("caption").ifEmpty { author.optString("name") },
                        nickname = author.optString("name", authorId),
                        viewers = room.optString("watchingCount").toLongOrNull() ?: room.optLong("watchingCount"),
                        cover = room.optString("poster").ifEmpty { null }, avatar = author.optString("avatar").ifEmpty { null },
                        streamUrls = extractKsUrls(room),
                        danmakuId = RoomIdPolicy.cleanDanmakuId(
                            room.optString("liveStreamId")
                                .ifEmpty { room.optString("id") }),
                        qualities = Kuaishou.parseQualities(room),
                    )
                }
            }
        }
        return out.distinctBy { it.roomId }
    }
    fun extractKsUrls(room: JSONObject): List<String> {
        val urls = mutableListOf<String>()
        val playUrls = room.optJSONArray("playUrls") ?: return urls
        // Prefer highest quality last representations first: collect reversed
        for (i in 0 until playUrls.length()) {
            val reps = playUrls.optJSONObject(i)?.optJSONObject("adaptationSet")?.optJSONArray("representation") ?: continue
            for (j in reps.length() - 1 downTo 0) {
                val rep = reps.optJSONObject(j) ?: continue
                if (rep.optBoolean("hidden", false)) continue
                val u = rep.optString("url")
                if (u.startsWith("http") && u !in urls) urls += u
            }
        }
        return urls
    }

    private fun douyin(page: Int): List<RoomSummary> {
        // Anonymous ttwid cookie then unsigned webcast/feed (verified 2026-12-15)
        val cookieReq = Request.Builder().url("https://live.douyin.com/?from_nav=1")
            .header("User-Agent", UA).build()
        val cookie = runCatching {
            client.newCall(cookieReq).execute().use { resp ->
                resp.headers("set-cookie").map { it.substringBefore(';') }.joinToString("; ")
            }
        }.getOrDefault("")
        val req = Request.Builder()
            .url("https://live.douyin.com/webcast/feed/?aid=6383&app_name=douyin_web&need_map=1&is_draw=1&inner_from_drawer=0&enter_source=web_homepage_hot_web_live_card&source_key=web_homepage_hot_web_live_card")
            .header("User-Agent", UA).header("Referer", "https://live.douyin.com/")
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }.build()
        val json = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("抖音列表 HTTP ${resp.code}")
            JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
        }
        val data = json.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<RoomSummary>()
        for (i in 0 until data.length()) {
            val env = data.optJSONObject(i) ?: continue
            val room = env.optJSONObject("data") ?: env.optJSONObject("room") ?: continue
            val owner = room.optJSONObject("owner") ?: continue
            val webRid = RoomIdPolicy.douyinWebRid(listOf(
                owner.optString("web_rid"), env.optString("web_rid")))
            if (!RoomIdPolicy.isUsableRoomId(webRid)) continue
            val cover = room.optJSONObject("cover")?.optJSONArray("url_list")?.optString(0)?.ifEmpty { null }
            val avatar = owner.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0)?.ifEmpty { null }
            val urls = mutableListOf<String>()
            val su = room.optJSONObject("stream_url")
            // Prefer HD1/FULL_HD1 order as returned, flv first then hls
            for (key in listOf("hls_pull_url_map", "flv_pull_url")) { // HLS first: HEVC-in-FLV black-screens in Media3
                val map = su?.optJSONObject(key) ?: continue
                val keys = map.keys().asSequence().toList()
                // Shared fetch rank: ORIGIN is highest, not last;
                // case-insensitive so "origin" ranks the same.
                val ordered = keys.sortedByDescending {
                    DouyinQualityLadder.rank(it) }
                for (k in ordered) { val u = map.optString(k); if (u.startsWith("http") && u !in urls) urls += u }
            }
            out += RoomSummary("抖音", webRid, room.optString("title"),
                owner.optString("nickname"), room.optLong("user_count"), cover, avatar, urls,
                danmakuId = RoomIdPolicy.cleanDanmakuId(room.optString("id_str")),
                qualities = DouyinQualityLadder.fromStreamUrl(su))
        }
        return out.distinctBy { it.roomId }
    }
}

data class LiveCategory(val site: String, val id: String, val name: String, val pic: String?, val parentId: String = "0", val parentName: String = "")

/** Public unsigned category endpoints, verified live 2026-12-15. */
object Categories {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().addInterceptor(SearchCancelInterceptor)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    private fun getJson(url: String, referer: String, cookie: String = ""): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", referer)
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }.build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
        }
    }

    // Douyin SSR pages (homepage + /category/<id>) embed their state as an
    // escaped JS string inside HTML; parsing them needs only the anonymous
    // ttwid cookie. Category rooms come from /category/<id> with no a_bogus
    // signing at all (verified live 2026-12-17: partition/detail/room/v2/
    // returns an empty 200 without a_bogus, while the SSR page carries the
    // same roomsData including stream URLs and quality maps).
    @Volatile private var douyinHomeCookie: String = ""
    @Volatile private var douyinHomeCookieAtMs: Long = 0L
    private val douyinCookieLock = Any()

    private fun douyinGet(url: String, refreshCookie: Boolean = false): String {
        // TTL: a risk-controlled cookie otherwise poisoned every
        // category for the whole process (empty roomsData read
        // as "该分区暂无直播", pull-refresh reused it).
        // Single-flight refresh: parallel category-pool requests
        // on an expired cookie used to all refresh at once and
        // overwrite each other (and multiply risk-control hits).
        // Recheck inside the lock so waiters reuse the fresh one;
        // an explicit refreshCookie still forces one refresh.
        val cookieAtEntry = douyinHomeCookieAtMs
        if (refreshCookie || douyinHomeCookie.isEmpty() ||
            !DouyinCategoryCookiePolicy.cookieFresh(
                douyinHomeCookieAtMs, System.currentTimeMillis())) {
            synchronized(douyinCookieLock) {
                val refreshedMeanwhile =
                    douyinHomeCookieAtMs != cookieAtEntry &&
                        DouyinCategoryCookiePolicy.cookieFresh(
                            douyinHomeCookieAtMs,
                            System.currentTimeMillis())
                if (!refreshedMeanwhile) {
                    val cookieReq = Request.Builder()
                        .url("https://live.douyin.com/?from_nav=1")
                        .header("User-Agent", UA).build()
                    client.newCall(cookieReq).execute().use { resp ->
                        val cookies = resp.headers("set-cookie")
                            .map { it.substringBefore(';') }
                            .filter { it.startsWith("ttwid=") || it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
                        if (cookies.isNotEmpty()) {
                            douyinHomeCookie = cookies.joinToString("; ")
                            douyinHomeCookieAtMs =
                                System.currentTimeMillis()
                        }
                    }
                }
            }
        }
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://live.douyin.com/")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply { if (douyinHomeCookie.isNotEmpty()) header("Cookie", douyinHomeCookie) }
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("抖音请求 HTTP ${resp.code}")
            return resp.body?.string() ?: throw IllegalStateException("空响应")
        }
    }

    /** Unescape the SSR JS blob from the first `\"key\":` marker and return the balanced value. */
    private fun extractEscapedJson(html: String, key: String): String? {
        val marker = "\\\"$key\\\":"
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val unescaped = SsrUnescapePolicy.singlePass(html.substring(idx))
        val k = unescaped.indexOf("\"$key\":")
        if (k < 0) return null
        var start = k + key.length + 3
        while (start < unescaped.length && unescaped[start] != '{' && unescaped[start] != '[') start++
        if (start >= unescaped.length) return null
        val open = unescaped[start]
        val close = if (open == '{') '}' else ']'
        var depth = 0; var inStr = false; var esc = false
        for (j in start until unescaped.length) {
            val c = unescaped[j]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') inStr = false
            } else when (c) {
                '"' -> inStr = true
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return unescaped.substring(start, j + 1)
                }
            }
        }
        return null
    }

    private fun parseDouyinViewers(room: JSONObject): Long {
        val direct = room.optLong("user_count")
        if (direct > 0) return direct
        val stats = room.optJSONObject("stats") ?: return 0L
        val total = stats.optLong("total_user")
        if (total > 0) return total
        // categorynew SSR only carries display strings like "10万+".
        val text = stats.optString("user_count_str").ifEmpty { stats.optString("total_user_str") }
        val num = text.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return 0L
        return (num * when {
            text.contains("亿") -> 100_000_000.0
            text.contains("万") -> 10_000.0
            else -> 1.0
        }).toLong()
    }

    private fun parseDouyinSsrRoom(item: JSONObject?): RoomSummary? {
        if (item == null) return null
        val room = item.optJSONObject("room") ?: return null
        val owner = room.optJSONObject("owner")
        val webRid = RoomIdPolicy.douyinWebRid(listOf(
            item.optString("web_rid"),
            owner?.optString("web_rid").orEmpty()))
        if (!RoomIdPolicy.isUsableRoomId(webRid)) return null
        val cover = room.optJSONObject("cover")?.optJSONArray("url_list")?.optString(0)?.ifEmpty { null }
            ?: item.optString("cover").ifEmpty { null }
        val avatar = owner?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0)?.ifEmpty { null }
            ?: item.optString("avatar").ifEmpty { null }
        val su = room.optJSONObject("stream_url")
        val urls = mutableListOf<String>()
        for (key in listOf("hls_pull_url_map", "flv_pull_url")) { // HLS first: HEVC-in-FLV black-screens in Media3
            val map = su?.optJSONObject(key) ?: continue
            val keys = map.keys().asSequence().toList()
            val ordered = keys.sortedByDescending {
                DouyinQualityLadder.rank(it) }
            for (k in ordered) { val u = map.optString(k); if (u.startsWith("http") && u !in urls) urls += u }
        }
        return RoomSummary(
            site = "抖音", roomId = webRid,
            title = room.optString("title"),
            nickname = owner?.optString("nickname").orEmpty(),
            viewers = parseDouyinViewers(room),
            cover = cover, avatar = avatar,
            streamUrls = urls,
            danmakuId = RoomIdPolicy.cleanDanmakuId(room.optString("id_str")),
            qualities = DouyinQualityLadder.fromStreamUrl(su),
            category = item.optString("tag_name"),
        )
    }

    fun fetch(site: String): List<LiveCategory> = when (site) {
        "哔哩哔哩" -> {
            val json = getJson("https://api.live.bilibili.com/room/v1/Area/getList", "https://live.bilibili.com/")
            // Business code, like the hot list: HTTP 200 + risk
            // JSON used to render as a silently empty category page.
            if (json.optInt("code", -1) != 0)
                throw IllegalStateException("分区接口错误 code=${json.optInt("code", -1)}")
            val out = mutableListOf<LiveCategory>()
            val data = json.optJSONArray("data")
                ?: throw IllegalStateException("分区接口错误")
            for (i in 0 until data.length()) {
                val parent = data.optJSONObject(i) ?: continue
                val subs = parent.optJSONArray("list") ?: continue
                for (j in 0 until subs.length()) {
                    val s = subs.optJSONObject(j) ?: continue
                    if (!RoomIdPolicy.isUsableRoomId(s.optString("id")) ||
                        s.optString("name").isBlank()) continue
                    out += LiveCategory(site, RoomIdPolicy.cleanRoomId(s.optString("id")), s.optString("name"),
                        s.optString("pic").ifEmpty { null }, parent.optString("id").trim(), parent.optString("name"))
                }
            }
            out
        }
        "斗鱼" -> {
            val json = getJson("https://m.douyu.com/api/cate/list", "https://www.douyu.com/")
            if (json.has("code") && json.optInt("code", -1) != 0)
                throw IllegalStateException("分区接口错误 code=${json.optInt("code", -1)}")
            val out = mutableListOf<LiveCategory>()
            val cate1Names = mutableMapOf<String, String>()
            val cate1 = json.optJSONObject("data")?.optJSONArray("cate1Info")
            if (cate1 != null) for (i in 0 until cate1.length()) {
                val c = cate1.optJSONObject(i) ?: continue
                cate1Names[c.optLong("cate1Id").toString()] = c.optString("cate1Name")
            }
            val cate2 = json.optJSONObject("data")?.optJSONArray("cate2Info")
                ?: throw IllegalStateException("分区接口错误")
            for (i in 0 until cate2.length()) {
                val c = cate2.optJSONObject(i) ?: continue
                if (c.optLong("cate2Id") <= 0 ||
                    c.optString("cate2Name").isBlank()) continue
                out += LiveCategory(site, c.optLong("cate2Id").toString(), c.optString("cate2Name"),
                    c.optString("pic").ifEmpty { null }, c.optLong("cate1Id").toString(),
                    cate1Names[c.optLong("cate1Id").toString()] ?: "其他")
            }
            out
        }
        "虎牙" -> {
            val json = getJson("https://www.huya.com/cache.php?m=Game&do=getGameList", "https://www.huya.com/")
            val list = json.optJSONArray("gameList") ?: return emptyList()
            // bussType is huya's first-level grouping (official nav):
            // 1 网游竞技 / 2 单机热游 / 3 手游休闲 / 8 娱乐天地
            val parents = mapOf(1 to "网游竞技", 2 to "单机热游", 3 to "手游休闲", 8 to "娱乐天地")
            (0 until list.length()).mapNotNull { i ->
                val g = list.optJSONObject(i) ?: return@mapNotNull null
                if (g.optInt("isHide") == 1 || g.optLong("gid") <= 0 ||
                    g.optString("gameFullName").isBlank())
                    return@mapNotNull null
                val buss = g.optInt("bussType")
                LiveCategory(site, g.optLong("gid").toString(), g.optString("gameFullName"),
                    g.optString("imgUrl").replace("http://", "https://").ifEmpty { null },
                    buss.toString(), parents[buss] ?: "其他")
            }
        }
        "快手" -> {
            val json = getJson("https://live.kuaishou.com/live_api/category/data", "https://live.kuaishou.com/")
            val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
            (0 until list.length()).mapNotNull { i ->
                val c = list.optJSONObject(i) ?: return@mapNotNull null
                if (!RoomIdPolicy.isUsableRoomId(c.optString("id")) ||
                    c.optString("name").isBlank()) return@mapNotNull null
                LiveCategory(site, RoomIdPolicy.cleanRoomId(c.optString("id")), c.optString("name"),
                    c.optString("poster").ifEmpty { null },
                    c.optString("categoryName").ifEmpty { "其他" },
                    c.optString("categoryName").ifEmpty { "其他" })
            }
        }
        "抖音" -> {
            val html = douyinGet("https://live.douyin.com/?from_nav=1", refreshCookie = true)
            val raw = extractEscapedJson(html, "categoryData")
                ?: throw IllegalStateException("抖音分区解析失败")
            val arr = JSONArray(raw)
            val out = mutableListOf<LiveCategory>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val p = item.optJSONObject("partition") ?: continue
                val pid = p.optString("id_str"); val pname = p.optString("title")
                if (pid.isEmpty() || pname.isEmpty()) continue
                // Official categorynew route is /categorynew/<type>_<id>
                // (e.g. 4_103 游戏, 1_1010045 王者荣耀); the old
                // /category/<id> page serves generic recommendations,
                // not the partition's rooms. Keep type in the id.
                val pKey = "${p.optInt("type", 4)}_$pid"
                out += LiveCategory(site, pKey, pname, null, pKey, pname)
                val subs = item.optJSONArray("sub_partition")
                if (subs != null) for (j in 0 until subs.length()) {
                    val sp = subs.optJSONObject(j)?.optJSONObject("partition") ?: continue
                    val sid = sp.optString("id_str"); if (sid.isEmpty()) continue
                    out += LiveCategory(site, "${sp.optInt("type", 1)}_$sid",
                        sp.optString("title"), null, pKey, pname)
                }
            }
            out
        }
        else -> emptyList()
    }

    fun rooms(category: LiveCategory, page: Int = 1): List<RoomSummary> = when (category.site) {
        "哔哩哔哩" -> {
            val json = getJson(
                "https://api.live.bilibili.com/room/v3/area/getRoomList?platform=web" +
                    "&parent_area_id=${category.parentId}&area_id=${category.id}&sort_type=online&page=$page&page_size=30",
                "https://live.bilibili.com/")
            if (json.optInt("code", -1) != 0)
                throw IllegalStateException("分区接口错误 code=${json.optInt("code", -1)}")
            val list = json.optJSONObject("data")?.optJSONArray("list")
                ?: throw IllegalStateException("分区接口错误")
            (0 until list.length()).mapNotNull { i ->
                val r = list.optJSONObject(i) ?: return@mapNotNull null
                // Same rule as hot/search: missing id reads as 0 and
                // a "room 0" card only fails confusingly when tapped.
                if (r.optLong("roomid") <= 0) return@mapNotNull null
                RoomSummary(category.site, r.optLong("roomid").toString(), r.optString("title"),
                    r.optString("uname"), r.optLong("online"),
                    r.optString("cover").ifEmpty { null }, r.optString("face").ifEmpty { null })
            }
        }
        "斗鱼" -> {
            val json = getJson(
                "https://www.douyu.com/gapi/rkc/directory/mixList/2_${category.id}/$page",
                "https://www.douyu.com/directory/all")
            if (json.optInt("code", -1) != 0)
                throw IllegalStateException("分区接口错误 code=${json.optInt("code", -1)}")
            val rl = json.optJSONObject("data")?.optJSONArray("rl")
                ?: throw IllegalStateException("分区接口错误")
            (0 until rl.length()).mapNotNull { i ->
                val r = rl.optJSONObject(i) ?: return@mapNotNull null
                if (r.optLong("rid") <= 0) return@mapNotNull null
                RoomSummary(category.site, r.optLong("rid").toString(), r.optString("rn"),
                    r.optString("nn"), r.optLong("ol"),
                    r.optString("rs16").ifEmpty { r.optString("rs1") }.ifEmpty { null }, r.optString("av").takeIf { it.isNotEmpty() }?.let { "https://apic.douyucdn.cn/upload/${it}_middle.jpg" })
            }
        }
        "虎牙" -> {
            val json = getJson(
                "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&gameId=${category.id}&page=$page",
                "https://www.huya.com/")
            if (json.optInt("status", -1) != 200)
                throw IllegalStateException("分区接口错误 status=${json.optInt("status", -1)}")
            val datas = json.optJSONObject("data")?.optJSONArray("datas")
                ?: throw IllegalStateException("分区接口错误")
            (0 until datas.length()).mapNotNull { i ->
                val r = datas.optJSONObject(i) ?: return@mapNotNull null
                val roomId = RoomIdPolicy.cleanRoomId(r.optString("profileRoom"))
                    .ifEmpty { RoomIdPolicy.cleanRoomId(r.optString("privateHost")) }
                if (!RoomIdPolicy.isUsableRoomId(roomId)) return@mapNotNull null
                RoomSummary(category.site, roomId, r.optString("introduction"), r.optString("nick"),
                    r.optString("totalCount").toLongOrNull() ?: 0,
                    r.optString("screenshot").replace("http://", "https://").ifEmpty { null },
                    r.optString("avatar180").replace("http://", "https://").ifEmpty { null })
            }
        }
        "快手" -> {
            val api = if (category.id.length < 7)
                "https://live.kuaishou.com/live_api/gameboard/list"
            else "https://live.kuaishou.com/live_api/non-gameboard/list"
            // non-gameboard ignores page; it paginates by cursor
            // (verified 2026-12-21: page=2 repeats page=1).
            var url = "$api?filterType=0&pageSize=20&gameId=${category.id}&page=$page"
            if (category.id.length >= 7 && page > 1) {
                var cursor = ""
                repeat(page - 1) {
                    // Cursor is a decoded JSON value: encode it
                    // for the query string (a raw &/#/+/%/space
                    // truncated or re-meaned the parameter).
                    val prev = getJson(url + if (cursor.isEmpty()) ""
                        else "&cursor=" + URLEncoder.encode(cursor, "UTF-8")
                            .replace("+", "%20"),
                        "https://live.kuaishou.com/")
                    val next = prev.optJSONObject("data")
                        ?.optString("cursor").orEmpty()
                    // Empty or repeating cursor mid-walk: the
                    // bare URL repeats page 1 (non-gameboard
                    // ignores page), so continuing would return
                    // page 2 dressed as page N and the UI would
                    // call it end-of-list. Stop as end instead.
                    if (next.isEmpty() || next == cursor)
                        return emptyList()
                    cursor = next
                }
                url += "&cursor=" + URLEncoder.encode(cursor, "UTF-8")
                    .replace("+", "%20")
            }
            val json = getJson(url, "https://live.kuaishou.com/")
            val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
            (0 until list.length()).mapNotNull { i ->
                val r = list.optJSONObject(i) ?: return@mapNotNull null
                val author = r.optJSONObject("author") ?: return@mapNotNull null
                val authorId = RoomIdPolicy.cleanRoomId(author.optString("id"))
                if (!RoomIdPolicy.isUsableRoomId(authorId)) return@mapNotNull null
                RoomSummary(category.site, authorId, r.optString("caption").ifEmpty { author.optString("name") },
                    author.optString("name", authorId), r.optString("watchingCount").toLongOrNull() ?: r.optLong("watchingCount"),
                    r.optString("poster").ifEmpty { null }, author.optString("avatar").ifEmpty { null }, RoomList.extractKsUrls(r),
                    danmakuId = RoomIdPolicy.cleanDanmakuId(
                        r.optString("liveStreamId").ifEmpty { r.optString("id") }),
                    qualities = Kuaishou.parseQualities(r))
            }
        }
        "抖音" -> {
            // Official SSR categorynew page: rooms actually filtered by
            // partition (tag_name matches), no a_bogus needed.
            val offset = ((page - 1).coerceAtLeast(0)) * 15
            val key = if (category.id.contains('_')) category.id
                else "${if (category.id.length <= 3) 4 else 1}_${category.id}"
            val url = "https://live.douyin.com/categorynew/$key" +
                if (page > 1) "?offset=$offset" else ""
            var html = douyinGet(url)
            var raw = extractEscapedJson(html, "roomsData")
            var retried = false
            if (raw == null) {
                // Cookie may have gone stale: refresh once and retry.
                retried = true
                html = douyinGet(url, refreshCookie = true)
                raw = extractEscapedJson(html, "roomsData") ?: return emptyList()
            }
            var arr = JSONObject(raw).optJSONArray("data")
            if (DouyinCategoryCookiePolicy.shouldRetryEmpty(
                    arr == null || arr.length() == 0, retried)) {
                // Parsed but empty: a risk-controlled cookie
                // serves empty roomsData, indistinguishable from
                // a genuinely empty category until one fresh-
                // cookie retry says otherwise.
                html = douyinGet(url, refreshCookie = true)
                val retryRaw = extractEscapedJson(html, "roomsData")
                val retryArr = retryRaw?.let {
                    JSONObject(it).optJSONArray("data") }
                if (retryArr != null && retryArr.length() > 0) arr = retryArr
            }
            val arr2 = arr ?: return emptyList()
            val tags = (0 until arr2.length()).mapNotNull { i ->
                arr2.optJSONObject(i)?.optString("tag_name")?.ifEmpty { null }
            }.distinct().take(5)
            val rooms = (0 until arr2.length()).mapNotNull { i -> parseDouyinSsrRoom(arr2.optJSONObject(i)) }
            Log.i("PureLiveNative",
                "douyinCategoryRooms id=$key name=${category.name} page=$page rooms=${rooms.size} tags=$tags")
            rooms
        }
        else -> emptyList()
    }
}

/**
 * Douyin quality ladder from the feed's pull-url maps, pure so it is
 * JVM unit-testable. HLS before FLV within each quality: douyin FLV
 * carries HEVC, which Media3 cannot decode (black screen), so FLV is
 * only a last-resort line for that quality.
 */
object DouyinQualities {
    fun fromMaps(hls: Map<String, String>, flv: Map<String, String>): List<QualityOption> {
        // Delegate to the shared ladder so legacy map keys
        // (FULL_HD1/HD1/SD2/SD1) and sdk_key keys
        // (origin/hd/sd/ld) canonicalise into ONE Chinese tier
        // each instead of duplicate English+Chinese menu rows.
        val streamUrl = org.json.JSONObject()
            .put("hls_pull_url_map", org.json.JSONObject(hls))
            .put("flv_pull_url", org.json.JSONObject(flv))
        return DouyinQualityLadder.fromStreamUrl(streamUrl)
    }
}
