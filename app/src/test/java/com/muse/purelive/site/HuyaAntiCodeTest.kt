package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HuyaAntiCodeTest {
    private val uid = 1471533675989L
    private val stream = "123-123-4567-A"
    private val wsTime = "6b23aeb8" // 1797500600, valid for nowMs below
    private val nowMs = 1797500000123L
    private val anti =
        "wsSecret=old&wsTime=$wsTime&fm=RFdxOEJjSjNoNkRKdDZUWV8kMF8kMV8kMl8kMw%3D%3D&ctype=tars_mp&fs=bgct&t=102"

    @Test fun rotateAndUnrotateViewerUid() {
        val rotated = HuyaStreamUrls.rotateViewerUid32(uid)
        assertEquals(1469918336414L, rotated)
        assertEquals(uid, HuyaStreamUrls.unrotateViewerUid32(rotated))
    }

    @Test fun signedAntiCodeMatchesReferenceVector() {
        val signed = HuyaStreamUrls.buildAntiCode(stream, uid, anti, nowMs)
        // Reference vector generated independently from pure_live's Dart
        // buildAntiCode (same template/fm/wsTime/uid/seqid): surviving
        // original params keep order, then the signature block is appended.
        assertEquals(
            "wsTime=$wsTime&ctype=tars_mp&fs=bgct&t=102" +
                "&wsSecret=4fef89f3b877bb7824e13270bed5b961&seqid=3269033676112" +
                "&ver=1&u=1469918336414",
            signed,
        )
    }

    @Test fun expiredTemplateFallsBackToVerbatim() {
        val expired = nowMs + 3600_000L
        val urls = HuyaStreamUrls.build(
            listOf(HuyaStreamUrls.BaseStream("http://tx.flv.huya.com/src", "http://tx.hls.huya.com/src", stream, anti, anti)),
            emptyList(), emptyList(), uid, expired,
        )
        assertTrue(urls[0].contains("wsSecret=old"), urls[0])
    }

    @Test fun signedUrlCarriesIssueInstant() {
        val urls = HuyaStreamUrls.build(
            listOf(HuyaStreamUrls.BaseStream("http://tx.flv.huya.com/src", "http://tx.hls.huya.com/src", stream, anti, anti)),
            emptyList(), emptyList(), uid, nowMs,
        )
        assertTrue(urls[0].contains("wsSecret=4fef89f3b877bb7824e13270bed5b961"), urls[0])
        // signedAtMs sanity check is anchored to real wall-clock, so only
        // assert structure here: seqid present & fm/template removed.
        assertTrue(urls[0].contains("seqid=3269033676112"), urls[0])
        assertTrue(!urls[0].contains("fm="), urls[0])
        assertNull(HuyaStreamUrls.signedAtMs("https://example.com/a.flv?seqid=1&u=2"))
    }

    @Test fun signedAtMsDecodesFreshSignature() {
        val fresh = HuyaStreamUrls.buildAntiCode(stream, uid, anti.replace(wsTime, "ffffffff"), System.currentTimeMillis())
        val url = "https://tx.flv.huya.com/src/$stream.flv?$fresh&codec=264"
        val issued = HuyaStreamUrls.signedAtMs(url)
        assertNotNull(issued)
        assertTrue(Math.abs(issued!! - System.currentTimeMillis()) < 5_000, "issued=$issued")
    }
}