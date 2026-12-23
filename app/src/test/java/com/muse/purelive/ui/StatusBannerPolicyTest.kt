package com.muse.purelive.ui

import com.muse.purelive.ui.StatusBannerPolicy.Kind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StatusBannerPolicyTest {
    @Test fun `informational notes classify as info`() {
        assertEquals(Kind.INFO,
            StatusBannerPolicy.classify("libmpv 内核播放中"))
        assertEquals(Kind.INFO,
            StatusBannerPolicy.classify("刷新失败，继续播放当前线路：网络错误"))
        assertEquals(Kind.INFO,
            StatusBannerPolicy.classify("Media3 线路全失败，已切 libmpv 兜底内核"))
        assertEquals(Kind.INFO,
            StatusBannerPolicy.classify("线路失效，重新取流中…"))
        assertEquals(Kind.INFO,
            StatusBannerPolicy.classify("正在刷新线路…"))
    }

    @Test fun `terminal failures classify as terminal`() {
        assertEquals(Kind.TERMINAL,
            StatusBannerPolicy.classify("未取到播放线路"))
        assertEquals(Kind.TERMINAL,
            StatusBannerPolicy.classify("播放已结束或线路全部失效"))
        assertEquals(Kind.TERMINAL, StatusBannerPolicy.classify("未开播"))
        assertEquals(Kind.TERMINAL,
            StatusBannerPolicy.classify("libmpv 内核不可用，请在设置里改内核"))
    }

    @Test fun `info expires, terminal stays`() {
        val t0 = 100_000L
        assertTrue(StatusBannerPolicy.isVisible(
            "libmpv 内核播放中", t0, t0 + 4_999, controlsVisible = false))
        assertFalse(StatusBannerPolicy.isVisible(
            "libmpv 内核播放中", t0, t0 + 5_000, controlsVisible = false))
        assertTrue(StatusBannerPolicy.isVisible(
            "未取到播放线路", t0, t0 + 3_600_000, controlsVisible = false))
    }

    @Test fun `expired info follows the control bars`() {
        val t0 = 100_000L
        assertTrue(StatusBannerPolicy.isVisible(
            "继续播放当前线路", t0, t0 + 60_000, controlsVisible = true))
        assertFalse(StatusBannerPolicy.isVisible(
            "继续播放当前线路", t0, t0 + 60_000, controlsVisible = false))
    }

    @Test fun `error banner shows on history even over settings tab`() {
        // Open-from-history failure while tab==3 underneath.
        assertTrue(BannerPolicy.shouldShowError(
            showPlayer = false, showHistory = true, tab = 3))
        assertTrue(BannerPolicy.shouldShowError(
            showPlayer = true, showHistory = false, tab = 3))
        assertTrue(BannerPolicy.shouldShowError(
            showPlayer = false, showHistory = false, tab = 1))
        assertFalse(BannerPolicy.shouldShowError(
            showPlayer = false, showHistory = false, tab = 3))
        assertTrue(BannerPolicy.shouldClearErrorOnNavigate(false))
        assertFalse(BannerPolicy.shouldClearErrorOnNavigate(true))
    }

    @Test fun `recovered playback clears the error banner`() {
        val playing = PlaybackBannerPolicy.Event.MEDIA3_PLAYING
        assertTrue(PlaybackBannerPolicy.shouldClearError(
            playing, useMpv = false, playing = true))
        assertFalse(PlaybackBannerPolicy.shouldClearError(
            playing, useMpv = false, playing = false))
        // Stale Media3 callback behind mpv must not clear mpv error.
        assertFalse(PlaybackBannerPolicy.shouldClearError(
            playing, useMpv = true, playing = true))
        assertTrue(PlaybackBannerPolicy.shouldClearError(
            PlaybackBannerPolicy.Event.MPV_FALLBACK_STARTED,
            useMpv = true, playing = false))
        assertFalse(PlaybackBannerPolicy.shouldClearError(
            PlaybackBannerPolicy.Event.MPV_FALLBACK_STARTED,
            useMpv = false, playing = false))
        assertTrue(PlaybackBannerPolicy.shouldClearError(
            PlaybackBannerPolicy.Event.MANUAL_SWITCH_STARTED,
            useMpv = false, playing = false))
    }

    @Test fun `info banner is not a terminal reselect error`() {
        assertEquals(Kind.INFO, StatusBannerPolicy.classify(
            "刷新失败，继续播放当前线路：网络错误"))
        assertEquals(Kind.TERMINAL, StatusBannerPolicy.classify(
            "播放已结束或线路全部失效"))
    }

    @Test fun `favorites full and empty quality are info not terminal`() {
        // Playback is unaffected; classifying these TERMINAL made
        // the banner permanent and re-picking quality/line reload.
        org.junit.jupiter.api.Assertions.assertEquals(
            StatusBannerPolicy.Kind.INFO,
            StatusBannerPolicy.classify("收藏已满（500），先取消一些再关注"))
        org.junit.jupiter.api.Assertions.assertEquals(
            StatusBannerPolicy.Kind.INFO,
            StatusBannerPolicy.classify("该清晰度暂无播放线路"))
    }

    @Test fun `resync note is info and clears on playing`() {
        assertEquals(Kind.INFO, StatusBannerPolicy.classify("后台返回，画面重同步中…"))
        assertTrue(StatusBannerPolicy.shouldClearOnPlaying("后台返回，画面重同步中…"))
        assertTrue(StatusBannerPolicy.shouldClearOnPlaying("断线重连中…"))
        assertFalse(StatusBannerPolicy.shouldClearOnPlaying("播放已结束"))
        assertFalse(StatusBannerPolicy.shouldClearOnPlaying(null))
    }

    @Test fun `focus and refresh notes expire instead of permanent`() {
        assertEquals(Kind.INFO, StatusBannerPolicy.classify(
            "音频焦点被其他应用占用，恢复后自动继续播放"))
        assertEquals(Kind.INFO, StatusBannerPolicy.classify(
            "刷新进行中，请稍候…"))
        assertEquals(Kind.INFO, StatusBannerPolicy.classify(
            "这个房间信息不完整，暂时不能收藏"))
        // Terminal failures stay terminal.
        assertEquals(Kind.TERMINAL, StatusBannerPolicy.classify(
            "播放已结束或线路全部失效"))
    }
}
