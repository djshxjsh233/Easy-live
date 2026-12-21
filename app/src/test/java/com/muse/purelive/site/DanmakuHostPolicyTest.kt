package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DanmakuHostPolicyTest {
    @Test fun `accepts normal hosts`() {
        assertTrue(DanmakuHostPolicy.isValidHost("broadcastlv.chat.bilibili.com"))
        assertTrue(DanmakuHostPolicy.isValidHost("ks-live-dmcmt-bj6-pm-01.chat.bilibili.com"))
    }
    @Test fun `rejects malformed hosts`() {
        assertFalse(DanmakuHostPolicy.isValidHost(""))
        assertFalse(DanmakuHostPolicy.isValidHost("bad host.com"))
        assertFalse(DanmakuHostPolicy.isValidHost("evil.com/sub"))
        assertFalse(DanmakuHostPolicy.isValidHost("a..b.com"))
        assertFalse(DanmakuHostPolicy.isValidHost("-x.com"))
        assertFalse(DanmakuHostPolicy.isValidHost("x.com:99999"))
    }
}
