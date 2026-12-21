package com.muse.purelive.data

/**
 * Player kernel choice, aligned with the original pure_live kernel
 * settings page (kernel switch tile): the user picks the engine
 * instead of the app silently deciding. Pure policy, unit-tested;
 * persistence lives in [AppSettings] like themeMode.
 *
 * - [AUTO]: Media3 first, libmpv fallback when every Media3 line
 *   (and a fresh-line re-fetch) fails. The pre-setting behaviour.
 * - [MEDIA3]: Media3 only. Line rotation / re-fetch still run, but
 *   playback never switches to libmpv; total failure surfaces an
 *   explicit error pointing at this setting.
 * - [MPV]: libmpv from the start, playing the line list as its
 *   playlist. Media3 is never started for the room.
 */
enum class PlayerKernel { AUTO, MEDIA3, MPV }

/** Engine that actually starts a room / handles a failure. */
enum class PlaybackEngine { MEDIA3, MPV }

object PlayerKernelPolicy {
    /**
     * Parse a stored / intent value. Accepts the enum name and the
     * log spellings (auto / media3 / mpv / libmpv), any case; null,
     * blank or unknown values (old installs, corrupt prefs) fall
     * back to [PlayerKernel.AUTO], the previous behaviour.
     */
    fun parse(raw: String?): PlayerKernel = when (raw?.trim()?.lowercase()) {
        "media3" -> PlayerKernel.MEDIA3
        "mpv", "libmpv" -> PlayerKernel.MPV
        else -> PlayerKernel.AUTO
    }

    /** Stable log spelling: kernel=auto|media3|mpv. */
    fun logName(kernel: PlayerKernel): String = when (kernel) {
        PlayerKernel.AUTO -> "auto"
        PlayerKernel.MEDIA3 -> "media3"
        PlayerKernel.MPV -> "mpv"
    }

    fun label(kernel: PlayerKernel): String = when (kernel) {
        PlayerKernel.AUTO -> "自动"
        PlayerKernel.MEDIA3 -> "Media3"
        PlayerKernel.MPV -> "libmpv"
    }

    fun description(kernel: PlayerKernel): String = when (kernel) {
        PlayerKernel.AUTO -> "Media3 优先，FLV+HEVC 线路自动切 libmpv、普通线路自动切回，线路全失败时 libmpv 兜底"
        PlayerKernel.MEDIA3 -> "只用 Media3，失败不切 libmpv（FLV+HEVC 线路 Media3 无法解码，仍自动切 libmpv）"
        PlayerKernel.MPV -> "开播直接用 libmpv 播线路列表"
    }

    /** Engine a freshly opened room starts on. */
    fun initialEngine(kernel: PlayerKernel): PlaybackEngine = when (kernel) {
        PlayerKernel.MPV -> PlaybackEngine.MPV
        PlayerKernel.AUTO, PlayerKernel.MEDIA3 -> PlaybackEngine.MEDIA3
    }

    /** Whether total Media3 failure may hand lines to libmpv. */
    fun allowsMpvFallback(kernel: PlayerKernel): Boolean =
        kernel != PlayerKernel.MEDIA3

    /** What to do when every Media3 line has failed. */
    enum class AllLinesFailedAction {
        /** Re-fetch fresh stream URLs and play them on Media3. */
        REFRESH_LINES,
        /** Hand the retained lines to libmpv. */
        MPV_FALLBACK,
        /** Stop with an explicit error; never touch libmpv. */
        FAIL_MEDIA3_ONLY,
    }

    /**
     * Decision on Media3 exhaustion. A fresh-line re-fetch (when the
     * room is known and the refresh throttle allows) always comes
     * first, in AUTO and MEDIA3 alike; only after that does AUTO
     * fall back to libmpv while MEDIA3 fails explicitly. MPV never
     * starts Media3, so reaching here under MPV means the retained
     * lines belong on libmpv.
     */
    /** Consecutive refresh-then-exhaust cycles before fallback:
     *  the 5s throttle alone never blocked refresh (a batch takes
     *  longer than 5s to exhaust), so libmpv was unreachable. */
    const val MAX_CONSECUTIVE_REFRESH_RECOVERIES = 2

    fun onAllMedia3LinesFailed(
        kernel: PlayerKernel,
        refreshAvailable: Boolean,
        consecutiveRefreshRecoveries: Int = 0,
    ): AllLinesFailedAction = when {
        refreshAvailable && kernel != PlayerKernel.MPV &&
            consecutiveRefreshRecoveries < MAX_CONSECUTIVE_REFRESH_RECOVERIES ->
            AllLinesFailedAction.REFRESH_LINES
        allowsMpvFallback(kernel) -> AllLinesFailedAction.MPV_FALLBACK
        else -> AllLinesFailedAction.FAIL_MEDIA3_ONLY
    }

    /** User-facing total-failure message for the MEDIA3-only mode. */
    fun media3OnlyFailureMessage(): String =
        "Media3 线路全部失败（当前播放器内核：Media3，未切 libmpv）。" +
            "可在设置里把播放器内核改成「自动」或「libmpv」再试。"
}
