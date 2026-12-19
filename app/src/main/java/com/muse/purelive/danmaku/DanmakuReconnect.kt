package com.muse.purelive.danmaku

/**
 * Pure decision logic for danmaku WebSocket reconnection, JVM-testable.
 *
 * A dropped danmaku socket (network switch, server close, long watch)
 * must reconnect on its own with capped backoff instead of staying dead
 * until the user re-enters the room. Only the current connection of the
 * current session may schedule a reconnect, and only one reconnect may
 * be pending at a time: an auth rejection that closes the socket fires
 * both a manual schedule and onClosed, which must not double-connect
 * or skip hosts.
 */
object DanmakuReconnectPolicy {
    /**
     * A connection must survive this long before the backoff attempt
     * counter resets. Resetting on socket-open made a flapping server
     * (open -> immediate close) reconnect every 2s forever, because
     * the attempt count never got a chance to grow.
     */
    const val STABLE_RESET_MS = 30_000L

    /** 2s, 4s, 8s, 16s, then capped at 30s for as long as the room stays open. */
    fun backoffMs(attempt: Int): Long =
        (2_000L shl attempt.coerceIn(0, 4)).coerceAtMost(30_000L)

    fun shouldSchedule(
        stopped: Boolean,
        isCurrentConnection: Boolean,
        reconnectPending: Boolean,
    ): Boolean = !stopped && isCurrentConnection && !reconnectPending

    /**
     * Whether an emit captured for session [capturedGen] may land in
     * the current session. The generation must be captured when the
     * room's callbacks are bound, not when a message is emitted: an
     * engine that checked its own session, then lost the race with a
     * room switch, emitted into the new room and a capture-at-emit
     * guard read the new generation and let it through.
     */
    fun acceptsSession(capturedGen: Int, currentGen: Int): Boolean =
        capturedGen == currentGen

    /** Next host to try, wrapping around instead of giving up after one pass. */
    fun nextHostIndex(current: Int, hostCount: Int): Int =
        if (hostCount <= 1) 0 else (current + 1) % hostCount
}
