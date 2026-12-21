package com.muse.purelive.site

/** Host/port sanity for server-issued danmaku endpoints. */
internal object DanmakuHostPolicy {
    fun isValidHost(host: String): Boolean =
        host.isNotEmpty() && host.length <= 253 &&
            host.all { it.isLetterOrDigit() || it == '.' || it == '-' } &&
            !host.startsWith(".") && !host.startsWith("-") &&
            !host.endsWith(".") && !host.endsWith("-") &&
            ".." !in host
}
