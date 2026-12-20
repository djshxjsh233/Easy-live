package com.muse.purelive.ui

import java.text.BreakIterator
import java.util.Locale

/** Smoke-test intent extras may only drive a debuggable build.
 * The release APK is exported/launcher-visible, so any other app
 * could otherwise persist settings, pollute shield/history, or
 * force-play an arbitrary URL through those extras. CI smoke runs
 * the debug APK, which stays debuggable. */
object SmokeHookPolicy {
    fun enabled(debuggable: Boolean): Boolean = debuggable
}

object AvatarInitialPolicy {
    /** First grapheme cluster, not first UTF-16 unit: emoji/ZWJ/flag
     * nicknames used to render a lone surrogate replacement glyph. */
    fun firstGrapheme(text: String, fallback: String = "?"): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return fallback
        val it = BreakIterator.getCharacterInstance(Locale.getDefault())
        it.setText(trimmed)
        var end = it.next()
        if (end <= 0) return fallback
        // BreakIterator splits flags (regional-indicator pairs) and
        // ZWJ sequences on some runtimes; extend manually.
        fun codePointAt(i: Int): Int =
            if (i < trimmed.length) Character.codePointAt(trimmed, i) else -1
        fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF
        if (isRegional(codePointAt(0)) && isRegional(codePointAt(end)))
            end += Character.charCount(codePointAt(end))
        while (end < trimmed.length &&
            trimmed[end] == '\u200D' && end + 1 < trimmed.length) {
            end += 1 + Character.charCount(codePointAt(end + 1))
            // Trailing variation selector / skin tone stays attached.
            while (end < trimmed.length &&
                Character.getType(trimmed[end]).toByte() ==
                Character.NON_SPACING_MARK) end++
        }
        return trimmed.substring(0, end)
    }
}

object ViewersPolicy {
    fun format(v: Long): String = when {
        // %.1f万 rounds 99,999,500+ up to 10000.0万; promote earlier.
        v >= 99_999_500L ->
            String.format(Locale.US, "%.1f亿", v / 100_000_000.0)
        v >= 10_000L -> String.format(Locale.US, "%.1f万", v / 10_000.0)
        else -> v.coerceAtLeast(0L).toString()
    }
}
