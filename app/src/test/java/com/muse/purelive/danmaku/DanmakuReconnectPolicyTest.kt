package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuReconnectPolicyTest {
    @Test fun backoffGrowsAndCaps() {
        assertEquals(2_000L, DanmakuReconnectPolicy.backoffMs(0))
        assertEquals(4_000L, DanmakuReconnectPolicy.backoffMs(1))
        assertEquals(16_000L, DanmakuReconnectPolicy.backoffMs(3))
        assertEquals(30_000L, DanmakuReconnectPolicy.backoffMs(4))
        assertEquals(30_000L, DanmakuReconnectPolicy.backoffMs(20))
    }

    @Test fun onlyCurrentConnectionSchedulesOnce() {
        assertTrue(DanmakuReconnectPolicy.shouldSchedule(false, true, false))
        assertFalse(DanmakuReconnectPolicy.shouldSchedule(true, true, false)) // user left room
        assertFalse(DanmakuReconnectPolicy.shouldSchedule(false, false, false)) // stale socket
        assertFalse(DanmakuReconnectPolicy.shouldSchedule(false, true, true)) // already pending
    }

    @Test fun hostRotationWraps() {
        assertEquals(1, DanmakuReconnectPolicy.nextHostIndex(0, 3))
        assertEquals(0, DanmakuReconnectPolicy.nextHostIndex(2, 3))
        assertEquals(0, DanmakuReconnectPolicy.nextHostIndex(0, 1))
        assertEquals(0, DanmakuReconnectPolicy.nextHostIndex(0, 0))
    }

    @Test fun onlyBoundSessionEmitsLand() {
        assertTrue(DanmakuReconnectPolicy.acceptsSession(3, 3))
        // Captured at bind time for the previous room: a late emit
        // after the switch must not land in the new room.
        assertFalse(DanmakuReconnectPolicy.acceptsSession(2, 3))
        assertFalse(DanmakuReconnectPolicy.acceptsSession(4, 3))
    }

    @Test fun credentialFetchRetriesAreBounded() {
        assertTrue(DanmakuReconnectPolicy.shouldRetryFetch(0))
        assertTrue(DanmakuReconnectPolicy.shouldRetryFetch(
            DanmakuReconnectPolicy.MAX_FETCH_RETRIES - 1))
        assertFalse(DanmakuReconnectPolicy.shouldRetryFetch(
            DanmakuReconnectPolicy.MAX_FETCH_RETRIES))
    }

    @Test fun authRejectionRefreshesCredentialsBounded() {
        val refresh = DanmakuReconnectPolicy.AuthRefreshAction.REFRESH_CREDENTIALS
        val giveUp = DanmakuReconnectPolicy.AuthRefreshAction.GIVE_UP
        assertEquals(refresh, DanmakuReconnectPolicy.authRefreshAction(0))
        assertEquals(refresh, DanmakuReconnectPolicy.authRefreshAction(
            DanmakuReconnectPolicy.MAX_AUTH_REFRESH - 1))
        assertEquals(giveUp, DanmakuReconnectPolicy.authRefreshAction(
            DanmakuReconnectPolicy.MAX_AUTH_REFRESH))
        assertEquals(giveUp, DanmakuReconnectPolicy.authRefreshAction(99))
    }

    @Test fun initialStatusSameForAllFiveSites() {
        for (site in listOf("哔哩哔哩", "斗鱼", "虎牙", "抖音", "快手"))
            assertEquals("弹幕连接中…",
                DanmakuReconnectPolicy.initialStatus(site))
        assertEquals(null, DanmakuReconnectPolicy.initialStatus("浪Live"))
        assertEquals(null, DanmakuReconnectPolicy.initialStatus(""))
    }

    @Test fun receivedEvidenceLogCadence() {
        assertTrue(DanmakuReconnectPolicy.shouldLogReceived(1))
        assertFalse(DanmakuReconnectPolicy.shouldLogReceived(0))
        assertFalse(DanmakuReconnectPolicy.shouldLogReceived(2))
        assertFalse(DanmakuReconnectPolicy.shouldLogReceived(49))
        assertTrue(DanmakuReconnectPolicy.shouldLogReceived(50))
        assertTrue(DanmakuReconnectPolicy.shouldLogReceived(100))
        assertFalse(DanmakuReconnectPolicy.shouldLogReceived(-50))
    }

    @Test fun batchReceivedThresholdCrossing() {
        // Busy first batch jumps 0 -> 11: equality check missed it.
        assertTrue(DanmakuReconnectPolicy.crossedReceivedThreshold(0, 11))
        assertTrue(DanmakuReconnectPolicy.crossedReceivedThreshold(0, 1))
        assertTrue(DanmakuReconnectPolicy.crossedReceivedThreshold(49, 55))
        assertTrue(DanmakuReconnectPolicy.crossedReceivedThreshold(99, 100))
        assertFalse(DanmakuReconnectPolicy.crossedReceivedThreshold(11, 20))
        assertFalse(DanmakuReconnectPolicy.crossedReceivedThreshold(50, 50))
        assertFalse(DanmakuReconnectPolicy.crossedReceivedThreshold(60, 50))
    }

    @Test fun pollSuccessAfterFailureReannouncesConnected() {
        assertTrue(DanmakuReconnectPolicy.pollRecoveredStatus(
            wasConnected = false, failStreakBefore = 0))
        assertTrue(DanmakuReconnectPolicy.pollRecoveredStatus(
            wasConnected = true, failStreakBefore = 2))
        assertFalse(DanmakuReconnectPolicy.pollRecoveredStatus(
            wasConnected = true, failStreakBefore = 0))
    }

    @Test fun manualRefreshRevivesOnlyDeadDanmaku() {
        assertTrue(DanmakuReconnectPolicy
            .shouldRestartOnManualRefresh(
                manualRefresh = true, isRefresh = true,
                danmakuDead = true))
        // Healthy danmaku survives a manual line refresh.
        assertFalse(DanmakuReconnectPolicy
            .shouldRestartOnManualRefresh(
                manualRefresh = true, isRefresh = true,
                danmakuDead = false))
        // Automatic lease refresh never restarts danmaku.
        assertFalse(DanmakuReconnectPolicy
            .shouldRestartOnManualRefresh(
                manualRefresh = false, isRefresh = true,
                danmakuDead = true))
        assertFalse(DanmakuReconnectPolicy
            .shouldRestartOnManualRefresh(
                manualRefresh = true, isRefresh = false,
                danmakuDead = true))
    }

    @Test fun toggleStopsAndRestartsEngineOnlyWithSession() {
        assertEquals(DanmakuReconnectPolicy.ToggleAction.STOP_ENGINE,
            DanmakuReconnectPolicy.toggleAction(
                enabled = false, hasSession = true))
        assertEquals(DanmakuReconnectPolicy.ToggleAction.RESTART_ENGINE,
            DanmakuReconnectPolicy.toggleAction(
                enabled = true, hasSession = true))
        // No room open: settings toggle must not start an engine.
        assertEquals(DanmakuReconnectPolicy.ToggleAction.NONE,
            DanmakuReconnectPolicy.toggleAction(
                enabled = true, hasSession = false))
        assertEquals(DanmakuReconnectPolicy.ToggleAction.NONE,
            DanmakuReconnectPolicy.toggleAction(
                enabled = false, hasSession = false))
    }
}
