package com.muse.purelive.player

/**
 * Pure audio-focus decisions for the libmpv engine, JVM-testable.
 * Media3 gets this from handleAudioFocus=true; libmpv had none, so
 * a call / another media app / unplugged headphones left it sounding
 * over everything (or blasting from the speaker).
 *
 * User intent is never rewritten by a focus loss, transient or
 * permanent: sounding is suppressed and resumes on gain (or on a
 * granted re-request) only if the user still wants playback. Only
 * becoming-noisy ends intent. Media3's own handling converted a
 * refused re-request during a transient holder into a permanent
 * pause that flipped the icon to ▶ and never auto-resumed (douyin
 * field report 2026-12-22), so both engines run this policy with
 * handleAudioFocus=false instead.
 */
object MpvAudioFocusPolicy {
    enum class Event { GAIN, LOSS, LOSS_TRANSIENT, LOSS_TRANSIENT_CAN_DUCK, NOISY }

    enum class Action {
        NONE, PAUSE_TRANSIENT, PAUSE_PERMANENT, PAUSE_NOISY,
        DUCK, RESUME, UNDUCK, RESUME_AND_UNDUCK,
    }

    data class State(
        /** Paused by a transient loss; gain may resume. */
        val pausedByFocus: Boolean = false,
        val ducked: Boolean = false,
        /** Permanent loss / refused request: the request left the
         *  focus stack, so no GAIN arrives until a re-request is
         *  granted; intent is preserved meanwhile. */
        val blocked: Boolean = false,
    ) {
        val playbackBlocked: Boolean get() = pausedByFocus || blocked
    }

    data class Decision(val action: Action, val state: State)

    const val DUCK_VOLUME_PERCENT = 20
    const val FULL_VOLUME_PERCENT = 100

    fun decide(state: State, event: Event, userWantsPlay: Boolean): Decision =
        when (event) {
            Event.LOSS_TRANSIENT ->
                if (userWantsPlay && !state.blocked)
                    Decision(Action.PAUSE_TRANSIENT,
                        state.copy(pausedByFocus = true))
                else Decision(Action.NONE, state)
            Event.LOSS_TRANSIENT_CAN_DUCK ->
                if (userWantsPlay && !state.ducked && !state.playbackBlocked)
                    Decision(Action.DUCK, state.copy(ducked = true))
                else Decision(Action.NONE, state)
            Event.LOSS ->
                // Permanent loss suppresses like a transient one and
                // keeps intent (icon stays ❚❚); blocked only records
                // that a re-request is needed to ever hear GAIN.
                if (userWantsPlay || state.pausedByFocus || state.ducked)
                    Decision(Action.PAUSE_PERMANENT,
                        state.copy(pausedByFocus = true, blocked = true))
                else Decision(Action.NONE, state.copy(blocked = true))
            Event.NOISY ->
                // Headphones unplugged: pause like Media3's
                // handleAudioBecomingNoisy, never auto-resume.
                if (userWantsPlay || state.pausedByFocus)
                    Decision(Action.PAUSE_NOISY, State(blocked = true))
                else Decision(Action.NONE, state)
            Event.GAIN -> when {
                state.pausedByFocus && userWantsPlay && state.ducked ->
                    Decision(Action.RESUME_AND_UNDUCK, State())
                state.pausedByFocus && userWantsPlay ->
                    Decision(Action.RESUME, State())
                state.pausedByFocus ->
                    // User paused during the loss: their pause wins,
                    // gain does not resume.
                    Decision(Action.NONE, State(ducked = state.ducked))
                state.blocked ->
                    // Gain with nothing suppressed (intent already
                    // off): focus is held again, block is over.
                    Decision(Action.NONE, State(ducked = state.ducked))
                state.ducked ->
                    Decision(Action.UNDUCK, State())
                else -> Decision(Action.NONE, state)
            }
        }

    /**
     * REQUEST_DELAYED (e.g. during a call): the system will grant
     * later via GAIN. Dispatching LOSS_TRANSIENT kept a blocked
     * state blocked, and the later GAIN then did nothing, so the
     * room stayed silent until another pause/play cycle. A delayed
     * grant is a transient pause that GAIN may resume.
     */
    fun onDelayedDecision(state: State, userWantsPlay: Boolean): Decision =
        if (userWantsPlay) Decision(Action.PAUSE_TRANSIENT,
            State(pausedByFocus = true, ducked = state.ducked))
        else Decision(Action.NONE, state)

    /**
     * Skip a redundant focus request: mpv already holds focus and
     * is not blocked, so an automatic restart re-requesting focus
     * only made the system treat it as a fresh grant and unducked
     * volume while the other app was still ducking us. A
     * focus-paused state still re-requests (explicit play after a
     * transient loss resumes through the synchronous grant), and a
     * blocked state re-requests so explicit play can clear it.
     */
    fun shouldSkipRequest(held: Boolean, state: State): Boolean =
        held && !state.blocked && !state.pausedByFocus

    /**
     * Foreground return re-request: a permanent LOSS deliberately
     * does not steal focus back on its own, so returning to the
     * app is the moment to ask again -- Media3's noteForeground
     * already did this, libmpv only flipped an activity flag and
     * stayed silent until the user toggled pause/play.
     */
    fun shouldReRequestOnForeground(
        userWantsPlay: Boolean,
        playbackBlocked: Boolean,
        useMpv: Boolean,
        hasLines: Boolean,
    ): Boolean = useMpv && userWantsPlay && playbackBlocked && hasLines

    /** User pressed pause: focus state must not resume them later. */
    fun onUserPause(): State = State()

    /** Bounded re-request after a refused request (see controller). */
    const val REQUEST_RETRY_MS = 3_000L
    const val MAX_REQUEST_RETRIES = 40

    fun shouldRetryRequest(
        retriesUsed: Int, userWantsPlay: Boolean, state: State,
    ): Boolean = userWantsPlay && state.playbackBlocked &&
        retriesUsed < MAX_REQUEST_RETRIES

    /** Fresh focus request granted: clear any earlier block. */
    fun onRequestGranted(state: State): State = State()

    /**
     * A synchronous grant means focus is held now; no GAIN callback
     * follows. Keeping pausedByFocus/ducked (the old behaviour)
     * left libmpv focus-paused or ducked at 20% forever when the
     * user pressed play / switched line after a transient loss.
     */
    fun onRequestGrantedDecision(
        state: State, userWantsPlay: Boolean,
    ): Decision = when {
        state.pausedByFocus && userWantsPlay && state.ducked ->
            Decision(Action.RESUME_AND_UNDUCK, State())
        state.pausedByFocus && userWantsPlay ->
            Decision(Action.RESUME, State())
        state.ducked -> Decision(Action.UNDUCK, State())
        else -> Decision(Action.NONE, State())
    }
}
