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
     * Flying duration keeping on-screen speed constant regardless of
     * message length: a long message travels viewport+textWidth, so
     * scaling only by speed made long messages crawl and short ones
     * race (and long ones were cut off still visible at the end).
     */
    /**
     * Least-occupied flying track. Assigning by arrival order
     * ((base + i) % tracks) put a new message on a track still busy
     * with a long message while another track sat empty, so texts
     * overlapped mid-screen in busy rooms.
     */
    fun pickTrack(activeTracks: List<Int>, tracks: Int): Int {
        val count = tracks.coerceAtLeast(1)
        return (0 until count).minByOrNull { t -> activeTracks.count { it == t } } ?: 0
    }

    fun flyingDurationMs(speed: Float, viewportPx: Int, textPx: Int): Int {
        val base = durationMs(speed)
        if (viewportPx <= 0) return base
        val distance = viewportPx + textPx.coerceAtLeast(0)
        // Base duration was tuned for a 2x-viewport travel.
        return (base.toFloat() * distance / (2f * viewportPx))
            .roundToInt().coerceIn(2_000, 30_000)
    }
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

    fun truncateKeyword(keyword: String): String =
        keyword.trim().take(MAX_KEYWORD_LENGTH).trimEnd()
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
