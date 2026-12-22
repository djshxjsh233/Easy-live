package com.muse.purelive.data

import kotlin.math.roundToInt

/**
 * Preferred resolution on entering a room, aligned with the
 * original pure_live `preferResolution` /
 * `preferResolutionCellular` settings (PlayerConsts.resolutions):
 * separate Wi-Fi and cellular preferences, default 原画.
 *
 * Selection mirrors the original `_setDefaultResolution`: an exact
 * label match wins; otherwise the preference's level in the fixed
 * option list maps proportionally onto the room's quality ladder
 * (round(level / 4 * (count - 1))). Applied only when a room is
 * freshly opened; a manual quality switch and a line re-fetch keep
 * the user's current quality. Pure policy, unit-tested;
 * persistence lives in [AppSettings].
 */
object PreferResolutionPolicy {
    val OPTIONS: List<String> = listOf("原画", "蓝光8M", "蓝光4M", "超清", "流畅")

    const val DEFAULT: String = "原画"

    /** Unknown / blank stored values fall back to 原画, like the
     * original normalizePreferredResolution. */
    fun normalize(raw: String?): String =
        raw?.trim()?.takeIf { it in OPTIONS } ?: DEFAULT

    /**
     * Index into [labels] (highest quality first, as every site
     * ladder is built) for [prefer]; -1 when the room has no
     * quality ladder at all.
     */
    fun pickIndex(labels: List<String>, prefer: String): Int {
        if (labels.isEmpty()) return -1
        val exact = labels.indexOf(normalize(prefer))
        if (exact != -1) return exact
        val level = OPTIONS.indexOf(normalize(prefer))
        val ratio = level.toFloat() / (OPTIONS.size - 1)
        return (ratio * (labels.size - 1)).roundToInt()
            .coerceIn(0, labels.size - 1)
    }

    /** Which preference applies: cellular transport and no Wi-Fi
     * means the cellular preference, everything else (Wi-Fi,
     * ethernet, unknown) uses the Wi-Fi one, like the original
     * connectivity check (mobile -> cellular, else Wi-Fi). */
    fun useCellular(hasCellular: Boolean, hasWifi: Boolean): Boolean =
        hasCellular && !hasWifi
}

/**
 * Which tier a refresh lands on when the selected tier vanished
 * from the fresh ladder. Falling back to the entry preference
 * (default 原画) jumped a user who had picked 流畅 straight to
 * the top tier on every refresh that dropped their rung; the
 * nearest surviving rung (ties to the lower one, never a jump
 * up) keeps the intent. Ranks are ladder positions, highest
 * first (index 0 = top), matching how every site builds its
 * ladder; [previousIndex] is the selected tier's position in
 * the old ladder.
 */
object QualityKeepPolicy {
    fun nearestIndex(previousIndex: Int, newCount: Int): Int {
        if (newCount <= 0) return -1
        // Same position when it still exists; a vanished bottom
        // rung lands on the new bottom, never wraps to the top.
        return previousIndex.coerceIn(0, newCount - 1)
    }

    /** Nearest by explicit rank values (higher = better); ties
     *  go to the lower rank so a refresh never jumps up. */
    fun nearestByRank(previousRank: Int, newRanks: List<Int>): Int {
        if (newRanks.isEmpty()) return -1
        return newRanks.indices.minWithOrNull(
            compareBy<Int> { kotlin.math.abs(newRanks[it] - previousRank) }
                .thenBy { newRanks[it] }) ?: -1
    }
}
