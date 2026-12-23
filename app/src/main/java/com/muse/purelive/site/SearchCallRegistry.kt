package com.muse.purelive.site

import java.util.concurrent.atomic.AtomicLong

/**
 * True cancellation for search HTTP calls.
 *
 * Search runs blocking OkHttp execute() calls on executor
 * threads; cancelling the search coroutine or shutting the pool
 * down does not interrupt a socket read, so a superseded search
 * kept its requests (and the rate-limit budget they burn) alive
 * until callTimeout. Tasks run under a token (ThreadLocal, set
 * by the submitting wrapper); the OkHttp interceptor registers
 * each call's cancel action under the current token, and
 * cancel(token) aborts every in-flight call of that search.
 * Calls made outside a search (list fetch, room open) carry no
 * token and are never registered or cancelled.
 */
object SearchCallRegistry {
    private val nextToken = AtomicLong(1L)
    private val local = ThreadLocal<Long?>()
    private val lock = Any()
    private val byToken = mutableMapOf<Long, MutableSet<() -> Unit>>()
    private val cancelled = mutableSetOf<Long>()

    fun newToken(): Long = nextToken.getAndIncrement()

    fun currentToken(): Long? = local.get()

    /** Run [block] with [token] as this thread's search token. */
    fun <T> withToken(token: Long, block: () -> T): T {
        val prev = local.get()
        local.set(token)
        try {
            return block()
        } finally {
            if (prev == null) local.remove() else local.set(prev)
        }
    }

    /**
     * Register a cancel action for the current thread's token.
     * Returns an unregister action, or null outside a search.
     * Registering under an already-cancelled token cancels the
     * call immediately (the search was superseded between task
     * submission and the request actually firing).
     */
    fun registerCurrent(cancel: () -> Unit): (() -> Unit)? {
        val token = local.get() ?: return null
        val alreadyCancelled = synchronized(lock) {
            if (token in cancelled) true else {
                byToken.getOrPut(token) { mutableSetOf() } += cancel
                false
            }
        }
        if (alreadyCancelled) {
            runCatching { cancel() }
            return {}
        }
        return {
            synchronized(lock) {
                byToken[token]?.remove(cancel)
                if (byToken[token]?.isEmpty() == true)
                    byToken.remove(token)
            }
        }
    }

    /** Cancel every in-flight call of [token]; returns how many. */
    fun cancel(token: Long): Int {
        val actions = synchronized(lock) {
            cancelled += token
            byToken.remove(token)?.toList() ?: emptyList()
        }
        actions.forEach { runCatching { it() } }
        return actions.size
    }

    /** Forget [token] once its search is fully done. */
    fun clear(token: Long) {
        synchronized(lock) {
            cancelled.remove(token)
            byToken.remove(token)
        }
    }

    fun activeCount(token: Long): Int =
        synchronized(lock) { byToken[token]?.size ?: 0 }
}
