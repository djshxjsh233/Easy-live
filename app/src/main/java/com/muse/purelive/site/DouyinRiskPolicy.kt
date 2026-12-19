package com.muse.purelive.site

/** Douyin sometimes answers a flagged IP/cookie with an empty 444. */
object DouyinRiskPolicy {
    fun isRiskHttp(code: Int): Boolean = code == 403 || code == 429 || code == 444

    fun shouldRetryAnonymous(code: Int?, alreadyRetried: Boolean): Boolean =
        !alreadyRetried && code != null && isRiskHttp(code)
}

class DouyinRiskException(val code: Int) : IllegalStateException(
    "抖音风控 HTTP $code，请关闭 VPN/代理后重试",
)
