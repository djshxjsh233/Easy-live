package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaybackIntentPolicyTest {
    @Test fun bufferingIsNotPaused() {
        // Icon reads intent only: buffering (isPlaying=false) with
        // intent on still shows ❚❚.
        val s = PlaybackIntentPolicy.State(userIntent = true)
        assertTrue(s.iconPlaying)
        assertTrue(s.effectivePlayWhenReady)
    }

    @Test fun focusLossSuppressesButNeverEndsIntent() {
        val playing = PlaybackIntentPolicy.State(userIntent = true)
        val lost = PlaybackIntentPolicy.onFocusLoss(playing)
        assertTrue(lost.userIntent)
        assertTrue(lost.iconPlaying)
        assertFalse(lost.effectivePlayWhenReady)
        val gained = PlaybackIntentPolicy.onFocusGain(lost)
        assertTrue(gained.effectivePlayWhenReady)
        assertFalse(gained.ducked)
    }

    @Test fun noisyEndsIntent() {
        val s = PlaybackIntentPolicy.onNoisy(
            PlaybackIntentPolicy.State(userIntent = true, ducked = true))
        assertFalse(s.userIntent)
        assertFalse(s.iconPlaying)
        assertFalse(s.effectivePlayWhenReady)
    }

    @Test fun toggleEpochOnlyUserAndRemote() {
        assertTrue(PlaybackIntentPolicy.shouldBumpToggleEpoch(
            PlaybackIntentPolicy.REASON_USER_REQUEST))
        assertTrue(PlaybackIntentPolicy.shouldBumpToggleEpoch(
            PlaybackIntentPolicy.REASON_REMOTE))
        for (reason in listOf(
            PlaybackIntentPolicy.REASON_INTERNAL,
            PlaybackIntentPolicy.REASON_AUDIO_FOCUS_LOSS,
            PlaybackIntentPolicy.REASON_AUDIO_BECOMING_NOISY,
            PlaybackIntentPolicy.REASON_END_OF_MEDIA_ITEM))
            assertFalse(PlaybackIntentPolicy.shouldBumpToggleEpoch(reason))
    }

    @Test fun fallbackIntentSurvivesEngineStop() {
        // Captured before stop, current userIntent preserved across
        // the stop: fallback keeps playing.
        assertTrue(PlaybackIntentPolicy.fallbackIntent(
            captured = true, capturedEpoch = 3,
            current = true, currentEpoch = 3))
        // Noisy since capture (no epoch bump) still wins.
        assertFalse(PlaybackIntentPolicy.fallbackIntent(
            captured = true, capturedEpoch = 3,
            current = false, currentEpoch = 3))
        // Explicit toggle since capture wins outright.
        assertTrue(PlaybackIntentPolicy.fallbackIntent(
            captured = false, capturedEpoch = 3,
            current = true, currentEpoch = 4))
        assertFalse(PlaybackIntentPolicy.fallbackIntent(
            captured = true, capturedEpoch = 3,
            current = false, currentEpoch = 4))
    }
}

class PlaybackTuningPolicyTest {
    @Test fun hlsOffsetAndSpeeds() {
        val cfg = LiveOffsetPolicy.forUrl("https://cdn.example.com/a/b.m3u8?sign=x")
        assertEquals(10_000L, cfg.targetOffsetMs)
        assertEquals(6_000L, cfg.minOffsetMs)
        assertEquals(20_000L, cfg.maxOffsetMs)
        assertEquals(0.97f, cfg.minSpeed)
        assertEquals(1.03f, cfg.maxSpeed)
    }

    @Test fun flvOffsetWidenedForLongPlay() {
        val cfg = LiveOffsetPolicy.forUrl("https://cdn.example.com/a/b.flv?sign=x")
        assertEquals(6_000L, cfg.targetOffsetMs)
        assertEquals(3_000L, cfg.minOffsetMs)
        assertEquals(10_000L, cfg.maxOffsetMs)
    }

    @Test fun longPlayStormAndDowngradeCooldown() {
        val now = 1_000_000L
        val storm = listOf(now - 90_000, now - 40_000, now)
        assertEquals(true, LongPlayPolicy.isStorm(storm, now))
        assertEquals(false, LongPlayPolicy.isStorm(
            listOf(now - 200_000, now - 40_000, now), now))
        assertEquals(true, LongPlayPolicy.shouldDowngrade(
            storm, now, lastDowngradeAtMs = 0L, hasLowerTier = true))
        // Cooldown: no flapping tiers.
        assertEquals(false, LongPlayPolicy.shouldDowngrade(
            storm, now, lastDowngradeAtMs = now - 60_000,
            hasLowerTier = true))
        assertEquals(false, LongPlayPolicy.shouldDowngrade(
            storm, now, lastDowngradeAtMs = 0L, hasLowerTier = false))
    }

    @Test fun flvAdaptRefetchOnceThenStickyHls() {
        assertEquals(true, FlvAdaptPolicy.shouldRefetchFirst(1, true))
        assertEquals(false, FlvAdaptPolicy.shouldRefetchFirst(1, false))
        assertEquals(false, FlvAdaptPolicy.shouldRefetchFirst(2, true))
        assertEquals(false, FlvAdaptPolicy.shouldStickHls(1, true))
        assertEquals(true, FlvAdaptPolicy.shouldStickHls(2, true))
        assertEquals(false, FlvAdaptPolicy.shouldStickHls(2, false))
    }

    @Test fun stallProgressExtendsBounded() {
        assertEquals(true, LongPlayPolicy.stallProgressed(10_000, 13_000, 0))
        assertEquals(false, LongPlayPolicy.stallProgressed(10_000, 11_000, 0))
        assertEquals(false, LongPlayPolicy.stallProgressed(
            10_000, 20_000, LongPlayPolicy.STALL_MAX_EXTENSIONS))
    }

    @Test fun segmentRetryBackoffAndFastFail() {
        assertEquals(3, SegmentRetryPolicy.RETRY_COUNT)
        assertEquals(500L, SegmentRetryPolicy.delayMs(1, 500))
        assertEquals(1_000L, SegmentRetryPolicy.delayMs(2, null))
        assertEquals(2_000L, SegmentRetryPolicy.delayMs(3, 503))
        assertEquals(2_000L, SegmentRetryPolicy.delayMs(9, 503))
        assertEquals(null, SegmentRetryPolicy.delayMs(1, 403))
        assertEquals(null, SegmentRetryPolicy.delayMs(1, 404))
    }

    @Test fun readTimeoutBelowStallWatchdog() {
        assertEquals(5_000, HttpTimeoutPolicy.CONNECT_MS)
        assertEquals(8_000, HttpTimeoutPolicy.READ_MS)
        assertTrue(HttpTimeoutPolicy.READ_MS < 12_000)
    }
}

class AspectFitPolicyTest {
    @Test fun portraitNineSixteenFullWidthNoBars() {
        // 9:16 on a 390dp phone: 390x693, surface spans full width.
        val ratio = 9f / 16f
        assertEquals(693.33f, AspectFitPolicy.portraitBoxHeight(390f, ratio), 0.01f)
        val (w, h) = AspectFitPolicy.fitSize(390f, 693.33f, ratio)
        assertEquals(390f, w, 0.01f)
        assertEquals(693.33f, h, 0.01f)
    }

    @Test fun landscapeFitLetterboxes() {
        val (w, h) = AspectFitPolicy.fitSize(390f, 693f, 16f / 9f)
        assertEquals(390f, w, 0.01f)
        assertEquals(219.375f, h, 0.01f)
    }
}
