package com.muse.purelive.player

/**
 * Pure decision logic for live-stream recovery, kept free of Android types
 * so it is unit-testable on the JVM.
 *
 * Order of recovery for a transient (network / stall / behind-live-window)
 * failure: retry the same CDN line a bounded number of times with backoff,
 * then move to the next line, then give up (caller falls back to libmpv).
 * Non-transient failures (decoder, format) skip same-line retries because
 * re-preparing the identical stream would fail the same way.
 */
object ReconnectPolicy {
    const val MAX_SAME_LINE_RETRIES = 1

    enum class Action { RETRY_SAME_LINE, NEXT_LINE, GIVE_UP }

    fun decide(
        transient: Boolean,
        retriesUsed: Int,
        lineIndex: Int,
        lineCount: Int,
    ): Action = when {
        transient && retriesUsed < MAX_SAME_LINE_RETRIES -> Action.RETRY_SAME_LINE
        lineIndex + 1 < lineCount -> Action.NEXT_LINE
        else -> Action.GIVE_UP
    }

    /** Passes over the whole line list before URL refresh / mpv. */
    const val MAX_LINE_CYCLES = 3

    fun shouldCycleLines(cyclesUsed: Int, lineCount: Int): Boolean =
        lineCount > 0 && cyclesUsed < MAX_LINE_CYCLES

    /** 1s, then 2s; capped so a flapping line never stalls recovery long. */
    fun backoffMs(retriesUsed: Int): Long =
        (1_000L shl retriesUsed.coerceIn(0, 2)).coerceAtMost(4_000L)

    /**
     * Media3 PlaybackException error codes worth retrying on the same line:
     * 1002 timeout, 1003 behind live window (re-prepare rejoins live edge),
     * 2000..2999 IO/network errors.
     */
    fun isTransientErrorCode(errorCode: Int): Boolean =
        errorCode == 1002 || errorCode == 1003 || errorCode in 2000..2999

    /** Continuous play that earns a fresh recovery budget. */
    const val SUSTAINED_PLAY_MS = 30_000L

    /**
     * Whether the recovery budget (retries + line cycles) resets.
     * Only one continuous playing stretch counts: scheduling a
     * 30s timer on every isPlaying=true let stacked timers from
     * earlier brief stints fire during a later stint, resetting
     * the budget for a flapping line that never played the stretch
     * straight and defeating the exhaustion -> refresh path.
     * [playingSinceMs] is when the current stretch started
     * (0 = not playing).
     */
    fun shouldResetBudget(
        playingSinceMs: Long,
        nowMs: Long,
        isPlaying: Boolean,
    ): Boolean = isPlaying && playingSinceMs > 0L &&
        nowMs - playingSinceMs >= SUSTAINED_PLAY_MS
}

/**
 * Pure decision logic for stall / black-screen watchdog arming.
 *
 * Watchdogs only count time the user actually wants playback: pausing
 * disarms them and resuming re-arms them, so a pause-then-resume on a
 * dead or black line is still caught instead of hanging forever (the
 * playback state does not change again on resume, so state-change
 * callbacks alone would never re-arm them).
 */
object WatchdogPolicy {
    // fallbackActive: lines were handed to libmpv/refresh and
    // Media3 is stopped; its watchdogs firing again yanked
    // healthy libmpv playback back into a re-fetch (the frozen
    // checker already guarded this, stall/frame did not).
    fun shouldArmStall(
        buffering: Boolean, playWhenReady: Boolean, hasLines: Boolean,
        fallbackActive: Boolean = false, suppressed: Boolean = false,
    ): Boolean =
        // Focus-suppressed playback buffers without sounding; that
        // is not a dead line and must not churn recovery.
        !suppressed && !fallbackActive && buffering &&
            playWhenReady && hasLines

    fun shouldArmFrame(
        hasRenderedFrame: Boolean, playWhenReady: Boolean,
        hasLines: Boolean, fallbackActive: Boolean = false,
        foreground: Boolean = true, suppressed: Boolean = false,
    ): Boolean =
        // Background audio-only: no surface, so no first frame can
        // render; arming here cycled every line and forced a
        // refresh/mpv switch over healthy audio.
        foreground && !suppressed && !fallbackActive &&
            !hasRenderedFrame && playWhenReady && hasLines
}

/** Pure decision logic for signed-line lease refresh, JVM unit-testable.
 * Some sites (huya) cut a signed line ~125s after it was issued; the
 * caller re-fetches fresh lines shortly before that instead of waiting
 * for the cut. Only fire while the user actually wants playback and
 * lines exist: a paused room must not churn re-fetches, and a room the
 * user already left has no lines to refresh. */
object LineLeasePolicy {
    /** Refresh at ~100s, ahead of the ~125s server cut. */
    const val LEASE_REFRESH_MS = 100_000L

    fun shouldRefresh(playWhenReady: Boolean, hasLines: Boolean): Boolean =
        playWhenReady && hasLines

    /** Same signed URL may be re-notified after this gap. */
    const val RENOTIFY_MS = 6_000L // >5s refresh throttle; 20s left only 3-5s before ~125s cut

