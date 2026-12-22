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
}
