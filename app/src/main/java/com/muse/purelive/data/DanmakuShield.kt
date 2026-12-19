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

    /** Trim, drop blanks, dedupe case-insensitively, cap length. */
    fun normalize(words: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return words.mapNotNull { raw ->
            val word = raw.trim().take(MAX_KEYWORD_LENGTH).trimEnd()
            if (word.isEmpty() || !seen.add(word.lowercase())) null else word
        }
    }

    /** Add one keyword; blank or case-insensitive duplicate is a no-op. */
    fun add(current: List<String>, raw: String): List<String> {
        // take() can cut right after a space; trimEnd so the stored
        // keyword never ends with whitespace it can never match.
        val word = raw.trim().take(MAX_KEYWORD_LENGTH).trimEnd()
        if (word.isEmpty()) return current
        if (current.any { it.equals(word, ignoreCase = true) }) return current
        return current + word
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
