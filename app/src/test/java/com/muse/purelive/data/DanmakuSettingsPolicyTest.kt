package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DanmakuSettingsPolicyTest {
    @Test fun defaultsMatchPureLiveStyle() {
        val s = DanmakuSettings()
        assertEquals(true, s.enabled)
        assertEquals(16f, s.fontSize)
        assertEquals(1.0f, s.opacity)
        assertEquals(9000, DanmakuSettingsPolicy.durationMs(s.speed))
        assertEquals(4, DanmakuSettingsPolicy.tracksFor(s.area))
    }

    @Test fun normalizeClampsOutOfRangeValues() {
        val s = DanmakuSettingsPolicy.normalize(
            DanmakuSettings(opacity = 2f, fontSize = 99f, speed = 0.1f, area = 5f))
        assertEquals(1.0f, s.opacity)
        assertEquals(28f, s.fontSize)
        assertEquals(0.5f, s.speed)
        assertEquals(1.0f, s.area)
        val low = DanmakuSettingsPolicy.normalize(
            DanmakuSettings(opacity = 0f, fontSize = 1f, speed = 9f, area = 0f))
        assertEquals(0.2f, low.opacity)
        assertEquals(12f, low.fontSize)
        assertEquals(2.0f, low.speed)
        assertEquals(0.25f, low.area)
    }

    @Test fun tracksScaleWithArea() {
        assertEquals(2, DanmakuSettingsPolicy.tracksFor(0.25f))
        assertEquals(4, DanmakuSettingsPolicy.tracksFor(0.5f))
        assertEquals(6, DanmakuSettingsPolicy.tracksFor(0.75f))
        assertEquals(8, DanmakuSettingsPolicy.tracksFor(1.0f))
    }

    @Test fun fasterSpeedShortensCrossing() {
        assertEquals(18000, DanmakuSettingsPolicy.durationMs(0.5f))
        assertEquals(4500, DanmakuSettingsPolicy.durationMs(2.0f))
    }

    @Test fun normalizeReplacesNaNWithDefaults() {
        val s = DanmakuSettingsPolicy.normalize(DanmakuSettings(
            opacity = Float.NaN, fontSize = Float.NaN,
            speed = Float.NaN, area = Float.NaN))
        assertEquals(1.0f, s.opacity)
        assertEquals(16f, s.fontSize)
        assertEquals(1.0f, s.speed)
        assertEquals(0.5f, s.area)
        assertEquals(9000, DanmakuSettingsPolicy.durationMs(Float.NaN))
    }

    @Test fun flyingDurationKeepsSpeedConstantAcrossLengths() {
        // Short message: travels just over one viewport.
        val short = DanmakuSettingsPolicy.flyingDurationMs(1.0f, 1000, 100)
        // Long message: travels viewport + its own width, takes longer
        // at the same on-screen speed instead of racing.
        val long = DanmakuSettingsPolicy.flyingDurationMs(1.0f, 1000, 1000)
        assertEquals(4950, short)
        assertEquals(9000, long)
        assertEquals(9000, DanmakuSettingsPolicy.flyingDurationMs(1.0f, 0, 100))
    }

    @Test fun tracksCappedByPlayerHeight() {
        // 16:9 box ~600px tall, step 91px: at most 6 tracks fit,
        // area=1.0 alone would assign 8 and spill below the player.
        assertEquals(6, DanmakuSettingsPolicy.tracksForHeight(1.0f, 600, 91f))
        assertEquals(8, DanmakuSettingsPolicy.tracksForHeight(1.0f, 2000, 91f))
        assertEquals(4, DanmakuSettingsPolicy.tracksForHeight(0.5f, 2000, 91f))
        // Unknown height keeps the area count; tiny box keeps 1.
        assertEquals(8, DanmakuSettingsPolicy.tracksForHeight(1.0f, 0, 91f))
        assertEquals(1, DanmakuSettingsPolicy.tracksForHeight(1.0f, 50, 91f))
    }

    @Test fun pickTrackChoosesLeastOccupied() {
        // Empty screen: first track. Track 0 busy: next message must
        // not land on it while others are empty (overlap mid-screen).
        assertEquals(0, DanmakuSettingsPolicy.pickTrack(emptyList(), 4))
        assertEquals(1, DanmakuSettingsPolicy.pickTrack(listOf(0), 4))
        assertEquals(2, DanmakuSettingsPolicy.pickTrack(listOf(0, 1, 0), 4))
        // All equally busy: wraps to the least-loaded (first) track.
        assertEquals(0, DanmakuSettingsPolicy.pickTrack(listOf(0, 1, 2, 3), 4))
        // Degenerate track count never returns an invalid track.
        assertEquals(0, DanmakuSettingsPolicy.pickTrack(listOf(0, 0), 0))
    }
}
