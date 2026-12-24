package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StreamGeometryPolicyTest {
    @Test fun hintFramesPortraitBeforeFirstFrame() {
        val g = StreamGeometryPolicy.resolve(720, 1280, 0, 0)
        assertEquals(720, g.width); assertEquals(1280, g.height)
        assertEquals("hint", g.source)
        assertEquals(0.5625f, g.ratio, 0.0001f)
    }

    @Test fun plausibleDecoderReplacesHint() {
        // Hint said 9:16, decoder proves a 4:3 PC canvas: decoder wins.
        val g = StreamGeometryPolicy.resolve(720, 1280, 1920, 1440)
        assertEquals(1920, g.width); assertEquals(1440, g.height)
        assertEquals("decoder", g.source)
    }

    @Test fun malformedDecoderFallsBackToHint() {
        // Broken SAR: 720x1280 reported as an extreme strip.
        val g = StreamGeometryPolicy.resolve(720, 1280, 720, 4000)
        assertEquals(720, g.width); assertEquals(1280, g.height)
        assertEquals("hintMalformedDecoder", g.source)
    }

    @Test fun malformedDecoderNoHintConventional() {
        assertEquals(9 to 16, StreamGeometryPolicy.resolve(0, 0, 100, 900)
            .let { it.width to it.height })
        assertEquals(16 to 9, StreamGeometryPolicy.resolve(0, 0, 4000, 720)
            .let { it.width to it.height })
    }

    @Test fun conventionalFlagHintAccepted() {
        // Kuaishou landscape=false -> 9x16 hint below the 120px bound.
        val g = StreamGeometryPolicy.resolve(9, 16, 0, 0)
        assertEquals("hint", g.source)
        assertEquals(0.5625f, g.ratio, 0.0001f)
    }

    @Test fun unknownStaysUnknown() {
        val g = StreamGeometryPolicy.resolve(0, 0, 0, 0)
        assertEquals(false, g.known)
        assertEquals(16f / 9f, g.ratio, 0.0001f)
        // Placeholder-sized server dims are not a hint.
        assertEquals(false, StreamGeometryPolicy.resolve(100, 100, 0, 0).known)
    }

    @Test fun parseResolutionServerForms() {
        assertEquals(720 to 1280, StreamGeometryPolicy.parseResolution("720x1280"))
        assertEquals(1088 to 1920, StreamGeometryPolicy.parseResolution("1088×1920"))
        assertNull(StreamGeometryPolicy.parseResolution("1440p"))
        assertNull(StreamGeometryPolicy.parseResolution(""))
        assertNull(StreamGeometryPolicy.parseResolution(null))
        assertNull(StreamGeometryPolicy.parseResolution("10x10"))
    }
}
