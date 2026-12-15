package com.muse.purelive.site

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RoomSummary(
    val site: String,
    val roomId: String,
    val title: String,
    val nickname: String,
    val viewers: Long,
    val cover: String?,
    val avatar: String? = null,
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
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    val sites = listOf("哔哩哔哩", "斗鱼", "虎牙", "抖音", "快手")

    fun fetch(site: String, page: Int = 1): List<RoomSummary> = when (site) {
        "哔哩哔哩" -> bilibili(page)
        "虎牙" -> huya(page)
        "斗鱼" -> douyu(page)
        "快手" -> kuaishou(page)
        else -> throw IllegalArgumentException("不支持的站点")
    }

    private fun getJson(url: String, referer: String): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", referer).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
        }
    }

    private fun bilibili(page: Int): List<RoomSummary> {
        val json = getJson(
            "https://api.live.bilibili.com/room/v3/area/getRoomList" +
                "?platform=web&parent_area_id=0&cate_id=0&area_id=0&sort_type=online&page=$page&page_size=30",
            "https://live.bilibili.com/",
        )
        if (json.optInt("code", -1) != 0) throw IllegalStateException("列表接口错误")
        val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val r = list.optJSONObject(i) ?: return@mapNotNull null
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
        val datas = json.optJSONObject("data")?.optJSONArray("datas") ?: return emptyList()
        return (0 until datas.length()).mapNotNull { i ->
            val r = datas.optJSONObject(i) ?: return@mapNotNull null
            val roomId = r.optString("privateHost").ifEmpty { return@mapNotNull null }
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
        val rl = json.optJSONObject("data")?.optJSONArray("rl") ?: return emptyList()
        return (0 until rl.length()).mapNotNull { i ->
            val r = rl.optJSONObject(i) ?: return@mapNotNull null
            RoomSummary(
                site = "斗鱼", roomId = r.optLong("rid").toString(),
                title = r.optString("rn"), nickname = r.optString("nn"),
                viewers = r.optLong("ol"),
                cover = r.optString("rs1").ifEmpty { null }, avatar = r.optString("av").ifEmpty { null },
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
                    val authorId = author.optString("id").ifEmpty { continue }
                    out += RoomSummary(
                        site = "快手", roomId = authorId,
                        title = room.optString("caption").ifEmpty { room.optString("title") },
                        nickname = author.optString("name", authorId),
                        viewers = room.optLong("watchingCount"),
                        cover = room.optString("poster").ifEmpty { null }, avatar = author.optString("avatar").ifEmpty { null },
                    )
                }
            }
        }
        return out.distinctBy { it.roomId }
    }
}

data class LiveCategory(val site: String, val id: String, val name: String, val pic: String?, val parentId: String = "0")

