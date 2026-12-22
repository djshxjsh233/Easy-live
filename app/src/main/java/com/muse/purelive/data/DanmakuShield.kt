package com.muse.purelive.data

/**
 * Danmaku shield keywords, aligned with pure_live's shieldList
 * (lib/modules/shield + danmaku_controller filter):
 * - adding trims, ignores blanks, dedupes case-insensitively;
 * - a message is shielded when its text contains a keyword as a
 *   substring, case-insensitively (username is not matched).
 * Pure logic only; persistence lives in [AppSettings].
 */
object DanmakuShieldPolicy {
    /** Same input cap as pure_live (maxShieldKeywordLength). */
    const val MAX_KEYWORD_LENGTH = 40
    /** Stored-list cap: matching runs per danmaku message, so an
     *  unbounded list (hand-edited prefs, repeated adds) taxes
     *  every message in busy rooms. */
    const val MAX_WORDS = 200

    /**
     * The stored form of one raw keyword: trim first, then cap.
     * The settings input must not pre-truncate to the cap: leading
     * spaces ate the budget and the tail the user typed was lost
     * before the policy ever saw it.
     */
    fun normalizedWord(raw: String): String {
        // Code-point cap: take(40) could split a surrogate pair
        // (39 ASCII + emoji) storing a lone high surrogate that
        // never matches. trimEnd: cap can cut right after a space.
        val t = raw.trim()
        val end = t.offsetByCodePoints(0,
            minOf(MAX_KEYWORD_LENGTH, t.codePointCount(0, t.length)))
        return t.substring(0, end).trimEnd()
    }
    fun wasTruncated(raw: String): Boolean {
        val t = raw.trim()
        return t.codePointCount(0, t.length) > MAX_KEYWORD_LENGTH
    }

    /** Trim, drop blanks, dedupe case-insensitively, cap length
     *  and list size. */
    fun normalize(words: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return words.mapNotNull { raw ->
            val word = normalizedWord(raw)
            if (word.isEmpty() || !seen.add(word.lowercase())) null else word
        }.take(MAX_WORDS)
    }

    /** Add one keyword; blank, case-insensitive duplicate, or a
     *  full list is a no-op. */
    fun add(current: List<String>, raw: String): List<String> {
        val word = normalizedWord(raw)
        if (word.isEmpty()) return current
        if (current.any { it.equals(word, ignoreCase = true) }) return current
        if (current.size >= MAX_WORDS) return current
        return current + word
    }

    enum class AddOutcome { ADDED, ADDED_TRUNCATED, BLANK, DUPLICATE, FULL }

    /** Why an add would (not) take effect, for settings feedback:
     *  a silent no-op read as the button being broken. */
    fun addOutcome(current: List<String>, raw: String): AddOutcome {
        val word = normalizedWord(raw)
        return when {
            word.isEmpty() -> AddOutcome.BLANK
            current.any { it.equals(word, ignoreCase = true) } ->
                AddOutcome.DUPLICATE
            current.size >= MAX_WORDS -> AddOutcome.FULL
            wasTruncated(raw) -> AddOutcome.ADDED_TRUNCATED
            else -> AddOutcome.ADDED
        }
    }

    /** Remove one keyword (case-insensitive exact match). */
    fun remove(current: List<String>, word: String): List<String> =
        current.filterNot { it.equals(word.trim(), ignoreCase = true) }

    /**
     * The keyword shielding [text], or null when it passes. Substring
     * match, case-insensitive; blank keywords never match.
     */
    fun matchedKeyword(text: String, words: List<String>): String? =
        words.firstOrNull { it.isNotBlank() && text.contains(it.trim(), ignoreCase = true) }

}
