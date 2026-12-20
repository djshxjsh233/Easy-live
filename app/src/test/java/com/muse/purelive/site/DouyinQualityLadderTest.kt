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
}
