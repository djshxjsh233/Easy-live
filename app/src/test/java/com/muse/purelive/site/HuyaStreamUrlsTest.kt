package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HuyaStreamUrlsTest {
    private fun base(cdn: String) = HuyaStreamUrls.BaseStream(
        flvUrl = "http://$cdn.flv.huya.com/src",
        hlsUrl = "http://$cdn.hls.huya.com/src",
        streamName = "123-123-456-10057-A-0-1-imgplus",
        flvAntiCode = "wsSecret=abc&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100",
        hlsAntiCode = "wsSecret=def&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100",
    )

    @Test fun flvBeforeHlsWithServerAntiCodeVerbatimAndCodec264() {
        val urls = HuyaStreamUrls.build(listOf(base("tx"), base("hs")), emptyList(), emptyList())
        assertEquals(4, urls.size)
        assertEquals(
            "https://tx.flv.huya.com/src/123-123-456-10057-A-0-1-imgplus.flv" +
                "?wsSecret=abc&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100&codec=264",
            urls[0],
        )
        assertTrue(urls[1].contains(".flv?"), urls[1])
        assertEquals(
            "https://tx.hls.huya.com/src/123-123-456-10057-A-0-1-imgplus.m3u8" +
                "?wsSecret=def&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100&codec=264",
            urls[2],
        )
        assertTrue(urls[3].contains(".m3u8?"), urls[3])
    }

    @Test fun multiLineFallbackAppendedWithinProtocolAndDeduped() {
        val dupFlv = "https://tx.flv.huya.com/src/123-123-456-10057-A-0-1-imgplus.flv" +
            "?wsSecret=abc&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100&codec=264"
        val urls = HuyaStreamUrls.build(
            listOf(base("tx")),
            flvMultiLine = listOf(
                "http://tx.flv.huya.com/src/123-123-456-10057-A-0-1-imgplus.flv?wsSecret=abc&wsTime=6b23&fm=xyz&ctype=huya_pc_exe&fs=bgct&t=100&codec=264",
                "http://al.flv.huya.com/src/bare.flv",
            ),
            hlsMultiLine = listOf("http://al.hls.huya.com/src/bare.m3u"),
        )
        assertEquals(dupFlv, urls[0])
        assertEquals(1, urls.count { it == dupFlv })
        // bare FLV fallback still ahead of every HLS line
        assertTrue(urls.indexOf("https://al.flv.huya.com/src/bare.flv") <
            urls.indexOfFirst { it.contains(".m3u") })
        assertEquals("https://al.hls.huya.com/src/bare.m3u", urls.last())
    }

    @Test fun emptyAntiCodeAndBadEntriesHandled() {
        val urls = HuyaStreamUrls.build(
            listOf(
                HuyaStreamUrls.BaseStream("http://tx.flv.huya.com/src", "", "name", "", ""),
                HuyaStreamUrls.BaseStream("", "", "", "wsSecret=x", "wsSecret=y"),
            ),
            flvMultiLine = listOf("not-a-url"),
            hlsMultiLine = emptyList(),
        )
        assertEquals(listOf("https://tx.flv.huya.com/src/name.flv?codec=264"), urls)
    }

    @Test fun probeOrderingNeverMovesHlsAheadOfFlv() {
        val urls = listOf(
            "https://a.flv.huya.com/src/x.flv?k=1",
            "https://b.flv.huya.com/src/x.flv?k=1",
            "https://a.hls.huya.com/src/x.m3u8?k=1",
            "https://b.hls.huya.com/src/x.m3u8?k=1",
        )
        // Only HLS lines probe OK: FLV still first (8s-drop ordering guard),
        // working HLS sorted ahead of dead HLS within its protocol.
        val ordered = HuyaStreamUrls.orderProbed(urls, setOf(urls[3], urls[2]))
        assertEquals(listOf(urls[0], urls[1], urls[2], urls[3]), ordered)
        // Working FLV jumps ahead of dead FLV, HLS stays behind both.
        val ordered2 = HuyaStreamUrls.orderProbed(urls, setOf(urls[1], urls[2]))
        assertEquals(listOf(urls[1], urls[0], urls[2], urls[3]), ordered2)
    }
}
