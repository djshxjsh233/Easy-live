package com.muse.purelive.danmaku

/**
 * Pure admission policy for the danmaku main-thread queue,
 * JVM-testable.
 *
 * Every engine message used to be posted to the main handler
 * unbounded: a busy room (or a reconnect burst replaying a backlog)
 * could queue thousands of posts, each copying the 100-message list,
 * janking the player and delaying input behind stale danmaku. The
 * queue is now bounded; over the cap the newest message is dropped
 * (the list only keeps the last 100 anyway, so dropping new arrivals
 * under overload loses nothing the user would still see).
 */
object DanmakuQueuePolicy {
    /** Max messages waiting on the main handler at once. */
    const val MAX_PENDING = 200

    /**
     * Admission check for a caller that has already incremented its
     * pending counter: accept while the count stays within the cap.
     * Increment-then-check (with decrement on reject) keeps the bound
     * exact under concurrent engine threads, unlike check-then-post.
     */
    fun shouldAccept(pendingAfterIncrement: Int, maxPending: Int = MAX_PENDING): Boolean =
        pendingAfterIncrement in 1..maxPending
}
