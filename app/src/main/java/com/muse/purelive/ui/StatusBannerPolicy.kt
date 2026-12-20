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
        "重新取流中",           // re-fetching lines…
        "正在重新取流",
        "正在刷新线路",
        "正在打开直播间",
    )

    fun classify(text: String): Kind =
        if (infoMarkers.any { it in text }) Kind.INFO else Kind.TERMINAL

    /**
     * Whether the banner is on screen. Terminal errors always show.
     * Informational notes show while fresh, then follow the control
     * bars: tapping the picture brings the bars (and the note) back,
     * letting them auto-hide takes the note with them.
     */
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
