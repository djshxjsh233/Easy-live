package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TextPolicyTest {
    @Test fun smokeHooksOnlyDebuggable() {
        assertTrue(SmokeHookPolicy.enabled(true))
        assertFalse(SmokeHookPolicy.enabled(false))
    }

    @Test fun firstGraphemeKeepsEmojiWhole() {
        assertEquals("😀", AvatarInitialPolicy.firstGrapheme("😀abc"))
        assertEquals("🇨🇳", AvatarInitialPolicy.firstGrapheme("🇨🇳x"))
        assertEquals("主", AvatarInitialPolicy.firstGrapheme(" 主播"))
        assertEquals("?", AvatarInitialPolicy.firstGrapheme("  "))
        assertEquals("房", AvatarInitialPolicy.firstGrapheme("", "房"))
    }

    @Test fun viewersPromotionBoundary() {
        assertEquals("9999", ViewersPolicy.format(9_999))
        assertEquals("1.0万", ViewersPolicy.format(10_000))
        assertEquals("9999.9万", ViewersPolicy.format(99_999_499))
        assertEquals("1.0亿", ViewersPolicy.format(99_999_500))
        assertEquals("1.0亿", ViewersPolicy.format(100_000_000))
        assertEquals("0", ViewersPolicy.format(-5))
    }
}
