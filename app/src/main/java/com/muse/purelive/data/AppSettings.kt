package com.muse.purelive.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Danmaku display settings, aligned with pure_live's danmaku settings
 * (enable / opacity / font size / speed / display area / stroke).
 * Pure policy functions are unit-tested; persistence is SharedPreferences.
 */
data class DanmakuSettings(
    val enabled: Boolean = true,
    val opacity: Float = 1.0f,
    val fontSize: Float = 16f,
    /** Speed multiplier: 1.0 = one screen crossing in ~9s. */
    val speed: Float = 1.0f,
    /** Fraction of the player height flying danmaku may occupy. */
    val area: Float = 0.5f,
    val stroke: Boolean = true,
)

object DanmakuSettingsPolicy {
    fun normalize(s: DanmakuSettings): DanmakuSettings {
        // NaN (corrupt prefs) slips through coerceIn and later crashes
        // roundToInt / poisons layout; fall back to defaults per field.
        val d = DanmakuSettings()
        fun finite(v: Float, fallback: Float) = if (v.isFinite()) v else fallback
        return s.copy(
            opacity = finite(s.opacity, d.opacity).coerceIn(0.2f, 1.0f),
            fontSize = finite(s.fontSize, d.fontSize).coerceIn(12f, 28f),
            speed = finite(s.speed, d.speed).coerceIn(0.5f, 2.0f),
            area = finite(s.area, d.area).coerceIn(0.25f, 1.0f),
        )
    }

    /** Tracks that fit the chosen area; at least 1, at most 8. */
    fun tracksFor(area: Float): Int =
        (area.coerceIn(0.25f, 1.0f) * 8).roundToInt().coerceIn(1, 8)

    /** Tracks that also fit the player box height: area/font alone
     * overflowed a 16:9 box in portrait (8 tracks x 1.9em), spilling
     * flying danmaku over the info bar below. Unknown height (0)
     * keeps the area count. */
    fun tracksForHeight(area: Float, heightPx: Int, stepPx: Float): Int {
        val byArea = tracksFor(area)
        if (heightPx <= 0 || stepPx <= 0f || !stepPx.isFinite()) return byArea
        val byHeight = ((heightPx - 12) / stepPx).toInt().coerceAtLeast(1)
        return minOf(byArea, byHeight)
    }

    /** Crossing duration for the speed multiplier. */
    fun durationMs(speed: Float): Int =
        (9000f / (if (speed.isFinite()) speed else 1.0f)
            .coerceIn(0.5f, 2.0f)).roundToInt().coerceIn(3000, 18000)

    /**
     * The one global flying speed (dp per second at speed = 1.0).
     * Every flying message, every track, portrait or fullscreen,
     * moves at exactly this speed times the user's multiplier:
     * duration is derived from distance, never the other way round.
     * The old formula scaled duration with viewport width, so the
     * same message raced in fullscreen and crawled in portrait,
     * and tween's default FastOutSlowIn easing made each message
     * start slow, surge mid-screen and slow again (device report
     * 2026-12-21). 140dp/s sits between the old portrait (~90dp/s)
     * and fullscreen (~190dp/s) averages.
     */
    const val FLYING_SPEED_DP_PER_SEC = 140f

    /** Gap kept behind a message's tail before its track may take
     * the next message, so same-track texts never touch. */
    const val FLYING_TRACK_GAP_DP = 24f

    fun flyingSpeedPxPerSec(speed: Float, density: Float): Float {
        val multiplier = (if (speed.isFinite()) speed else 1.0f)
            .coerceIn(0.5f, 2.0f)
        val d = if (density.isFinite() && density > 0f) density else 1.0f
        return FLYING_SPEED_DP_PER_SEC * d * multiplier
    }

    /**
     * Flying duration at the global speed: the head travels
     * viewport + textWidth (until the tail leaves), so a long
     * message takes proportionally longer at the same px/s.
     * No clamping: a clamp would change the speed.
     */
    fun flyingDurationMs(
        speed: Float, viewportPx: Int, textPx: Int, density: Float,
    ): Int {
        if (viewportPx <= 0) return durationMs(speed)
        val distancePx = viewportPx + textPx.coerceAtLeast(0)
        return (distancePx * 1000f / flyingSpeedPxPerSec(speed, density))
            .roundToInt().coerceAtLeast(1)
    }

    /** How long after entering until this message's tail (plus gap)
     * has cleared the right edge and its track can accept the next
     * message. At uniform speed same-track messages can then never
     * catch up or overlap. */
    fun trackClearDelayMs(speed: Float, textPx: Int, density: Float): Long {
        val d = if (density.isFinite() && density > 0f) density else 1.0f
        val clearPx = textPx.coerceAtLeast(0) + FLYING_TRACK_GAP_DP * d
        return (clearPx * 1000f / flyingSpeedPxPerSec(speed, density))
            .toLong().coerceAtLeast(1L)
    }

