package com.muse.purelive.site

/**
 * Single-pass unescape of an SSR JS-string blob.
 *
 * The blob is JSON escaped one level (\" for a quote, \\ for
 * a backslash). Two sequential replaces -- quotes first, then
 * backslashes -- corrupt sequences where the two interact:
 * an escaped backslash followed by a real quote end, or a
 * literal \\" inside a string value, came out as the wrong
 * characters and the balanced-brace scan / JSON parse then
 * failed or read shifted fields. One left-to-right pass
 * consumes each escape pair exactly once; other escapes
 * (\n, \uXXXX, \/) are left untouched for the JSON parser,
 * which is the layer that owns them.
 */
object SsrUnescapePolicy {
    fun singlePass(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length &&
                (text[i + 1] == '"' || text[i + 1] == '\\')) {
                out.append(text[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
