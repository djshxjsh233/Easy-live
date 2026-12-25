package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VideoFitPolicyTest {
    private fun assertSize(
        expectedW: Float, expectedH: Float,
        actual: Pair<Float, Float>,
    ) {
        assertEquals(expectedW, actual.first, 0.01f)
        assertEquals(expectedH, actual.second, 0.01f)
    }

    // Landscape fullscreen box 915x412 (21:9-ish phone), 16:9 stream.
    @Test fun containLetterboxesInsideBox() {
        assertSize(732.4f, 412f, VideoFitPolicy.surfaceSize(
            VideoFitMode.CONTAIN, 915f, 412f, 16f / 9f))
    }

    @Test fun coverFillsBoxAndOverflowsHeight() {
        val (w, h) = VideoFitPolicy.surfaceSize(
            VideoFitMode.COVER, 915f, 412f, 16f / 9f)
        assertSize(915f, 514.7f, w to h)
        assertTrue(w >= 915f && h > 412f)
    }

    @Test fun fillIsExactlyTheBox() {
        assertSize(915f, 412f, VideoFitPolicy.surfaceSize(
            VideoFitMode.FILL, 915f, 412f, 16f / 9f))
        assertTrue(VideoFitPolicy.stretches(VideoFitMode.FILL))
        VideoFitMode.entries.filter { it != VideoFitMode.FILL }
            .forEach { assertTrue(!VideoFitPolicy.stretches(it)) }
    }

    @Test fun fitHeightAndWidthPinOneSide() {
        assertSize(732.4f, 412f, VideoFitPolicy.surfaceSize(
            VideoFitMode.FIT_HEIGHT, 915f, 412f, 16f / 9f))
        assertSize(915f, 514.7f, VideoFitPolicy.surfaceSize(
            VideoFitMode.FIT_WIDTH, 915f, 412f, 16f / 9f))
        // Portrait stream in portrait fullscreen box 412x915:
        // fit-height overflows width, fit-width letterboxes height.
        assertSize(514.7f, 915f, VideoFitPolicy.surfaceSize(
            VideoFitMode.FIT_HEIGHT, 412f, 915f, 9f / 16f))
        assertSize(412f, 732.4f, VideoFitPolicy.surfaceSize(
            VideoFitMode.FIT_WIDTH, 412f, 915f, 9f / 16f))
    }

    @Test fun portraitContainStaysFullWidthOriginal() {
        // v0.10.0 confirmed behaviour: 9:16 in a 411-wide inline box.
        assertSize(411f, 730.7f, VideoFitPolicy.surfaceSize(
            VideoFitMode.CONTAIN, 411f, 730.7f, 9f / 16f))
    }

    @Test fun scaleDownCapsAtIntrinsicOrFactor() {
        // 720p stream intrinsic 488dp wide in fullscreen box.
        assertSize(488f, 274.5f, VideoFitPolicy.surfaceSize(
            VideoFitMode.SCALE_DOWN, 915f, 412f, 16f / 9f,
            intrinsicWidthDp = 488f))
        // Unknown intrinsic: still visibly smaller than contain.
        val (w, _) = VideoFitPolicy.surfaceSize(
            VideoFitMode.SCALE_DOWN, 915f, 412f, 16f / 9f)
        assertTrue(w < 732.4f)
        // Intrinsic larger than contain never upscales past contain.
        assertSize(732.4f, 412f, VideoFitPolicy.surfaceSize(
            VideoFitMode.SCALE_DOWN, 915f, 412f, 16f / 9f,
            intrinsicWidthDp = 2000f))
    }

    @Test fun parseAndCycleMatchOriginalOrder() {
        assertEquals(VideoFitMode.CONTAIN, VideoFitPolicy.parse(null))
        assertEquals(VideoFitMode.CONTAIN, VideoFitPolicy.parse("bogus"))
        assertEquals(VideoFitMode.COVER, VideoFitPolicy.parse("COVER"))
        var mode = VideoFitMode.CONTAIN
        val seen = mutableListOf<VideoFitMode>()
        repeat(VideoFitMode.entries.size) {
            seen += mode; mode = VideoFitPolicy.next(mode)
        }
        assertEquals(VideoFitMode.entries.toList(), seen)
        assertEquals(VideoFitMode.CONTAIN, mode)
        assertEquals("默认比例", VideoFitPolicy.label(VideoFitMode.CONTAIN))
        assertEquals("居中裁剪", VideoFitPolicy.label(VideoFitMode.COVER))
        assertEquals("填充屏幕", VideoFitPolicy.label(VideoFitMode.FILL))
    }

    @Test fun malformedInputsFallBackSafely() {
        val (w, h) = VideoFitPolicy.surfaceSize(
            VideoFitMode.CONTAIN, 0f, -1f, Float.NaN)
        assertTrue(w > 0f && h > 0f)
    }
}
