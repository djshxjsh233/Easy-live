package com.muse.purelive.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DouyinRiskPolicyTest {
    @Test fun riskCodesRetryAnonymousOnlyOnce() {
        for (code in listOf(403, 429, 444)) {
            assertTrue(DouyinRiskPolicy.shouldRetryAnonymous(code, alreadyRetried = false))
            assertFalse(DouyinRiskPolicy.shouldRetryAnonymous(code, alreadyRetried = true))
        }
    }

    @Test fun ordinaryFailuresDoNotRetryAnonymous() {
        assertFalse(DouyinRiskPolicy.shouldRetryAnonymous(404, alreadyRetried = false))
        assertFalse(DouyinRiskPolicy.shouldRetryAnonymous(500, alreadyRetried = false))
        assertFalse(DouyinRiskPolicy.shouldRetryAnonymous(null, alreadyRetried = false))
    }

    @Test fun riskErrorNamesVpnInsteadOfServerError() {
        assertEquals("抖音风控 HTTP 444，请关闭 VPN/代理后重试", DouyinRiskException(444).message)
    }
}
