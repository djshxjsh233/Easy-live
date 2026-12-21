package com.muse.purelive.ui

/**
 * Two-level settings navigation: level 1 is the entry list only,
 * level 2 is one section's options. Back from a section returns
 * to the entry list; back from the entry list leaves settings.
 * The entry list is the single inventory of settings sections —
 * every pre-refactor settings block maps to exactly one entry.
 */
enum class SettingsSection(val title: String, val icon: String) {
    APPEARANCE("外观", "◐"),
    PLAYER_KERNEL("播放器内核", "▶"),
    RESOLUTION("清晰度设置", "▣"),
    DANMAKU("弹幕设置", "弹"),
    SHIELD_WORDS("弹幕屏蔽词", "⊘"),
    NOTIFICATION("后台播放通知", "🔔"),
    ABOUT("关于", "ⓘ"),
}

object SettingsNavPolicy {
    /** Level-1 entries in display order. */
    val entries: List<SettingsSection> = SettingsSection.entries

    /** Back press result: from a section back to the list (null);
     *  from the list, null stays null and the caller exits. */
    fun back(current: SettingsSection?): SettingsSection? = null

    /** Whether a back press is consumed by settings navigation
     *  (inside a section) instead of leaving the settings tab. */
    fun consumesBack(current: SettingsSection?): Boolean = current != null

    enum class BackAction { TO_LIST, EXIT_SETTINGS }

    /** Entry list back leaves settings (to the previous tab);
     *  it must not fall through to finishing the activity. */
    fun backAction(current: SettingsSection?): BackAction =
        if (current != null) BackAction.TO_LIST else BackAction.EXIT_SETTINGS
}
