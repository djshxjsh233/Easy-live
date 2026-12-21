package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class DouyinHtmlApiTest {
    @Test fun `enter api url locks official field set`() {
        // 1:1 vs official page JS 2026-12-21: c() params +
        // common browser params (incl. os_name/os_version) +
        // prefetch version_code/enter_type; aid/app_name/
        // live_id/language/device_platform/enter_from are
        // load-bearing for anonymous visitors (bare c() shape
        // answers empty, probe verified).
        val url = Douyin.enterApiUrl("631001231211")
        val keys = url.substringAfter('?').split('&')
            .map { it.substringBefore('=') }
        assertEquals(
            setOf(
                "aid", "app_name", "live_id", "device_platform",
                "language", "enter_from", "cookie_enabled",
                "screen_width", "screen_height", "browser_language",
                "browser_platform", "browser_name", "browser_version",
                "os_name", "os_version", "version_code", "enter_type",
                "web_rid", "room_id_str", "enter_source",
                "is_need_double_stream", "insert_task_id", "live_reason",
            ),
            keys.toSet(),
        )
        assertEquals(23, keys.size)
    }

    @Test fun `html state parses pace_f push shape`() {
        // Official page shape verified live 2026-12-21:
        // self.__pace_f.push([1,"d:[\"$\",\"$L12\",null,
        // {\"state\":{...roomStore...},\"children\":[...]}]\n"])
        val html = """<script>self.__pace_f.push([1,"d:[\"$\",\"${'$'}L12\",null,{\"state\":{\"appStore\":{},\"userStore\":{\"odin\":{\"user_unique_id\":\"731\"}},\"roomStore\":{\"roomInfo\":{\"room\":{\"id_str\":\"772\",\"status\":2,\"stream_url\":{\"hls_pull_url_map\":{\"FULL_HD1\":\"https://example.invalid/a.m3u8\"}}},\"anchor\":{\"nickname\":\"n\"}}}},\"children\":[]}]\n"])</script>"""
        val state = Douyin.parseHtmlState(html)
        assertNotNull(state)
        val room = state!!.getJSONObject("roomStore")
            .getJSONObject("roomInfo").getJSONObject("room")
        assertEquals("772", room.getString("id_str"))
        assertEquals(2, room.getInt("status"))
        assertEquals(
            "731",
            state.getJSONObject("userStore").getJSONObject("odin")
                .getString("user_unique_id"),
        )
    }
}