    /**
     * First track whose previous message's tail has cleared the
     * entry edge by [nowMs], or null when every track is still
     * blocked (the message then simply does not fly; it stays in
     * the list). Least-occupied assignment alone let a new message
     * enter on top of a same-track tail still at the right edge.
     */
    /**
     * Flying entries capture speed/font at entry, so changing
     * either mid-flight left old-speed messages on screen while
     * new ones entered at the new speed -- same-track catch-up
     * overlap, and track-clear times computed for a speed the
     * tail was not moving at. Clear in-flight entries (and the
     * track-clear table) on a real change; the first
     * composition (prev == null) clears nothing.
     */
    fun shouldClearFlying(
        prevSpeed: Float?, prevFontSize: Float?,
        speed: Float, fontSize: Float,
    ): Boolean = prevSpeed != null && prevFontSize != null &&
        (prevSpeed != speed || prevFontSize != fontSize)

    fun pickClearTrack(clearAtMs: List<Long>, nowMs: Long): Int? =
        clearAtMs.indices.firstOrNull { clearAtMs[it] <= nowMs }
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("purelive_settings", Context.MODE_PRIVATE)

    // Every getter is runCatching: a type-mismatched stored value
    // (old/corrupt/hand-edited prefs) throws ClassCastException
    // from getBoolean/getFloat/getString and crashed on launch.
    fun danmaku(): DanmakuSettings = runCatching {
        DanmakuSettingsPolicy.normalize(
            DanmakuSettings(
                enabled = prefs.getBoolean("danmaku_enabled", true),
                opacity = prefs.getFloat("danmaku_opacity", 1.0f),
                fontSize = prefs.getFloat("danmaku_font_size", 16f),
                speed = prefs.getFloat("danmaku_speed", 1.0f),
                area = prefs.getFloat("danmaku_area", 0.5f),
                stroke = prefs.getBoolean("danmaku_stroke", true),
            )
        )
    }.getOrDefault(DanmakuSettings())

    fun saveDanmaku(s: DanmakuSettings) {
        val n = DanmakuSettingsPolicy.normalize(s)
        prefs.edit()
            .putBoolean("danmaku_enabled", n.enabled)
            .putFloat("danmaku_opacity", n.opacity)
            .putFloat("danmaku_font_size", n.fontSize)
            .putFloat("danmaku_speed", n.speed)
            .putFloat("danmaku_area", n.area)
            .putBoolean("danmaku_stroke", n.stroke)
            .apply()
    }

    fun themeMode(): ThemeMode = runCatching {
        ThemeModePolicy.parse(prefs.getString("theme_mode", null))
    }.getOrDefault(ThemeMode.SYSTEM)

    fun saveThemeMode(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
    }

    /** Player kernel choice; absent on old installs -> AUTO. */
    fun playerKernel(): PlayerKernel = runCatching {
        PlayerKernelPolicy.parse(prefs.getString("player_kernel", null))
    }.getOrDefault(PlayerKernel.AUTO)

    fun savePlayerKernel(kernel: PlayerKernel) {
        prefs.edit().putString("player_kernel", kernel.name).apply()
    }

    /** Picture ratio mode (original videoFitIndex); absent on old
     * installs -> 默认比例, the previous always-original behaviour. */
    fun videoFit(): com.muse.purelive.player.VideoFitMode = runCatching {
        com.muse.purelive.player.VideoFitPolicy.parse(
            prefs.getString("video_fit", null))
    }.getOrDefault(com.muse.purelive.player.VideoFitMode.CONTAIN)

    fun saveVideoFit(mode: com.muse.purelive.player.VideoFitMode) {
        prefs.edit().putString("video_fit", mode.name).apply()
    }

    /** Preferred resolution on entering a room (original
     * preferResolution / preferResolutionCellular); absent on old
     * installs -> 原画, the previous always-highest behaviour. */
    fun preferResolution(cellular: Boolean): String = runCatching {
        PreferResolutionPolicy.normalize(prefs.getString(
            if (cellular) "prefer_resolution_cellular" else "prefer_resolution", null))
    }.getOrDefault(PreferResolutionPolicy.DEFAULT)

    fun savePreferResolution(cellular: Boolean, value: String) {
        prefs.edit().putString(
            if (cellular) "prefer_resolution_cellular" else "prefer_resolution",
            PreferResolutionPolicy.normalize(value)).apply()
    }

    /** POST_NOTIFICATIONS asked once already; a denial is respected
     * instead of re-asking on every room (Settings links to the
     * system page as the way back). */
    fun notificationAsked(): Boolean = runCatching {
        prefs.getBoolean("notification_asked", false)
    }.getOrDefault(false)

