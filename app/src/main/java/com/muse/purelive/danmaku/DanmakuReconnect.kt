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

    /**
     * Credential-fetch retries (bilibili danmaku args, douyin
     * danmaku room fetch) before giving up: the initial try plus
     * this many backoff retries. Fetching once and staying dead
     * until re-entering the room was the old behaviour.
     */
    const val MAX_FETCH_RETRIES = 4

    /** Whether fetch attempt [attempt] (0-based) may retry. */
    fun shouldRetryFetch(attempt: Int): Boolean =
        attempt < MAX_FETCH_RETRIES

    /**
     * Bilibili auth-rejection handling. A rejected token will be
     * rejected forever, so reconnecting with the same credentials
     * (the old behaviour) looped indefinitely; the caller must
     * re-fetch credentials instead. Bounded so a persistently
     * rejecting server does not spin the credential endpoint; the
     * counter resets after a stable connection (STABLE_RESET_MS).
     */
    const val MAX_AUTH_REFRESH = 3

    /**
     * Status shown synchronously when a room's danmaku starts, for
     * every site alike. Douyu/Huya/Kuaishou used to rely on the
     * engine's async status post, so the previous room's
     * "已连接"/failure text sat over the new room until it landed
     * (or forever when the engine early-returned). Unknown sites
     * show nothing.
     */
    fun initialStatus(site: String): String? =
        if (site in setOf("哔哩哔哩", "斗鱼", "虎牙", "抖音", "快手"))
            "弹幕连接中…" else null

    /**
     * Poll-transport status after a successful poll. The douyin
     * poller only announced "已连接" on the first success ever
     * (connected flag never cleared on failure), so after one
     * failed poll the status sat on "重连中…" for the rest of
     * the room even though polls were succeeding again. A
     * success that follows failures re-announces connected.
     */
    fun pollRecoveredStatus(
        wasConnected: Boolean, failStreakBefore: Int,
    ): Boolean = !wasConnected || failStreakBefore > 0

    /**
     * Received-evidence log cadence, same for every engine: first
     * message, then every 50th. Douyu/Bilibili had no
     * danmaku_received line at all, so smoke reports kept saying
     * "only connected, not proven received" for rooms that were
     * in fact receiving (displayed logs proved it).
     */
    fun shouldLogReceived(count: Long): Boolean =
        count == 1L || (count > 0L && count % 50L == 0L)

    /**
     * Batch transports (douyin poll) increment the counter for
     * the whole batch in decode, then check it afterwards: a
     * first batch of 11 jumps past ==1 and the received
     * evidence line never appears. Log when the batch crossed
     * a threshold (1, then every 50) instead.
     */
    fun crossedReceivedThreshold(before: Long, after: Long): Boolean {
        if (after <= before) return false
        if (before < 1L && after >= 1L) return true
        return after / 50L > before / 50L
    }

    /**
     * Terminal danmaku failure (auth refresh / credential fetch
     * exhausted, missing id) has no engine left to reconnect, and
     * a line refresh deliberately keeps healthy danmaku running --
     * so the dead state survived every manual refresh until the
     * room was re-entered. A manual refresh revives a dead
     * session; automatic refreshes (huya lease ~100s) and healthy
     * sessions never restart.
     */
    fun shouldRestartOnManualRefresh(
        manualRefresh: Boolean,
        isRefresh: Boolean,
        danmakuDead: Boolean,
    ): Boolean = manualRefresh && isRefresh && danmakuDead

    enum class ToggleAction { STOP_ENGINE, RESTART_ENGINE, NONE }

    /**
     * Danmaku on/off toggle vs the running engine. Off used to
     * only drop messages at the queue door while the WS/poll
     * engine kept running (traffic + battery for a feature the
     * user turned off), because summary-direct rooms had no
     * restart path. With the session retained, off stops the
     * engine and on restarts it for the same room; with no room
     * open there is nothing to stop or restart.
     */
    fun toggleAction(enabled: Boolean, hasSession: Boolean): ToggleAction =
        when {
            !hasSession -> ToggleAction.NONE
            enabled -> ToggleAction.RESTART_ENGINE
            else -> ToggleAction.STOP_ENGINE
        }

    enum class AuthRefreshAction { REFRESH_CREDENTIALS, GIVE_UP }

    fun authRefreshAction(refreshesSoFar: Int): AuthRefreshAction =
        if (refreshesSoFar < MAX_AUTH_REFRESH)
            AuthRefreshAction.REFRESH_CREDENTIALS
        else AuthRefreshAction.GIVE_UP
}
