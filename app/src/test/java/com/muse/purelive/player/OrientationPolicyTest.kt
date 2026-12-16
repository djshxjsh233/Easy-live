package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OrientationPolicyTest {
    @Test fun portraitVideoDetected() {
        assertTrue(OrientationPolicy.isPortraitVideo(720, 1280))
        assertFalse(OrientationPolicy.isPortraitVideo(1920, 1080))
        assertFalse(OrientationPolicy.isPortraitVideo(0, 0))
    }

    @Test fun tiltBuckets() {
        assertEquals(OrientationPolicy.DeviceTilt.PORTRAIT, OrientationPolicy.tilt(0))
        assertEquals(OrientationPolicy.DeviceTilt.LANDSCAPE, OrientationPolicy.tilt(90))
        assertEquals(OrientationPolicy.DeviceTilt.LANDSCAPE, OrientationPolicy.tilt(270))
        assertEquals(OrientationPolicy.DeviceTilt.UNKNOWN, OrientationPolicy.tilt(-1))
    }

    @Test fun landscapeStreamAutoFullscreen() {
        assertEquals(true, OrientationPolicy.fullscreenForTilt(
            OrientationPolicy.DeviceTilt.LANDSCAPE, portraitVideo = false, currentlyFullscreen = false))
        assertEquals(false, OrientationPolicy.fullscreenForTilt(
            OrientationPolicy.DeviceTilt.PORTRAIT, portraitVideo = false, currentlyFullscreen = true))
        assertNull(OrientationPolicy.fullscreenForTilt(
            OrientationPolicy.DeviceTilt.LANDSCAPE, portraitVideo = false, currentlyFullscreen = true))
    }

    @Test fun portraitStreamNeverForcedSideways() {
        assertNull(OrientationPolicy.fullscreenForTilt(
            OrientationPolicy.DeviceTilt.LANDSCAPE, portraitVideo = true, currentlyFullscreen = false))
        assertNull(OrientationPolicy.fullscreenForTilt(
            OrientationPolicy.DeviceTilt.PORTRAIT, portraitVideo = true, currentlyFullscreen = true))
    }

    @Test fun lineCyclingBounded() {
        assertTrue(ReconnectPolicy.shouldCycleLines(0, 4))
        assertTrue(ReconnectPolicy.shouldCycleLines(2, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(3, 4))
        assertFalse(ReconnectPolicy.shouldCycleLines(0, 0))
    }
}
