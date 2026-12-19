package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class KuaishouDanmakuPolicyTest {
    @Test fun `empty server cursor keeps previous cursor`() {
        assertEquals("abc", KuaishouDanmakuPolicy.mergeCursor("abc", ""))
        assertEquals("def", KuaishouDanmakuPolicy.mergeCursor("abc", "def"))
    }

    @Test fun `identical content from different users is not deduped away`() {
        val a = KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "甲", "666")
        val b = KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "乙", "666")
        assertNotEquals(a, b)
        // Nothing to tell messages apart: do not dedupe at all.
        assertNull(KuaishouDanmakuPolicy.dedupeKey("", 0L, "", "", "666"))
        assertEquals("42", KuaishouDanmakuPolicy.dedupeKey("42", 0L, "", "", "666"))
    }
}
