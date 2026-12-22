package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SsrUnescapePolicyTest {
    @Test fun singlePassConsumesEachEscapeOnce() {
        // Escaped quote and escaped backslash, one level.
        assertEquals("{\"a\":\"b\"}",
            SsrUnescapePolicy.singlePass("{\\\"a\\\":\\\"b\\\"}"))
        // Literal backslash-quote inside a value: \\\" in the
        // blob is an escaped backslash plus an escaped quote,
        // decoding to \\" -- two-pass replace corrupted this.
        assertEquals("x\\\"y",
            SsrUnescapePolicy.singlePass("x\\\\\\\"y"))
        // Other escapes belong to the JSON parser, untouched.
        assertEquals("a\\nb\\u0041",
            SsrUnescapePolicy.singlePass("a\\nb\\u0041"))
        assertEquals("plain", SsrUnescapePolicy.singlePass("plain"))
    }
}