    fun saveNotificationAsked() {
        prefs.edit().putBoolean("notification_asked", true).apply()
    }

    fun searchHistory(): List<SearchHistoryEntry> = runCatching {
        val arr = JSONArray(prefs.getString("search_history", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val site = o.optString("site"); val kw = o.optString("keyword")
            if (site.isBlank() || kw.isBlank()) null
            else SearchHistoryEntry(site, kw)
        }.let { SearchHistoryPolicy.normalize(it) }
    }.getOrDefault(emptyList())

    fun shieldWords(): List<String> = runCatching {
        val arr = JSONArray(prefs.getString("danmaku_shield_words", "[]") ?: "[]")
        DanmakuShieldPolicy.normalize(
            (0 until arr.length()).map { arr.optString(it) })
    }.getOrDefault(emptyList())

    fun saveShieldWords(words: List<String>) {
        val arr = JSONArray()
        DanmakuShieldPolicy.normalize(words).forEach { arr.put(it) }
        prefs.edit().putString("danmaku_shield_words", arr.toString()).apply()
    }

    fun saveSearchHistory(entries: List<SearchHistoryEntry>) {
        val arr = JSONArray()
        entries.take(SearchHistoryPolicy.MAX_ENTRIES).forEach {
            arr.put(JSONObject().put("site", it.site).put("keyword", it.keyword))
        }
        prefs.edit().putString("search_history", arr.toString()).apply()
    }
}

/** Theme mode, aligned with pure_live (System / Dark / Light, default
 * System, persisted). Unknown stored values fall back to System. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

object ThemeModePolicy {
    fun parse(raw: String?): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    /** Whether the dark scheme applies for [mode] given the system state. */
    fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    /** Status/navigation bar icons must contrast with the app
     *  background behind them: dark icons on the light theme, light
     *  icons on dark theme and over fullscreen video (black).
     *  The platform theme defaults to light icons, which were
     *  invisible white-on-white in light mode (user 2026-12-19). */
    fun lightSystemBarIcons(darkTheme: Boolean, fullscreen: Boolean): Boolean =
        !darkTheme && !fullscreen
    fun label(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
    }
}

/** One remembered keyword search (site + keyword), newest first. */
data class SearchHistoryEntry(val site: String, val keyword: String)

object SearchHistoryPolicy {
    const val MAX_ENTRIES = 20
    /** Stored keyword cap: a pasted paragraph must not bloat prefs
     *  or the history row; ~100 chars keeps any real anchor name. */
    const val MAX_KEYWORD_LENGTH = 100

    fun truncateKeyword(keyword: String): String {
        // Code-point cut: UTF-16 take() could split a surrogate
        // pair and store a lone high surrogate.
        val s = keyword.trim()
        if (s.codePointCount(0, s.length) <= MAX_KEYWORD_LENGTH)
            return s.trimEnd()
        return s.substring(0,
            s.offsetByCodePoints(0, MAX_KEYWORD_LENGTH)).trimEnd()
    }
    /** Record a search: trimmed, blanks ignored, an existing same
     * site+keyword moves to the front instead of duplicating, capped. */
    fun record(
        current: List<SearchHistoryEntry>, site: String, keyword: String,
    ): List<SearchHistoryEntry> {
        val kw = truncateKeyword(keyword)
        val cleanSite = site.trim()
        // Only the five playable sites may enter history; a foreign
        // site row searched nothing and showed no chip selected.
        if (kw.isEmpty() || cleanSite !in SavedRoomPolicy.SITES)
            return current
        val entry = SearchHistoryEntry(cleanSite, kw)
        // Case-insensitive dedupe: "ABC" then "abc" is one search,
        // not two history rows.
        return (listOf(entry) + current.filter {
            !(it.site.trim() == cleanSite &&
                it.keyword.equals(kw, ignoreCase = true))
        }).take(MAX_ENTRIES)
    }
    fun remove(
        current: List<SearchHistoryEntry>, entry: SearchHistoryEntry,
    ): List<SearchHistoryEntry> = current.filter { it != entry }
    /** Read-back cleanup for stored entries (old/corrupt prefs):
     * trim, drop blanks, dedupe site+keyword keeping newest first,
     * cap. Without it duplicates displayed twice and deleting one
     * row removed both. */
    fun normalize(
        entries: List<SearchHistoryEntry>,
    ): List<SearchHistoryEntry> = entries
        .map { SearchHistoryEntry(it.site.trim(), truncateKeyword(it.keyword)) }
        .filter { it.site in SavedRoomPolicy.SITES &&
            it.keyword.isNotEmpty() }
        .distinctBy { it.site to it.keyword.lowercase() }
        .take(MAX_ENTRIES)
}
