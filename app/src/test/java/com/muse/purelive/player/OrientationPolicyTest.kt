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
        assertEquals(OrientationPolicy.FlipOrientation.LANDSCAPE,
            OrientationPolicy.flipOrientation(portraitVideo = false, degrees = 90))
        assertEquals(OrientationPolicy.FlipOrientation.REVERSE_LANDSCAPE,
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
}
