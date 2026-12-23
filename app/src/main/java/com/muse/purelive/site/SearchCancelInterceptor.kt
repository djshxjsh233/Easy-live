package com.muse.purelive.site

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Registers each call with [SearchCallRegistry] under the
 * calling thread's search token (if any) so a superseded or
 * deadline-expired search can abort its in-flight requests
 * instead of leaving them to callTimeout. No token (list fetch,
 * room open, danmaku args) = no registration, no behaviour
 * change.
 */
object SearchCancelInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val call = chain.call()
        val unregister = SearchCallRegistry.registerCurrent {
            call.cancel()
        } ?: return chain.proceed(chain.request())
        try {
            return chain.proceed(chain.request())
        } finally {
            unregister()
        }
    }
}
