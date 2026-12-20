package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinDanmakuIdPolicyTest {
    @Test fun `missing numeric id is empty never zero`() {
        assertEquals("", DouyinDanmakuIdPolicy.normalize("", 0L))
        assertEquals("", DouyinDanmakuIdPolicy.normalize("0", 0L))
        assertEquals("123", DouyinDanmakuIdPolicy.normalize("", 123L))
        assertEquals("456", DouyinDanmakuIdPolicy.normalize("456", 0L))
        assertFalse(DouyinDanmakuIdPolicy.isUsable("0"))
        assertFalse(DouyinDanmakuIdPolicy.isUsable(""))
        assertTrue(DouyinDanmakuIdPolicy.isUsable("456"))
        assertFalse(DouyinDanmakuIdPolicy.isUsable("00"))
        assertFalse(DouyinDanmakuIdPolicy.isUsable("abc"))
        assertEquals("", DouyinDanmakuIdPolicy.normalize("00", 0L))
        assertEquals("123", DouyinDanmakuIdPolicy.normalize("abc", 123L))
    }
}