    /** Failed-refresh retry gap cap. */
    const val RENOTIFY_MAX_MS = 48_000L

    /**
     * Retry gap after [failures] consecutive failed refreshes:
     * 6s, 12s, 24s, then 48s cap. A lease refresh that kept
     * failing used to re-fetch every ~6s forever (no failure
     * count anywhere in the chain).
     */
    fun renotifyMs(failures: Int): Long =
        (RENOTIFY_MS shl failures.coerceIn(0, 3))
            .coerceAtMost(RENOTIFY_MAX_MS)

    /** Whether an auto refresh may start now: not while one is
     *  in flight (a >6s fetch used to be duplicated by the next
     *  renotify, the new gen discarding the in-flight result),
     *  and not inside the failure backoff window. An in-flight
     *  fetch older than [IN_FLIGHT_STALE_MS] is treated as dead
     *  so a lost completion cannot block refresh forever. */
    const val IN_FLIGHT_STALE_MS = 25_000L

    /**
     * Stale cap per site: kuaishou room lookup legitimately runs
     * a 45s board scan and douyin fetch chains several 20s calls,
     * so the flat 25s cap declared them dead mid-scan and a second
     * scan stacked on the first (double board traffic, risk
     * control). The cap must exceed each site's real fetch budget.
     */
    fun staleMsForSite(site: String): Long = when (site) {
        "快手" -> 50_000L
        "抖音" -> 40_000L
        else -> IN_FLIGHT_STALE_MS
    }

    fun shouldStartRefresh(
        inFlight: Boolean, inFlightAgeMs: Long,
        nowMs: Long, nextAllowedAtMs: Long, manual: Boolean,
        staleMs: Long = IN_FLIGHT_STALE_MS,
    ): Boolean {
        if (inFlight && inFlightAgeMs < staleMs) return false
        if (!manual && nowMs < nextAllowedAtMs) return false
        return true
    }

    /** One-shot recoveries: the trigger fires once (all lines
     *  failed, mpv playlist ended) and nothing re-notifies, so a
     *  refresh skipped by backoff/single-flight stranded the room
     *  on dead lines forever. Lease triggers re-notify on their
     *  own cadence and manual refresh is the user's to re-tap;
     *  only one-shot reasons earn a scheduled retry. */
    fun isOneShotRecovery(reason: String): Boolean =
        reason == "allLinesFailed" || reason == "mpvIdle"

    /** Bounded scheduled retries for a skipped one-shot recovery.
     *  Single-flight polls every 2s and an in-flight fetch is
     *  only stale at 25s, so 8 attempts (~16s) exhausted before
     *  the guard they were waiting on could clear -- the room
     *  cut to libmpv/error while the original refresh was still
     *  legitimately running. 20 polls cover 40s > stale cap. */
    const val MAX_SKIPPED_RETRIES = 30

    /**
     * A skipped one-shot retry is moot when another refresh
     * already succeeded while it slept (e.g. manual refresh
     * landed fresh lines): firing anyway restarted the stream
     * for a pointless rebuffer. A failed intervening refresh
     * does not cancel the retry -- only success counts.
     */
    fun shouldDropSkippedRetry(
        successSeqAtSchedule: Int, successSeqNow: Int,
        manualEpochAtSchedule: Int = 0, manualEpochNow: Int = 0,
    ): Boolean = successSeqNow > successSeqAtSchedule ||
        // Manual line/quality switch (or leaving/re-entering)
        // already recovered the room by hand: the scheduled
        // retry firing up to ~48s later re-fetched and
        // rebuffered over the user's chosen line. A refresh
        // merely starting does not bump the manual epoch, so a
        // failed intervening refresh still keeps the retry.
        manualEpochNow != manualEpochAtSchedule

    /**
     * Delay before retrying a skipped refresh, or null when it
     * may start now. Backoff: wait out the remaining window.
     * Single-flight: poll, because the in-flight fetch may be
     * for this same room and land fresh lines itself; the stale
     * cap bounds the wait either way.
     */
    fun skippedRetryDelayMs(
        inFlight: Boolean, inFlightAgeMs: Long,
        nowMs: Long, nextAllowedAtMs: Long, manual: Boolean,
        staleMs: Long = IN_FLIGHT_STALE_MS,
    ): Long? {
        if (shouldStartRefresh(inFlight, inFlightAgeMs, nowMs,
                nextAllowedAtMs, manual, staleMs)) return null
        val backoffLeft = if (manual) 0L
            else (nextAllowedAtMs - nowMs).coerceAtLeast(0L)
        val flightLeft = if (inFlight)
            (staleMs - inFlightAgeMs).coerceAtLeast(0L)
            else 0L
        // Poll single-flight instead of sleeping the whole stale
        // window: the fetch usually lands in seconds.
        val flightPoll = minOf(flightLeft, 2_000L)
        return maxOf(backoffLeft, flightPoll).coerceAtLeast(250L)
    }

