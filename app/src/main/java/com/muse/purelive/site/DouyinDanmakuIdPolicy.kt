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
        if (isUsable(fromStr)) return fromStr
        return if (id > 0L) id.toString() else ""
    }

    // All-zero ("00") and non-numeric ids connected to a bogus room
    // and reconnect-looped; the danmaku room id is numeric.
    fun isUsable(roomId: String): Boolean {
        val t = roomId.trim()
        return t.isNotEmpty() && t.all { it.isDigit() } && t.any { it != '0' }
    }
}
