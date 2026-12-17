package com.muse.purelive.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerKernelPolicyTest {
    @Test fun parseDefaultsToAutoForOldOrCorruptData() {
        assertEquals(PlayerKernel.AUTO, PlayerKernelPolicy.parse(null))
        assertEquals(PlayerKernel.AUTO, PlayerKernelPolicy.parse(""))
        assertEquals(PlayerKernel.AUTO, PlayerKernelPolicy.parse("bogus"))
        assertEquals(PlayerKernel.AUTO, PlayerKernelPolicy.parse("AUTO"))
        assertEquals(PlayerKernel.AUTO, PlayerKernelPolicy.parse("auto"))
    }

    @Test fun parseAcceptsStoredNamesAndLogSpellings() {
        assertEquals(PlayerKernel.MEDIA3, PlayerKernelPolicy.parse("MEDIA3"))
        assertEquals(PlayerKernel.MEDIA3, PlayerKernelPolicy.parse(" media3 "))
        assertEquals(PlayerKernel.MPV, PlayerKernelPolicy.parse("MPV"))
        assertEquals(PlayerKernel.MPV, PlayerKernelPolicy.parse("mpv"))
        assertEquals(PlayerKernel.MPV, PlayerKernelPolicy.parse("libmpv"))
    }

    @Test fun logNameRoundTripsThroughParse() {
        PlayerKernel.entries.forEach { kernel ->
            assertEquals(kernel, PlayerKernelPolicy.parse(PlayerKernelPolicy.logName(kernel)))
        }
        assertEquals("auto", PlayerKernelPolicy.logName(PlayerKernel.AUTO))
        assertEquals("media3", PlayerKernelPolicy.logName(PlayerKernel.MEDIA3))
        assertEquals("mpv", PlayerKernelPolicy.logName(PlayerKernel.MPV))
    }

    @Test fun initialEnginePerKernel() {
        assertEquals(PlaybackEngine.MEDIA3, PlayerKernelPolicy.initialEngine(PlayerKernel.AUTO))
        assertEquals(PlaybackEngine.MEDIA3, PlayerKernelPolicy.initialEngine(PlayerKernel.MEDIA3))
        assertEquals(PlaybackEngine.MPV, PlayerKernelPolicy.initialEngine(PlayerKernel.MPV))
    }

    @Test fun onlyMedia3ModeForbidsMpvFallback() {
        assertTrue(PlayerKernelPolicy.allowsMpvFallback(PlayerKernel.AUTO))
        assertFalse(PlayerKernelPolicy.allowsMpvFallback(PlayerKernel.MEDIA3))
        assertTrue(PlayerKernelPolicy.allowsMpvFallback(PlayerKernel.MPV))
    }

    @Test fun allLinesFailedRefreshesFirstThenDecidesByKernel() {
        val refresh = PlayerKernelPolicy.AllLinesFailedAction.REFRESH_LINES
        val mpv = PlayerKernelPolicy.AllLinesFailedAction.MPV_FALLBACK
        val fail = PlayerKernelPolicy.AllLinesFailedAction.FAIL_MEDIA3_ONLY
        // Fresh-line re-fetch first in AUTO and MEDIA3 alike.
        assertEquals(refresh, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.AUTO, true))
        assertEquals(refresh, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.MEDIA3, true))
        // No refresh left: AUTO falls back, MEDIA3 fails explicitly.
        assertEquals(mpv, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.AUTO, false))
        assertEquals(fail, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.MEDIA3, false))
        // MPV mode never starts Media3; retained lines stay on libmpv.
        assertEquals(mpv, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.MPV, true))
        assertEquals(mpv, PlayerKernelPolicy.onAllMedia3LinesFailed(PlayerKernel.MPV, false))
    }

    @Test fun refreshFailureDecidesByKernel() {
        assertEquals(
            PlayerKernelPolicy.AllLinesFailedAction.MPV_FALLBACK,
            PlayerKernelPolicy.onRefreshFailed(PlayerKernel.AUTO))
        assertEquals(
            PlayerKernelPolicy.AllLinesFailedAction.FAIL_MEDIA3_ONLY,
            PlayerKernelPolicy.onRefreshFailed(PlayerKernel.MEDIA3))
        assertEquals(
            PlayerKernelPolicy.AllLinesFailedAction.MPV_FALLBACK,
            PlayerKernelPolicy.onRefreshFailed(PlayerKernel.MPV))
    }

    @Test fun media3OnlyFailureMessagePointsAtSetting() {
        val msg = PlayerKernelPolicy.media3OnlyFailureMessage()
        assertTrue(msg.contains("Media3"))
        assertTrue(msg.contains("自动"))
        assertTrue(msg.contains("libmpv"))
    }
}