    /**
     * Whether the lease check may fire for a line of [ageMs].
     * Notifying once per URL forever stranded the room when the
     * refresh fetch failed (or returned the identical signed URL):
     * the same line kept playing, its lease check never fired
     * again, and the server cut it at ~125s with no pre-emptive
     * re-fetch. A different URL notifies at once; the same URL
     * re-notifies after [RENOTIFY_MS] so a failed refresh retries
     * ahead of the cut without looping fetches every poll.
     */
    fun shouldNotify(
        ageMs: Long,
        sameUrlAsLastNotify: Boolean,
        msSinceLastNotify: Long,
        failures: Int = 0,
    ): Boolean = ageMs >= LEASE_REFRESH_MS &&
        (!sameUrlAsLastNotify ||
            msSinceLastNotify >= renotifyMs(failures))
}

/**
 * Pure decision logic for resuming an ended live stream. Pausing
 * long enough for the server to close the line leaves the player in
 * STATE_ENDED with playWhenReady=false, so the ended-state recovery
 * (which requires wanting playback) never runs; pressing play then
 * only flips the icon and the dead picture sits until the frozen
 * watchdog fires ~8s later. Resume on an ended stream must recover
 * immediately instead.
 */
object EndedResumePolicy {
    fun shouldRecoverOnResume(
        ended: Boolean,
        playWhenReady: Boolean,
        hasLines: Boolean,
        fallbackActive: Boolean,
    ): Boolean = ended && playWhenReady && hasLines && !fallbackActive

    /**
     * Stop from the media notification / headset leaves ExoPlayer
     * IDLE: play() alone never re-prepares, so the play key was
     * dead (icon flipped, no sound/picture) until a manual refresh.
     * Resume from IDLE must reload the current line.
     */
    fun shouldReloadOnResume(
        idle: Boolean,
        playWhenReady: Boolean,
        hasLines: Boolean,
        fallbackActive: Boolean,
    ): Boolean = idle && playWhenReady && hasLines && !fallbackActive
}

/**
 * Pause pressed while a refresh/recovery fetch is in flight wins
 * over the intent captured when the fetch started; otherwise the
 * arriving lines resurrect sound the user just paused.
 */
object RefreshIntentPolicy {
    fun effective(captured: Boolean, current: Boolean): Boolean =
        captured && current

    /**
     * Epoch-aware intent: [toggleEpoch] counts explicit user
     * play/pause toggles. If the user toggled after the intent was
     * captured (pause then play again during a refresh fetch), the
     * latest explicit intent wins outright; the old captured&&current
     * rule resurrected the capture-time pause over the newer play.
     * With no toggle since capture, pause-wins still applies (a
     * focus-loss pause during the fetch must not be undone).
     */
    fun effective(
        captured: Boolean, capturedEpoch: Int,
        current: Boolean, currentEpoch: Int,
    ): Boolean = if (currentEpoch != capturedEpoch) current
        else captured && current
}

/** Pure decision logic for background-return resync, JVM unit-testable. */
object BackgroundResyncPolicy {
    const val MIN_BACKGROUND_MS = 30_000L

    /** A line (re)started this recently is already at the live
     *  edge on a fresh surface path: the huya lease refresh
     *  runs in the background too, and resyncing again on
     *  return double-buffered a just-recovered line. */
    const val RECENT_START_MS = 15_000L

    fun shouldResync(
        elapsedMs: Long, playWhenReady: Boolean, hasLines: Boolean,
        msSinceLastStart: Long = Long.MAX_VALUE,
    ): Boolean =
        elapsedMs >= MIN_BACKGROUND_MS && playWhenReady && hasLines &&
            msSinceLastStart >= RECENT_START_MS
}

/**
 * Pure decision logic for the frozen-picture watchdog, JVM unit-testable.
 *
 * A line can render its first frame, then freeze (decoder/surface stall)
 * while audio keeps playing -- the black-screen watchdog no longer applies
 * because a frame did render, and the stall watchdog does not apply
 * because the player is not buffering. If no new video frame arrives for
 * FROZEN_TIMEOUT_MS while playback is wanted, in the foreground (in the
 * background/PiP-less state frames legitimately stop while audio plays),
 * and not buffering (the stall watchdog owns that case), the picture is
 * frozen and the line must be switched.
 */
object FrozenFramePolicy {
    const val FROZEN_TIMEOUT_MS = 12_000L

    fun isFrozen(
        nowMs: Long,
        lastFrameMs: Long,
        hasRenderedFrame: Boolean,
        playWhenReady: Boolean,
        foreground: Boolean,
        buffering: Boolean,
        hasLines: Boolean,
        fallbackActive: Boolean = false,
        suppressed: Boolean = false,
    ): Boolean =
        // Audio-focus transient loss suppresses playback (READY +
        // playWhenReady, frames stopped): not a freeze, switching
        // lines here churned a healthy line during calls/overlays.
        !suppressed &&
        // Handed to libmpv/refresh: Media3 is stopped, its last frame
        // ageing past the timeout is not a freeze -- firing again
        // yanked healthy libmpv playback back into a re-fetch.
        !fallbackActive &&
        hasRenderedFrame && playWhenReady && foreground && !buffering && hasLines &&
            lastFrameMs > 0L && nowMs - lastFrameMs >= FROZEN_TIMEOUT_MS
}
