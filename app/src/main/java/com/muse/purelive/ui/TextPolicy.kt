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
        val end = it.next()
        return if (end > 0) trimmed.substring(0, end) else fallback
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
