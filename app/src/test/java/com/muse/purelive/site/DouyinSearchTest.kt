package com.muse.purelive.site

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinSearchTest {
    @Test fun parsesNestedLiveSearchItem() {
        val room = JSONObject()
            .put("id_str", "700123456")
            .put("title", "测试直播间")
            // web_rid is digits-only (RoomIdPolicy.douyinWebRid
            // aligns with Douyin.parseWebRid); an alphabetic
            // fixture is now dropped, so use a numeric web_rid
            // distinct from id_str.
            .put("owner", JSONObject().put("web_rid", "812345678").put("nickname", "测试主播"))
        val raw = JSONObject().put("room", room)
        val lives = JSONObject().put("rawdata", raw.toString())
        val item = JSONObject().put("lives", lives)
        val rooms = DouyinSearch.parseForTest(JSONArray().put(item))
        assertEquals(1, rooms.size)
        assertEquals("812345678", rooms[0].roomId)
        assertEquals("测试主播", rooms[0].nickname)
        assertEquals("测试直播间", rooms[0].title)
    }

    @Test fun loginWallClassifiedAndShortCircuits() {
        assertEquals("login-wall-2483", DouyinSearchPolicy.classify(2483))
        assertEquals("ok", DouyinSearchPolicy.classify(0))
        assertEquals("status-7", DouyinSearchPolicy.classify(7))
        assertFalse(DouyinSearchPolicy.shouldTryNextEndpoint(2483))
        assertTrue(DouyinSearchPolicy.shouldTryNextEndpoint(0))
        assertTrue(DouyinSearchPolicy.loginWallFresh(1_000L, 2_000L))
        assertFalse(DouyinSearchPolicy.loginWallFresh(
            1_000L, 1_000L + DouyinSearchPolicy.LOGIN_WALL_TTL_MS))
        assertFalse(DouyinSearchPolicy.loginWallFresh(0L, 2_000L))
    }

    @Test fun loginWallEmptyIsNotNotFound() {
        val msg = DouyinSearchPolicy.loginWallEmptyFailure(
            "抖音", rankedEmpty = true, lastStatus = "login-wall-2483")
        assertTrue(msg!!.contains("登录墙"))
        assertTrue(DouyinSearchPolicy.loginWallEmptyFailure(
            "抖音", true, "login-wall-2483-cached")!!.contains("登录墙"))
        assertNull(DouyinSearchPolicy.loginWallEmptyFailure(
            "抖音", rankedEmpty = false, lastStatus = "login-wall-2483"))
        assertNull(DouyinSearchPolicy.loginWallEmptyFailure(
            "抖音", rankedEmpty = true, lastStatus = "ok"))
        assertNull(DouyinSearchPolicy.loginWallEmptyFailure(
            "虎牙", rankedEmpty = true, lastStatus = "login-wall-2483"))
    }

    @Test fun okEndpointStatusSurvivesLaterFailure() {
        // First endpoint answered ok (zero hits), second errored
        // or hit the login wall: conclusion stays ok, no wall cache.
        assertEquals("ok", DouyinSearchPolicy.mergeStatus("ok", "error:HTTP 403"))
        assertEquals("ok", DouyinSearchPolicy.mergeStatus("ok", "login-wall-2483"))
        assertEquals("ok", DouyinSearchPolicy.mergeStatus("error:x", "ok"))
        assertEquals("error:y", DouyinSearchPolicy.mergeStatus("error:x", "error:y"))
        assertEquals("ok", DouyinSearchPolicy.mergeStatus("none", "ok"))
        assertFalse(DouyinSearchPolicy.shouldRecordLoginWall(anyEndpointOk = true))
        assertTrue(DouyinSearchPolicy.shouldRecordLoginWall(anyEndpointOk = false))
    }

    @Test fun nativeFailureIsNotNotFound() {
        assertTrue(DouyinSearchPolicy.nativeFailure(
            "抖音", true, "error:HTTP 403") != null)
        assertTrue(DouyinSearchPolicy.nativeFailure(
            "抖音", true, "status-500") != null)
        assertNull(DouyinSearchPolicy.nativeFailure("抖音", true, "ok"))
        assertNull(DouyinSearchPolicy.nativeFailure(
            "抖音", true, "login-wall-2483"))
        assertNull(DouyinSearchPolicy.nativeFailure(
            "抖音", false, "error:HTTP 403"))
        assertNull(DouyinSearchPolicy.nativeFailure(
            "虎牙", true, "error:HTTP 403"))
    }

    @Test fun categoryPoolSelectsMatchedSubsThenParentsCapped() {
        val cats = listOf(
            LiveCategory("抖音", "4_1", "游戏", null, "4_1", "游戏"),
            LiveCategory("抖音", "1_11", "王者荣耀", null, "4_1", "游戏"),
            LiveCategory("抖音", "1_12", "和平精英", null, "4_1", "游戏"),
            LiveCategory("抖音", "4_2", "娱乐", null, "4_2", "娱乐"),
            LiveCategory("抖音", "1_21", "唱歌", null, "4_2", "娱乐"),
        )
        val selected = DouyinCategoryPoolPolicy.select(cats, "王者")
        assertEquals("1_11", selected.first().id)
        assertTrue(selected.map { it.id }.containsAll(
            listOf("4_1", "4_2")))
        assertEquals(2, DouyinCategoryPoolPolicy
            .select(cats, "王者", cap = 2).size)
        assertTrue(DouyinCategoryPoolPolicy.shouldDeepen(
            "抖音", hasExact = false, remainingMs = 10_000L))
        assertFalse(DouyinCategoryPoolPolicy.shouldDeepen(
            "抖音", hasExact = true, remainingMs = 10_000L))
        assertFalse(DouyinCategoryPoolPolicy.shouldDeepen(
            "抖音", hasExact = false, remainingMs = 1_000L))
        assertFalse(DouyinCategoryPoolPolicy.shouldDeepen(
            "虎牙", hasExact = false, remainingMs = 10_000L))
    }
}
