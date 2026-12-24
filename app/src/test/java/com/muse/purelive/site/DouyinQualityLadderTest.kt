package com.muse.purelive.site

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DouyinQualityLadderTest {
    @Test fun `uses candidate resolution and case-insensitive server label`() {
        val streamUrl = JSONObject("""
            {
              "resolution_name": {"HD1": "超清"},
              "candidate_resolution": ["HD1"],
              "hls_pull_url_map": {"HD1": "https://example.invalid/live.m3u8"}
            }
        """.trimIndent())
        val qualities = DouyinQualityLadder.fromStreamUrl(streamUrl)
        assertEquals(1, qualities.size)
        assertEquals("超清", qualities.first().label)
    }

    @Test fun `screenshot payload merges english and chinese tiers`() {
        // User screenshot 2026-12-21: origin/hd/超清/sd/高清/ld/标清.
        // Official options name<->sdk_key + legacy maps, one tier each.
        val streamUrl = JSONObject("""
            {
              "hls_pull_url_map": {
                "HD1": "https://h/hd1.m3u8", "SD2": "https://h/sd2.m3u8",
                "SD1": "https://h/sd1.m3u8"
              },
              "flv_pull_url": {
                "origin": "https://f/origin.flv", "hd": "https://f/hd.flv",
                "sd": "https://f/sd.flv", "ld": "https://f/ld.flv"
              },
              "live_core_sdk_data": {"pull_data": {"options": {
                "default_quality": {"name": "原画", "sdk_key": "origin", "level": 5},
                "qualities": [
                  {"name": "标清", "sdk_key": "ld", "level": 1},
                  {"name": "高清", "sdk_key": "sd", "level": 2},
                  {"name": "超清", "sdk_key": "hd", "level": 3},
                  {"name": "原画", "sdk_key": "origin", "level": 5}
                ]
              }}}
            }
        """.trimIndent())
        val qualities = DouyinQualityLadder.fromStreamUrl(streamUrl)
        assertEquals(listOf("原画", "超清", "高清", "标清"), qualities.map { it.label })
        // HLS line first within merged tier, FLV last resort.
        assertEquals("https://h/hd1.m3u8", qualities[1].urls.first())
        assertEquals("标清", DouyinQualityLadder.migrateLabel("ld"))
        assertEquals("原画", DouyinQualityLadder.migrateLabel("origin"))
    }

    @Test fun `invalid urls filtered and unknown keys dropped`() {
        val streamUrl = JSONObject("""
            {"hls_pull_url_map": {"HD1": "not-a-url", "WEIRD": "https://h/w.m3u8",
             "SD1": "https://h/sd1.m3u8"}}
        """.trimIndent())
        val qualities = DouyinQualityLadder.fromStreamUrl(streamUrl)
        assertEquals(listOf("标清"), qualities.map { it.label })
    }

    @Test fun `same label tiers keep distinct ids unknown tier uses resolution`() {
        val streamUrl = JSONObject("""
            {"hls_pull_url_map": {"UHD": "https://h/uhd.m3u8",
              "ORIGIN": "https://h/origin.m3u8", "NEWX": "https://h/newx.m3u8"},
             "live_core_sdk_data": {"pull_data": {"options": {"qualities": [
               {"name": "蓝光", "sdk_key": "uhd", "level": 4},
               {"name": "蓝光", "sdk_key": "origin", "level": 5},
               {"sdk_key": "newx", "level": 6, "resolution": "1440p"}
             ]}}}}
        """.trimIndent())
        val q = DouyinQualityLadder.fromStreamUrl(streamUrl)
        // Same label, two tiers: both stay, distinguished by id
        // (label merging used to fold uhd into origin's lines).
        assertEquals(listOf("1440p", "蓝光", "蓝光"), q.map { it.label })
        assertEquals(listOf("tier:newx", "tier:origin", "tier:uhd"),
            q.map { it.effectiveId })
        assertEquals(listOf("https://h/origin.m3u8"), q[1].urls)
        assertEquals(listOf("https://h/uhd.m3u8"), q[2].urls)
    }

    @Test fun `lines carry hevc codec and server container format`() {
        // No codec field in options today: verified HEVC encode
        // fills it; container is the server key each url came
        // under. FLV+HEVC is what forces libmpv downstream.
        val streamUrl = JSONObject("""
            {"hls_pull_url_map": {"HD1": "https://h/hd.m3u8"},
             "flv_pull_url": {"hd": "https://f/hd.flv"}}
        """.trimIndent())
        val q = DouyinQualityLadder.fromStreamUrl(streamUrl).single()
        assertEquals(listOf("https://h/hd.m3u8", "https://f/hd.flv"), q.urls)
        assertEquals(listOf("hevc", "hevc"), q.codecs)
        assertEquals(listOf("hls", "flv"), q.formats)
    }

    @Test fun `options codec field wins over verified encode`() {
        val streamUrl = JSONObject("""
            {"flv_pull_url": {"hd": "https://f/hd.flv"},
             "live_core_sdk_data": {"pull_data": {"options": {"qualities": [
               {"name": "超清", "sdk_key": "hd", "level": 3, "codec": "avc"}
             ]}}}}
        """.trimIndent())
        val q = DouyinQualityLadder.fromStreamUrl(streamUrl).single()
        assertEquals(listOf("avc"), q.codecs)
        assertEquals(listOf("flv"), q.formats)
    }

    @Test fun `same tier dual spelling keeps both lines`() {
        val streamUrl = org.json.JSONObject(
            """{"hls_pull_url_map":{
                "FULL_HD1":"https://h/a.m3u8",
                "full_hd1":"https://h/b.m3u8",
                "ORIGIN":"https://h/c.m3u8",
                "origin":"https://h/d.m3u8"}} """)
        val q = DouyinQualityLadder.fromStreamUrl(streamUrl)
        assertEquals(1, q.size)
        assertEquals(
            setOf("https://h/a.m3u8", "https://h/b.m3u8",
                "https://h/c.m3u8", "https://h/d.m3u8"),
            q.first().urls.toSet())
        // FULL_HD1 canonicalises to origin and ranks with it.
        assertEquals(DouyinQualityLadder.rank("origin"),
            DouyinQualityLadder.rank("FULL_HD1"))
    }

    @Test fun `server resolution carried as geometry hint per tier`() {
        // Official payload shape (probed live 2026-12-24): portrait
        // tiers declare 720x1280 etc; the hint frames the player
        // before the first frame instead of opening 16:9.
        val streamUrl = JSONObject("""
            {"hls_pull_url_map": {"HD1": "https://h/hd.m3u8",
              "FULL_HD1": "https://h/origin.m3u8"},
             "live_core_sdk_data": {"pull_data": {"options": {"qualities": [
               {"name": "超清", "sdk_key": "hd", "level": 3,
                "resolution": "720x1280"},
               {"name": "原画", "sdk_key": "origin", "level": 5,
                "resolution": "1080x1920"}
             ]}}}}
        """.trimIndent())
        val q = DouyinQualityLadder.fromStreamUrl(streamUrl)
        assertEquals(1080 to 1920, q[0].width to q[0].height)
        assertEquals(720 to 1280, q[1].width to q[1].height)
        // cleaned() keeps the hint with the surviving lines.
        assertEquals(720 to 1280,
            q[1].cleaned().let { it.width to it.height })
    }
}
