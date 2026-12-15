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

    val sites = listOf("哔哩哔哩", "虎牙", "斗鱼", "快手")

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
                cover = r.optString("cover").ifEmpty { null },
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
                cover = r.optString("screenshot").replace("http://", "https://").ifEmpty { null },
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
                cover = r.optString("rs1").ifEmpty { null },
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
                        cover = room.optString("poster").ifEmpty { null },
                    )
                }
            }
        }
        return out.distinctBy { it.roomId }
    }
}
