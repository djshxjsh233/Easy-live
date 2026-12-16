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

    @Test fun lineCyclingBounded() {
        assertTrue(ReconnectPolicy.shouldCycleLines(0, 4))
        assertTrue(ReconnectPolicy.shouldCycleLines(2, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(3, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(0, 0))
    }
}
