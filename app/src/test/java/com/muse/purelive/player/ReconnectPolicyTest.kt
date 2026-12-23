package com.muse.purelive.player

import com.muse.purelive.player.BackgroundResyncPolicy
import com.muse.purelive.player.FrozenFramePolicy
import com.muse.purelive.player.WatchdogPolicy
import com.muse.purelive.player.ReconnectPolicy.Action
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReconnectPolicyTest {
    @Test fun transientErrorRetriesSameLineFirst() {
        assertEquals(Action.RETRY_SAME_LINE, ReconnectPolicy.decide(true, 0, 0, 3))
        assertEquals(Action.NEXT_LINE, ReconnectPolicy.decide(true, 1, 0, 3))
    }

    @Test fun retriesExhaustedMovesToNextLine() {
        assertEquals(Action.NEXT_LINE, ReconnectPolicy.decide(true, 2, 0, 3))
    }

    @Test fun lastLineExhaustedGivesUp() {
        assertEquals(Action.GIVE_UP, ReconnectPolicy.decide(true, 2, 2, 3))
        assertEquals(Action.GIVE_UP, ReconnectPolicy.decide(true, 2, 0, 1))
    }

    @Test fun nonTransientSkipsSameLineRetry() {
        assertEquals(Action.NEXT_LINE, ReconnectPolicy.decide(false, 0, 0, 2))
        assertEquals(Action.GIVE_UP, ReconnectPolicy.decide(false, 0, 0, 1))
    }

    @Test fun backoffGrowsAndCaps() {
        assertEquals(1_000L, ReconnectPolicy.backoffMs(0))
        assertEquals(2_000L, ReconnectPolicy.backoffMs(1))
        assertEquals(4_000L, ReconnectPolicy.backoffMs(5))
    }

    @Test fun transientErrorCodes() {
        assertTrue(ReconnectPolicy.isTransientErrorCode(1002)) // timeout
        assertTrue(ReconnectPolicy.isTransientErrorCode(1003)) // behind live window
        assertTrue(ReconnectPolicy.isTransientErrorCode(2001)) // IO network connection failed
        assertFalse(ReconnectPolicy.isTransientErrorCode(4003)) // decoder init failed
        assertFalse(ReconnectPolicy.isTransientErrorCode(3003)) // container format unsupported
    }

    @Test fun stallWatchdogOnlyArmsWhileBufferingAndWanted() {
        assertTrue(WatchdogPolicy.shouldArmStall(true, true, true))
        assertFalse(WatchdogPolicy.shouldArmStall(false, true, true)) // already playing
        assertFalse(WatchdogPolicy.shouldArmStall(true, false, true)) // user paused
        assertFalse(WatchdogPolicy.shouldArmStall(true, true, false)) // no lines loaded
        // Focus-suppressed buffering is not a dead line.
        assertFalse(WatchdogPolicy.shouldArmStall(
            true, true, true, suppressed = true))
    }

    @Test fun frameWatchdogOnlyArmsBeforeFirstFrameWhileWanted() {
        assertTrue(WatchdogPolicy.shouldArmFrame(false, true, true))
        assertFalse(WatchdogPolicy.shouldArmFrame(true, true, true)) // frame already rendered
        assertFalse(WatchdogPolicy.shouldArmFrame(false, false, true)) // user paused
        assertFalse(WatchdogPolicy.shouldArmFrame(false, true, false)) // no lines loaded
        assertFalse(WatchdogPolicy.shouldArmFrame(false, true, true, foreground = false)) // background audio
        assertFalse(WatchdogPolicy.shouldArmFrame(
            false, true, true, suppressed = true)) // focus suppressed
    }

    @Test fun frozenFrameOnlyWhenPlayingForegroundAndStale() {
        val now = 100_000L
        // frame 13s ago, playing in foreground -> frozen (12s rule)
        assertTrue(FrozenFramePolicy.isFrozen(now, now - 13_000, true, true, true, false, true))
        // frame 9s ago: inside the 12s window, not frozen yet
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 9_000, true, true, true, false, true))
        assertEquals(12_000L, FrozenFramePolicy.FROZEN_TIMEOUT_MS)
        // frame 3s ago -> still alive
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 3_000, true, true, true, false, true))
        // no first frame yet -> black-screen watchdog owns it
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 13_000, false, true, true, false, true))
        // user paused -> not frozen
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 13_000, true, false, true, false, true))
        // background audio playback -> frames legitimately stop
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 13_000, true, true, false, false, true))
        // buffering -> stall watchdog owns it
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 13_000, true, true, true, true, true))
        // no lines / no frame clock yet
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 13_000, true, true, true, false, false))
        assertFalse(FrozenFramePolicy.isFrozen(now, 0L, true, true, true, false, true))
        // Handed to libmpv: stopped Media3 frame ageing is not frozen.
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 60_000, true, true, true, false, true, fallbackActive = true))
        // Audio-focus suppression stops frames legitimately.
        assertFalse(FrozenFramePolicy.isFrozen(now, now - 60_000, true, true, true, false, true, suppressed = true))
    }

    @Test fun backgroundResyncOnlyAfterLongStayWhilePlaying() {
        assertTrue(BackgroundResyncPolicy.shouldResync(31_000, true, true))
        assertTrue(BackgroundResyncPolicy.shouldResync(600_000, true, true))
        assertFalse(BackgroundResyncPolicy.shouldResync(5_000, true, true))
        assertFalse(BackgroundResyncPolicy.shouldResync(600_000, false, true))
        assertFalse(BackgroundResyncPolicy.shouldResync(600_000, true, false))
        // Lease refresh restarted the line 5s ago in background:
        // resyncing again on return double-buffers it.
        assertFalse(BackgroundResyncPolicy.shouldResync(
            600_000, true, true, msSinceLastStart = 5_000))
        assertTrue(BackgroundResyncPolicy.shouldResync(
            600_000, true, true, msSinceLastStart = 60_000))
    }

    @Test fun lineLeaseRefreshOnlyWhilePlayingWithLines() {
        assertTrue(LineLeasePolicy.shouldRefresh(true, true))
        assertFalse(LineLeasePolicy.shouldRefresh(false, true)) // paused
        assertFalse(LineLeasePolicy.shouldRefresh(true, false)) // left room
        assertEquals(100_000L, LineLeasePolicy.LEASE_REFRESH_MS)
    }

    @Test fun resumeOnEndedStreamRecoversImmediately() {
        assertTrue(EndedResumePolicy.shouldRecoverOnResume(
            ended = true, playWhenReady = true, hasLines = true, fallbackActive = false))
        assertFalse(EndedResumePolicy.shouldRecoverOnResume(
            ended = false, playWhenReady = true, hasLines = true, fallbackActive = false))
        assertFalse(EndedResumePolicy.shouldRecoverOnResume(
            ended = true, playWhenReady = false, hasLines = true, fallbackActive = false))
        assertFalse(EndedResumePolicy.shouldRecoverOnResume(
            ended = true, playWhenReady = true, hasLines = false, fallbackActive = false))
        // libmpv owns the room: Media3 must not restart behind it.
        assertFalse(EndedResumePolicy.shouldRecoverOnResume(
            ended = true, playWhenReady = true, hasLines = true, fallbackActive = true))
    }

    @Test fun lineLeaseSameUrlRenotifiesAfterGap() {
        val age = LineLeasePolicy.LEASE_REFRESH_MS + 5_000
        // Fresh URL past the lease age: notify at once.
        assertTrue(LineLeasePolicy.shouldNotify(age, false, 0))
        // Same URL just notified: no fetch loop every poll.
        assertFalse(LineLeasePolicy.shouldNotify(age, true, 2_000))
        // Same URL, refresh failed / returned identical URL:
        // re-notify after the gap, ahead of the ~125s cut.
        assertTrue(LineLeasePolicy.shouldNotify(
            age, true, LineLeasePolicy.RENOTIFY_MS))
        // Young line never notifies.
        assertFalse(LineLeasePolicy.shouldNotify(50_000, false, 999_999))
    }

    @Test fun recoveryBudgetResetsOnlyAfterSustainedPlay() {
        assertEquals(30_000L, ReconnectPolicy.SUSTAINED_PLAY_MS)
        val start = 1_000_000L
        assertTrue(ReconnectPolicy.shouldResetBudget(
            start, start + ReconnectPolicy.SUSTAINED_PLAY_MS, true))
        // Brief stint: no reset, flapping lines still exhaust.
        assertFalse(ReconnectPolicy.shouldResetBudget(
            start, start + 10_000, true))
        assertFalse(ReconnectPolicy.shouldResetBudget(
            start, start + 120_000, false)) // paused meanwhile
        assertFalse(ReconnectPolicy.shouldResetBudget(0L, start, true))
    }

    @Test fun resumeFromIdleReloadsAndRefreshPauseWins() {
        assertTrue(EndedResumePolicy.shouldReloadOnResume(
            idle = true, playWhenReady = true, hasLines = true,
            fallbackActive = false))
        assertFalse(EndedResumePolicy.shouldReloadOnResume(
            idle = true, playWhenReady = true, hasLines = true,
            fallbackActive = true))
        assertFalse(EndedResumePolicy.shouldReloadOnResume(
            idle = false, playWhenReady = true, hasLines = true,
            fallbackActive = false))
        assertTrue(RefreshIntentPolicy.effective(true, true))
        assertFalse(RefreshIntentPolicy.effective(true, false))
        assertFalse(RefreshIntentPolicy.effective(false, true))
    }

    @Test fun refreshToggleAfterCaptureLatestIntentWins() {
        // Pause then play during refresh: captured pause must not
        // overturn the newer explicit play.
        assertTrue(RefreshIntentPolicy.effective(
            captured = false, capturedEpoch = 1,
            current = true, currentEpoch = 3))
        // Play then pause during refresh: pause wins.
        assertFalse(RefreshIntentPolicy.effective(
            captured = true, capturedEpoch = 1,
            current = false, currentEpoch = 2))
        // No toggle since capture: pause-wins rule unchanged.
        assertFalse(RefreshIntentPolicy.effective(
            captured = true, capturedEpoch = 2,
            current = false, currentEpoch = 2))
        assertFalse(RefreshIntentPolicy.effective(
            captured = false, capturedEpoch = 2,
            current = true, currentEpoch = 2))
        assertTrue(RefreshIntentPolicy.effective(
            captured = true, capturedEpoch = 2,
            current = true, currentEpoch = 2))
    }

    @Test fun watchdogsNeverArmBehindMpvFallback() {
        assertFalse(WatchdogPolicy.shouldArmStall(
            buffering = true, playWhenReady = true, hasLines = true,
            fallbackActive = true))
        assertFalse(WatchdogPolicy.shouldArmFrame(
            hasRenderedFrame = false, playWhenReady = true,
            hasLines = true, fallbackActive = true))
        assertTrue(WatchdogPolicy.shouldArmStall(
            buffering = true, playWhenReady = true, hasLines = true,
            fallbackActive = false))
        assertTrue(WatchdogPolicy.shouldArmFrame(
            hasRenderedFrame = false, playWhenReady = true,
            hasLines = true, fallbackActive = false))
    }

    @Test fun focusLossEpochStopsRefreshResurrecting() {
        // Refresh captured playing intent at epoch 5; permanent
        // focus loss / unplugged headphones bump the epoch and
        // end intent, so arriving lines must stay paused.
        assertFalse(RefreshIntentPolicy.effective(
            captured = true, capturedEpoch = 5,
            current = false, currentEpoch = 6))
    }

    @Test fun leaseRenotifyBacksOffTo48s() {
        assertEquals(6_000L, LineLeasePolicy.renotifyMs(0))
        assertEquals(12_000L, LineLeasePolicy.renotifyMs(1))
        assertEquals(24_000L, LineLeasePolicy.renotifyMs(2))
        assertEquals(48_000L, LineLeasePolicy.renotifyMs(3))
        assertEquals(48_000L, LineLeasePolicy.renotifyMs(9))
        // Same-url renotify respects the failure gap.
        assertFalse(LineLeasePolicy.shouldNotify(
            110_000, sameUrlAsLastNotify = true,
            msSinceLastNotify = 10_000, failures = 2))
        assertTrue(LineLeasePolicy.shouldNotify(
            110_000, sameUrlAsLastNotify = true,
            msSinceLastNotify = 24_000, failures = 2))
    }

    @Test fun refreshSingleFlightAndBackoffGate() {
        // In flight: no duplicate, manual included.
        assertFalse(LineLeasePolicy.shouldStartRefresh(
            inFlight = true, inFlightAgeMs = 7_000,
            nowMs = 100_000, nextAllowedAtMs = 0, manual = false))
        assertFalse(LineLeasePolicy.shouldStartRefresh(
            inFlight = true, inFlightAgeMs = 7_000,
            nowMs = 100_000, nextAllowedAtMs = 0, manual = true))
        // Stale in-flight (lost completion) does not block forever.
        assertTrue(LineLeasePolicy.shouldStartRefresh(
            inFlight = true,
            inFlightAgeMs = LineLeasePolicy.IN_FLIGHT_STALE_MS,
            nowMs = 100_000, nextAllowedAtMs = 0, manual = false))
        // Backoff window blocks auto, manual bypasses it.
        assertFalse(LineLeasePolicy.shouldStartRefresh(
            inFlight = false, inFlightAgeMs = 0,
            nowMs = 100_000, nextAllowedAtMs = 120_000, manual = false))
        assertTrue(LineLeasePolicy.shouldStartRefresh(
            inFlight = false, inFlightAgeMs = 0,
            nowMs = 100_000, nextAllowedAtMs = 120_000, manual = true))
    }

    @Test fun oneShotRecoverySkippedByBackoffRetriesAfterWindow() {
        assertTrue(LineLeasePolicy.isOneShotRecovery("allLinesFailed"))
        assertTrue(LineLeasePolicy.isOneShotRecovery("mpvIdle"))
        assertFalse(LineLeasePolicy.isOneShotRecovery("huyaLease"))
        assertFalse(LineLeasePolicy.isOneShotRecovery("manual"))
        // Backoff: wait out the remaining window, not forever.
        assertEquals(20_000L, LineLeasePolicy.skippedRetryDelayMs(
            inFlight = false, inFlightAgeMs = 0,
            nowMs = 100_000, nextAllowedAtMs = 120_000, manual = false))
        // Single-flight: poll, the in-flight fetch may land lines.
        assertEquals(2_000L, LineLeasePolicy.skippedRetryDelayMs(
            inFlight = true, inFlightAgeMs = 1_000,
            nowMs = 100_000, nextAllowedAtMs = 0, manual = false))
        // Admitted: no retry needed.
        assertEquals(null, LineLeasePolicy.skippedRetryDelayMs(
            inFlight = false, inFlightAgeMs = 0,
            nowMs = 100_000, nextAllowedAtMs = 0, manual = false))
    }

    @Test fun skippedRetryDroppedAfterOtherRefreshSucceeded() {
        assertFalse(LineLeasePolicy.shouldDropSkippedRetry(3, 3))
        assertTrue(LineLeasePolicy.shouldDropSkippedRetry(3, 4))
        assertFalse(LineLeasePolicy.shouldDropSkippedRetry(4, 3))
    }

    @Test fun skippedRetryBudgetCoversInFlightStaleCap() {
        // 2s polls must outlast the 25s in-flight stale cap.
        assertTrue(LineLeasePolicy.MAX_SKIPPED_RETRIES * 2_000L >
            LineLeasePolicy.IN_FLIGHT_STALE_MS)
    }

    @Test fun skippedRetryDroppedByManualSwitch() {
        assertFalse(LineLeasePolicy.shouldDropSkippedRetry(3, 3, 1, 1))
        assertTrue(LineLeasePolicy.shouldDropSkippedRetry(3, 3, 1, 2))
        assertTrue(LineLeasePolicy.shouldDropSkippedRetry(3, 4, 1, 1))
    }

    @Test fun staleCapExceedsSiteFetchBudgets() {
        assertEquals(50_000L, LineLeasePolicy.staleMsForSite("快手"))
        assertEquals(40_000L, LineLeasePolicy.staleMsForSite("抖音"))
        assertEquals(LineLeasePolicy.IN_FLIGHT_STALE_MS,
            LineLeasePolicy.staleMsForSite("虎牙"))
        // A 30s-old kuaishou scan is still legitimately running.
        assertFalse(LineLeasePolicy.shouldStartRefresh(
            inFlight = true, inFlightAgeMs = 30_000L,
            nowMs = 100_000L, nextAllowedAtMs = 0L, manual = true,
            staleMs = LineLeasePolicy.staleMsForSite("快手")))
        assertTrue(LineLeasePolicy.shouldStartRefresh(
            inFlight = true, inFlightAgeMs = 51_000L,
            nowMs = 100_000L, nextAllowedAtMs = 0L, manual = true,
            staleMs = LineLeasePolicy.staleMsForSite("快手")))
    }
}