/** Public unsigned category endpoints, verified live 2026-12-15. */
object Categories {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    private fun getJson(url: String, referer: String): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", referer).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("请求失败 HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: throw IllegalStateException("空响应"))
        }
    }

    fun fetch(site: String): List<LiveCategory> = when (site) {
        "哔哩哔哩" -> {
            val json = getJson("https://api.live.bilibili.com/room/v1/Area/getList", "https://live.bilibili.com/")
            val out = mutableListOf<LiveCategory>()
            val data = json.optJSONArray("data") ?: return emptyList()
            for (i in 0 until data.length()) {
                val parent = data.optJSONObject(i) ?: continue
                val subs = parent.optJSONArray("list") ?: continue
                for (j in 0 until subs.length()) {
                    val s = subs.optJSONObject(j) ?: continue
                    out += LiveCategory(site, s.optString("id"), s.optString("name"),
                        s.optString("pic").ifEmpty { null }, parent.optString("id"))
                }
            }
            out
        }
        "斗鱼" -> {
            val json = getJson("https://m.douyu.com/api/cate/list", "https://www.douyu.com/")
            val out = mutableListOf<LiveCategory>()
            val cate2 = json.optJSONObject("data")?.optJSONArray("cate2Info") ?: return emptyList()
            for (i in 0 until cate2.length()) {
                val c = cate2.optJSONObject(i) ?: continue
                out += LiveCategory(site, c.optLong("cate2Id").toString(), c.optString("cate2Name"),
                    c.optString("pic").ifEmpty { null }, c.optLong("cate1Id").toString())
            }
            out
        }
        "虎牙" -> {
            val json = getJson("https://www.huya.com/cache.php?m=Game&do=getGameList", "https://www.huya.com/")
            val list = json.optJSONArray("gameList") ?: return emptyList()
            (0 until minOf(list.length(), 60)).mapNotNull { i ->
                val g = list.optJSONObject(i) ?: return@mapNotNull null
                LiveCategory(site, g.optLong("gid").toString(), g.optString("gameFullName"),
                    g.optString("imgUrl").replace("http://", "https://").ifEmpty { null })
            }
        }
        "快手" -> {
            val json = getJson("https://live.kuaishou.com/live_api/category/data", "https://live.kuaishou.com/")
            val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
            (0 until list.length()).mapNotNull { i ->
                val c = list.optJSONObject(i) ?: return@mapNotNull null
                LiveCategory(site, c.optString("id"), c.optString("name"),
                    c.optString("poster").ifEmpty { null })
            }
        }
        else -> emptyList()
    }

    fun rooms(category: LiveCategory, page: Int = 1): List<RoomSummary> = when (category.site) {
        "哔哩哔哩" -> {
            val json = getJson(
                "https://api.live.bilibili.com/room/v3/area/getRoomList?platform=web" +
                    "&parent_area_id=${category.parentId}&area_id=${category.id}&sort_type=online&page=$page&page_size=30",
                "https://live.bilibili.com/")
            val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
            (0 until list.length()).mapNotNull { i ->
                val r = list.optJSONObject(i) ?: return@mapNotNull null
                RoomSummary(category.site, r.optLong("roomid").toString(), r.optString("title"),
                    r.optString("uname"), r.optLong("online"),
                    r.optString("cover").ifEmpty { null }, r.optString("face").ifEmpty { null })
            }
        }
        "斗鱼" -> {
            val json = getJson(
                "https://www.douyu.com/gapi/rkc/directory/mixList/2_${category.id}/$page",
                "https://www.douyu.com/directory/all")
            val rl = json.optJSONObject("data")?.optJSONArray("rl") ?: return emptyList()
            (0 until rl.length()).mapNotNull { i ->
                val r = rl.optJSONObject(i) ?: return@mapNotNull null
                RoomSummary(category.site, r.optLong("rid").toString(), r.optString("rn"),
                    r.optString("nn"), r.optLong("ol"),
                    r.optString("rs1").ifEmpty { null }, r.optString("av").ifEmpty { null })
            }
        }
        "虎牙" -> {
            val json = getJson(
                "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&gameId=${category.id}&page=$page",
                "https://www.huya.com/")
            val datas = json.optJSONObject("data")?.optJSONArray("datas") ?: return emptyList()
            (0 until datas.length()).mapNotNull { i ->
                val r = datas.optJSONObject(i) ?: return@mapNotNull null
                val roomId = r.optString("privateHost").ifEmpty { return@mapNotNull null }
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
            val json = getJson("$api?filterType=0&pageSize=20&gameId=${category.id}&page=$page",
                "https://live.kuaishou.com/")
            val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
            (0 until list.length()).mapNotNull { i ->
                val r = list.optJSONObject(i) ?: return@mapNotNull null
                val author = r.optJSONObject("author") ?: return@mapNotNull null
                val authorId = author.optString("id").ifEmpty { return@mapNotNull null }
                RoomSummary(category.site, authorId, r.optString("caption"),
                    author.optString("name", authorId), r.optLong("watchingCount"),
                    r.optString("poster").ifEmpty { null }, author.optString("avatar").ifEmpty { null })
            }
        }
        else -> emptyList()
    }
}
