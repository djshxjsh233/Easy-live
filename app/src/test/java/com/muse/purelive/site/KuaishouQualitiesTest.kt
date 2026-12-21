package com.muse.purelive.site

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KuaishouQualitiesTest {
    @Test fun `sorts by level bitrate not insertion order`() {
        val room = JSONObject("""
            {"playUrls":[{"adaptationSet":{"representation":[
              {"name":"高清","level":2,"bitrate":1000,"url":"https://h/sd.m3u8"},
              {"name":"原画","level":5,"bitrate":5000,"url":"https://h/origin.m3u8"},
              {"name":"超清","level":3,"bitrate":2000,"url":"https://h/hd.m3u8"}
            ]}}]}
        """.trimIndent())
        assertEquals(listOf("原画", "超清", "高清"),
            Kuaishou.parseQualities(room).map { it.label })
    }

    @Test fun `all hidden reps still yield lines visible wins`() {
        val hidden = JSONObject("""
            {"playUrls":[{"adaptationSet":{"representation":[
              {"name":"原画","level":5,"hidden":true,"url":"https://h/o.m3u8"}
            ]}}]}
        """.trimIndent())
        assertEquals(listOf("https://h/o.m3u8"),
            Kuaishou.parseQualities(hidden).single().urls)
        val mixed = JSONObject("""
            {"playUrls":[{"adaptationSet":{"representation":[
              {"name":"原画","level":5,"hidden":true,"url":"https://h/o.m3u8"},
              {"name":"高清","level":2,"url":"https://h/sd.m3u8"}
            ]}}]}
        """.trimIndent())
        assertEquals(listOf("高清"),
            Kuaishou.parseQualities(mixed).map { it.label })
    }

    @Test fun `descriptor codec carried per line absent stays unknown`() {
        val room = JSONObject("""
            {"playUrls":[{"adaptationSet":{"representation":[
              {"name":"原画","level":5,"bitrate":5000,"descriptor":"hevc",
               "url":"https://h/origin.m3u8"},
              {"name":"原画","level":5,"bitrate":4000,"descriptor":"h264",
               "url":"https://h/origin2.m3u8"},
              {"name":"高清","level":2,"bitrate":1000,
               "url":"https://h/sd.m3u8"}
            ]}}]}
        """.trimIndent())
        val q = Kuaishou.parseQualities(room)
        assertEquals(listOf("hevc", "h264"), q[0].codecs)
        assertEquals(listOf(""), q[1].codecs)
    }
}
