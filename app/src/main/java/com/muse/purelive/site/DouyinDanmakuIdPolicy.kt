package com.muse.purelive.site

/**
 * Pure normalization for douyin's numeric danmaku room id.
 * A payload without id_str/id produced "0" (optLong default), which
 * passed every isNotEmpty check and connected danmaku to room 0,
 * reconnecting forever. Missing/non-positive ids are empty, and
 * callers then skip danmaku with an explicit status instead.
 */
object DouyinDanmakuIdPolicy {
    fun normalize(idStr: String, id: Long): String {
        val fromStr = idStr.trim()
        if (fromStr.isNotEmpty() && fromStr != "0") return fromStr
        return if (id > 0L) id.toString() else ""
    }

    fun isUsable(roomId: String): Boolean =
        roomId.isNotBlank() && roomId.trim() != "0"
}
