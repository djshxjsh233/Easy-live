package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OrientationPolicyTest {
    @Test fun portraitVideoDetected() {
        assertTrue(OrientationPolicy.isPortraitVideo(720, 1280))
        assertFalse(OrientationPolicy.isPortraitVideo(1920, 1080))
        assertFalse(OrientationPolicy.isPortraitVideo(0, 0))
    }

    @Test fun fullscreenOnlyFlips180WithinSameFamily() {
        // Landscape stream: sensorLandscape = landscape/reverseLandscape
        // only (volume keys up <-> down), never portrait.
        assertEquals(OrientationPolicy.FullscreenOrientation.SENSOR_LANDSCAPE,
            OrientationPolicy.fullscreenOrientation(portraitVideo = false))
        // Portrait stream: sensorPortrait = portrait/reversePortrait
        // only, never forced sideways into landscape.
        assertEquals(OrientationPolicy.FullscreenOrientation.SENSOR_PORTRAIT,
            OrientationPolicy.fullscreenOrientation(portraitVideo = true))
    }

    @Test fun flipOnly180WithinFamily() {
        // Landscape: normal <-> reverse only; portrait tilt ignored.
        // Degrees per official docs: 90 = left side at top (volume
        // keys, on the right side, pointing down) -> reverse
        // landscape; 270 = right side at top (volume keys up) ->
        // plain landscape, picture top toward the volume keys.
        // Regression: this mapping was inverted on real device
        // (2026-12-18, volume keys up = picture upside down).
        assertEquals(OrientationPolicy.FlipOrientation.REVERSE_LANDSCAPE,
            OrientationPolicy.flipOrientation(portraitVideo = false, degrees = 90))
        assertEquals(OrientationPolicy.FlipOrientation.LANDSCAPE,
            OrientationPolicy.flipOrientation(portraitVideo = false, degrees = 270))
        assertEquals(null,
            OrientationPolicy.flipOrientation(portraitVideo = false, degrees = 0))
        assertEquals(null,
            OrientationPolicy.flipOrientation(portraitVideo = false, degrees = 180))
        // Portrait: normal <-> reverse only; landscape tilt ignored.
        assertEquals(OrientationPolicy.FlipOrientation.PORTRAIT,
            OrientationPolicy.flipOrientation(portraitVideo = true, degrees = 0))
        assertEquals(OrientationPolicy.FlipOrientation.REVERSE_PORTRAIT,
            OrientationPolicy.flipOrientation(portraitVideo = true, degrees = 180))
        assertEquals(null,
            OrientationPolicy.flipOrientation(portraitVideo = true, degrees = 90))
        assertEquals(null,
            OrientationPolicy.flipOrientation(portraitVideo = true, degrees = -1))
    }

    @Test fun lineCyclingBounded() {
        assertTrue(ReconnectPolicy.shouldCycleLines(0, 4))
        assertTrue(ReconnectPolicy.shouldCycleLines(2, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(3, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(0, 0))
    }

    @Test fun unknownSizeRequestsNoOrientation() {
        assertEquals(null, OrientationPolicy.fullscreenOrientationOrNull(0, 0))
        assertEquals(null, OrientationPolicy.fullscreenOrientationOrNull(0, 1920))
        assertEquals(null, OrientationPolicy.fullscreenOrientationOrNull(1080, 0))
        assertEquals(
            OrientationPolicy.FullscreenOrientation.SENSOR_PORTRAIT,
            OrientationPolicy.fullscreenOrientationOrNull(1080, 1920))
        assertEquals(
            OrientationPolicy.FullscreenOrientation.SENSOR_LANDSCAPE,
            OrientationPolicy.fullscreenOrientationOrNull(1920, 1080))
        assertFalse(OrientationPolicy.sizeKnown(0, 0))
        assertTrue(OrientationPolicy.sizeKnown(1, 1))
    }

    @Test fun nonPlayerPagesLockPortrait() {
        assertTrue(OrientationPolicy.lockPortraitOutsidePlayer(
            showPlayer = false, inPip = false))
        assertFalse(OrientationPolicy.lockPortraitOutsidePlayer(
            showPlayer = true, inPip = false))
        assertFalse(OrientationPolicy.lockPortraitOutsidePlayer(
            showPlayer = false, inPip = true))
    }
}
