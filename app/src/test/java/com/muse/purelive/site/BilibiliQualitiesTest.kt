package com.muse.purelive.site

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BilibiliQualitiesTest {
    @Test fun acceptQnsUnionNotOnlyCurrent() {
        // Regression 2026-12-18: grouping by current_qn alone gave a
        // one-tier menu; tiers are the accept_qn union like pure_live.
        val playUrl = JSONObject(
            """{"g_qn_desc":[{"qn":10000,"desc":"原画"},{"qn":400,"desc":"蓝光"},
            {"qn":250,"desc":"超清"}],
            "stream":[{"protocol_name":"http_stream","format":[
              {"format_name":"flv","codec":[{"current_qn":250,
                "accept_qn":[10000,400,250]}]}]}]}"""
        )
        assertEquals(listOf(10000L, 400L, 250L), BilibiliQualities.acceptQns(playUrl))
        assertEquals("原画", BilibiliQualities.descriptions(playUrl)[10000L])
        assertEquals(listOf(250L), BilibiliQualities.currentQns(playUrl))
    }

    @Test fun fromPlayUrlCarriesCodecNameAndFormatPerLine() {
        val playUrl = JSONObject(
            """{"g_qn_desc":[{"qn":10000,"desc":"原画"}],
            "stream":[
              {"protocol_name":"http_stream","format":[
                {"format_name":"flv","codec":[
                  {"current_qn":10000,"codec_name":"hevc",
                   "base_url":"/live.flv",
                   "url_info":[{"host":"https://cdn","extra":"?a=1"}]},
                  {"current_qn":10000,"codec_name":"avc",
                   "base_url":"/live2.flv",
                   "url_info":[{"host":"https://cdn","extra":""}]}]}]},
              {"protocol_name":"http_hls","format":[
                {"format_name":"ts","codec":[
                  {"current_qn":10000,"codec_name":"hevc",
                   "base_url":"/live.m3u8",
                   "url_info":[{"host":"https://cdn","extra":""}]}]}]}]}"""
        )
        val q = BilibiliQualities.fromPlayUrl(playUrl).single()
        assertEquals(
            listOf("https://cdn/live.flv?a=1", "https://cdn/live2.flv",
                "https://cdn/live.m3u8"), q.urls)
        assertEquals(listOf("hevc", "avc", "hevc"), q.codecs)
        assertEquals(listOf("flv", "flv", "ts"), q.formats)
        // Ranked lines keep the same metadata (avc FLV first).
        val lines = Bilibili.parseStreamLines(playUrl, 10000)
        assertEquals("avc", lines.first().codecName)
        assertEquals("flv", lines.first().format)
    }
}
