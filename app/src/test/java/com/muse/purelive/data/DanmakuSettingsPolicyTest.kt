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

    @Test fun flyingSpeedIsOneGlobalConstant() {
        // 140dp/s at 1.0x, scaled only by density and the user
        // multiplier -- never by viewport width or message length.
        assertEquals(140f, DanmakuSettingsPolicy.FLYING_SPEED_DP_PER_SEC)
        assertEquals(140f, DanmakuSettingsPolicy.flyingSpeedPxPerSec(1.0f, 1.0f))
        assertEquals(420f, DanmakuSettingsPolicy.flyingSpeedPxPerSec(1.0f, 3.0f))
        assertEquals(280f, DanmakuSettingsPolicy.flyingSpeedPxPerSec(2.0f, 1.0f))
        assertEquals(140f, DanmakuSettingsPolicy.flyingSpeedPxPerSec(Float.NaN, 1.0f))
    }

    @Test fun flyingDurationKeepsSpeedConstantAcrossLengths() {
        // Duration = (viewport + text) / global speed. Density 1:
        // 140px/s, so 1100px takes 7857ms and 2000px takes 14286ms;
        // px/s is identical for short and long messages.
        val short = DanmakuSettingsPolicy.flyingDurationMs(1.0f, 1000, 100, 1.0f)
        val long = DanmakuSettingsPolicy.flyingDurationMs(1.0f, 1000, 1000, 1.0f)
        assertEquals(7857, short)
        assertEquals(14286, long)
        // Same dp geometry on a 3x display: same duration.
        assertEquals(short,
            DanmakuSettingsPolicy.flyingDurationMs(1.0f, 3000, 300, 3.0f))
        // Wider viewport (fullscreen) at the same speed takes
        // proportionally longer -- it must not race.
        assertEquals(15714,
            DanmakuSettingsPolicy.flyingDurationMs(1.0f, 2000, 200, 1.0f))
        // 2.0x multiplier halves the duration.
        assertEquals(3929,
            DanmakuSettingsPolicy.flyingDurationMs(2.0f, 1000, 100, 1.0f))
        assertEquals(9000, DanmakuSettingsPolicy.flyingDurationMs(1.0f, 0, 100, 1.0f))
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

    @Test fun pickClearTrackWaitsForTailToClear() {
        val now = 10_000L
        // All tracks free: first track.
        assertEquals(0, DanmakuSettingsPolicy.pickClearTrack(
            listOf(0L, 0L, 0L, 0L), now))
        // Track 0 tail still at the entry edge: next free track.
        assertEquals(1, DanmakuSettingsPolicy.pickClearTrack(
            listOf(now + 500, 0L, 0L, 0L), now))
        // Exactly cleared counts as free.
        assertEquals(0, DanmakuSettingsPolicy.pickClearTrack(
            listOf(now, now + 500), now))
        // Every track blocked: no track, message does not fly
        // instead of overlapping a tail.
        assertEquals(null, DanmakuSettingsPolicy.pickClearTrack(
            listOf(now + 1, now + 500), now))
        assertEquals(null, DanmakuSettingsPolicy.pickClearTrack(
            emptyList(), now))
    }

    @Test fun trackClearDelayCoversTextPlusGap() {
        // 140px text + 24px gap at 140px/s = 1171ms (truncated).
        assertEquals(1171L,
            DanmakuSettingsPolicy.trackClearDelayMs(1.0f, 140, 1.0f))
        // Longer text blocks its track proportionally longer.
        assertEquals(2171L,
            DanmakuSettingsPolicy.trackClearDelayMs(1.0f, 280, 1.0f))
        // Same dp geometry on 3x: same delay.
        assertEquals(1171L,
            DanmakuSettingsPolicy.trackClearDelayMs(1.0f, 420, 3.0f))
    }

    @Test fun speedOrFontChangeClearsFlying() {
        assertEquals(true, DanmakuSettingsPolicy.shouldClearFlying(
            1.0f, 16f, 1.5f, 16f))
        assertEquals(true, DanmakuSettingsPolicy.shouldClearFlying(
            1.0f, 16f, 1.0f, 20f))
        assertEquals(false, DanmakuSettingsPolicy.shouldClearFlying(
            1.0f, 16f, 1.0f, 16f))
        // First composition clears nothing.
        assertEquals(false, DanmakuSettingsPolicy.shouldClearFlying(
            null, null, 1.0f, 16f))
    }
}
