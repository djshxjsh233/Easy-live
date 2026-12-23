package com.muse.purelive.danmaku

/**
 * Pure admission policy for the danmaku main-thread queue,
 * JVM-testable.
 *
 * Every engine message used to be posted to the main handler
 * unbounded: a busy room (or a reconnect burst replaying a backlog)
 * could queue thousands of posts, each copying the 100-message list,
 * janking the player and delaying input behind stale danmaku. The
 * queue is bounded; when full the OLDEST pending message is evicted
 * so the newest always lands -- dropping new arrivals (the old
 * behaviour) froze the list on stale messages for the whole burst,
 * exactly when the room was most alive. The display list only keeps
 * the last 100 anyway, so evicting old pending loses nothing the
 * user would still see.
 */
object DanmakuQueuePolicy {
    /** Max messages waiting for the main thread at once. */
    const val MAX_PENDING = 200

    /**
     * Offer [item] to [queue] (caller holds the lock): evicts from
     * the head until there is room, then appends. Returns how many
     * oldest messages were evicted (0 normally, 1 per offer once
     * saturated). A non-positive cap rejects without evicting.
     */
    fun <T> offer(
        queue: ArrayDeque<T>,
        item: T,
        maxPending: Int = MAX_PENDING,
    ): Int {
        if (maxPending <= 0) return -1
        var evicted = 0
        while (queue.size >= maxPending) {
            queue.removeFirst()
            evicted++
        }
        queue.addLast(item)
        return evicted
    }
}
