package com.muse.purelive.site

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DouyinSearchTest {
    @Test fun parsesNestedLiveSearchItem() {
        val room = JSONObject()
            .put("id_str", "700123456")
            .put("title", "测试直播间")
            .put("owner", JSONObject().put("web_rid", "test-room").put("nickname", "测试主播"))
        val raw = JSONObject().put("room", room)
        val lives = JSONObject().put("rawdata", raw.toString())
        val item = JSONObject().put("lives", lives)
        val rooms = DouyinSearch.parseForTest(JSONArray().put(item))
        assertEquals(1, rooms.size)
        assertEquals("test-room", rooms[0].roomId)
        assertEquals("测试主播", rooms[0].nickname)
        assertEquals("测试直播间", rooms[0].title)
    }
}
