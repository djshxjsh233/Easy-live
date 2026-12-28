package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DouyuQualityPolicyTest {
    private fun q(label: String, bit: Int) =
        QualityOption(label, listOf("https://x/$label.flv"),
            id = "rate:$label", bitrateKbps = bit)

    @Test fun capsOriginToBlue4M() {
        // Room 100 measured 2026-12-28.
        val qs = listOf(q("原画1080P60", 10187), q("蓝光4M", 4000),
            q("超清", 2000), q("高清", 900))
        assertEquals(1, DouyuQualityPolicy.cappedDefaultIndex(qs))
    }

    @Test fun noCapWhenOnlyFloorBelowOrigin() {
        // Room 6979222: 7835 / 900 -- dropping to 900k is worse.
        val qs = listOf(q("原画1080P60", 7835), q("高清", 900))
        assertEquals(-1, DouyuQualityPolicy.cappedDefaultIndex(qs))
    }

    @Test fun noCapWhenOriginAlreadyUnderCap() {
        val qs = listOf(q("原画1080P60", 3088))
        assertEquals(-1, DouyuQualityPolicy.cappedDefaultIndex(qs))
    }

    @Test fun noCapWithoutBitMetadata() {
        val qs = listOf(q("原画", 0), q("高清", 0))
        assertEquals(-1, DouyuQualityPolicy.cappedDefaultIndex(qs))
    }
}
