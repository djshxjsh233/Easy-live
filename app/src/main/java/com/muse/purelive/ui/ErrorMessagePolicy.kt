package com.muse.purelive.ui

/**
 * Maps raw exception text to a user-readable message.
 *
 * Callers used to paint `it.message` straight into the UI, so
 * users saw things like "Unable to resolve host \"api.live...\"",
 * "Value {...} of type java.lang.String cannot be converted to
 * JSONObject" or "API status_code=..." -- none of which say what
 * to do. The original stays in the log at the call site; only
 * the display string goes through here. Messages our own code
 * already wrote in Chinese pass through (truncated), because
 * they are the clear ones ("未开播", "房间不存在", login-wall…).
 */
object ErrorMessagePolicy {
    private const val MAX_LEN = 90

    fun userMessage(error: Throwable?, fallback: String): String {
        if (error == null) return fallback
        val raw = error.message?.trim().orEmpty()
        val type = error.javaClass.simpleName
        return when {
            type == "UnknownHostException" ->
                "网络连不上（域名解析失败），检查网络后重试"
            type == "SocketTimeoutException" ||
                type == "TimeoutException" ||
                type == "InterruptedIOException" ||
                raw.contains("timeout", ignoreCase = true) ||
                raw.contains("timed out", ignoreCase = true) ->
                "连接超时，检查网络后重试"
            type == "ConnectException" ->
                "连接被拒绝，检查网络/代理后重试"
            type == "SSLException" || type == "SSLHandshakeException" ->
                "安全连接失败，检查网络/代理后重试"
            type == "JSONException" ||
                raw.contains("cannot be converted", ignoreCase = true) ||
                raw.contains("No value for", ignoreCase = true) ->
                "接口返回数据异常，稍后重试"
            // HTTP status buried in our own wrappers
            // ("请求失败 HTTP 403", "API HTTP 500", "抖音搜索 HTTP 429").
            else -> httpMessage(raw) ?: codeMessage(raw)
                ?: if (raw.any { it in '一'..'鿿' })
                    raw.take(MAX_LEN)
                else fallback
        }
    }

    private fun httpMessage(raw: String): String? {
        val code = Regex("""HTTP (\d{3})""").find(raw)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return when (code) {
            403, 429, 444 -> "被站点风控拦截（HTTP $code），关闭 VPN/代理或稍后重试"
            in 500..599 -> "站点服务器出错（HTTP $code），稍后重试"
            404 -> "房间或页面不存在（HTTP 404）"
            else -> "请求失败（HTTP $code），稍后重试"
        }
    }

    private fun codeMessage(raw: String): String? {
        val code = Regex("""(?:status_code|code)=(-?\d+)""").find(raw)
            ?.groupValues?.get(1) ?: return null
        // A Chinese prefix already explains it ("取流失败 code=…");
        // only the bare machine form needs translating.
        if (raw.any { it in '一'..'鿿' }) return null
        return "接口拒绝请求（code=$code），稍后重试"
    }
}
