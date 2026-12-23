package com.muse.purelive.ui

/**
 * Pure classification/expiry for the fullscreen status banner,
 * JVM-testable.
 *
 * The banner used to show error/engineNote verbatim forever: an
 * informational note like "libmpv 内核播放中" or "刷新失败，继续
 * 播放当前线路" sat over the picture for the whole room, exactly
 * like a terminal failure. Informational notes now expire after a
 * few seconds (and reappear with the control bars, which the user
 * summons); terminal errors stay until superseded.
 */
object StatusBannerPolicy {
    enum class Kind { INFO, TERMINAL }

    /** How long an informational note stays up on its own. */
    const val INFO_TTL_MS = 5_000L

    // Substrings marking a note as informational/transient: the
    // picture is (or is about to be) playing, so the note must not
    // become a permanent overlay. Anything unrecognised is treated
    // as terminal -- hiding a real failure is worse than showing
    // an extra note.
    private val infoMarkers = listOf(
        "内核播放中",           // libmpv 内核播放中
        "继续播放当前线路",     // refresh failed, current lines keep playing
        "已切 libmpv",          // fallback notes: …已切 libmpv 兜底内核
        "重连中",               // reconnecting…
        "重同步",               // 后台返回，画面重同步中…
        "重新取流中",           // re-fetching lines…
        "正在重新取流",
        "正在刷新线路",
        "正在打开直播间",
        "音频焦点",             // focus held by another app: resumes on gain
        "刷新进行中",           // manual refresh already running
        "信息不完整",           // favorite toggle feedback, playback fine
        "收藏已满",             // favorites cap: playback unaffected
        "暂无播放线路",         // quality with no lines: current tier keeps playing
    )

    fun classify(text: String): Kind =
        if (infoMarkers.any { it in text }) Kind.INFO else Kind.TERMINAL

    /**
     * Whether the banner is on screen. Terminal errors always show.
     * Informational notes show while fresh, then follow the control
     * bars: tapping the picture brings the bars (and the note) back,
     * letting them auto-hide takes the note with them.
     */
    /** Playing again clears transient reconnect/resync notes. */
    fun shouldClearOnPlaying(text: String?): Boolean =
        text != null && ("重连" in text || "重同步" in text)

    fun isVisible(
        text: String,
        shownAtMs: Long,
        nowMs: Long,
        controlsVisible: Boolean,
    ): Boolean = when (classify(text)) {
        Kind.TERMINAL -> true
        Kind.INFO -> controlsVisible ||
            (nowMs - shownAtMs) in 0 until INFO_TTL_MS
    }
}

/**
 * Which page the global error banner belongs to. Opening a room
 * from History while the Settings tab was selected underneath set
 * the error, but the banner condition only looked at the player
 * and the tab, so the failure was invisible on the history page.
 */
object BannerPolicy {
    fun shouldShowError(
        showPlayer: Boolean, showHistory: Boolean, tab: Int,
    ): Boolean = showPlayer || showHistory || tab != 3

    /** Navigating tabs/sites outside the player drops a stale
     *  room-open error instead of carrying it to the next page. */
    fun shouldClearErrorOnNavigate(showPlayer: Boolean): Boolean =
        !showPlayer
}

/**
 * When a standing playback error banner must clear because
 * playback demonstrably recovered: Media3 actually playing again,
 * the libmpv fallback actually starting, or a manual line switch
 * actually starting. Without this a recovered room kept the old
 * failure text over healthy video until the next room switch.
 */
object PlaybackBannerPolicy {
    enum class Event {
        MEDIA3_PLAYING, MPV_FALLBACK_STARTED, MANUAL_SWITCH_STARTED,
    }

    fun shouldClearError(
        event: Event, useMpv: Boolean, playing: Boolean,
    ): Boolean = when (event) {
        // A stale Media3 playing callback behind the mpv surface
        // must not clear an mpv error, and vice versa the fallback
        // start only clears once mpv is the engine taking over.
        Event.MEDIA3_PLAYING -> !useMpv && playing
        Event.MPV_FALLBACK_STARTED -> useMpv
        Event.MANUAL_SWITCH_STARTED -> true
    }
}
