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
}
