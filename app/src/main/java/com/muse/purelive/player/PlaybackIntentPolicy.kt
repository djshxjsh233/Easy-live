package com.muse.purelive.player

/**
 * Pure user-intent state machine shared by both engines, JVM-testable.
 *
 * The play/pause icon is user intent, never isPlaying and never the
 * engine's playWhenReady: buffering flips isPlaying false, and an
 * audio-focus loss (transient or permanent) must only suppress
 * sounding, not end intent -- with Media3's handleAudioFocus=true a
 * recovery prepare() re-requesting focus during a transient holder
 * was refused and converted to a permanent pause, so the icon flipped
 * to ▶ mid-stall and playback never auto-resumed (douyin field report
 * 2026-12-22). Only an explicit user/remote toggle and becoming-noisy
 * (headphones unplugged) end intent.
 */
object PlaybackIntentPolicy {
    // Media3 Player.PLAY_WHEN_READY_CHANGE_REASON_* values, mirrored
    // so this policy stays free of Android/Media3 types.
    const val REASON_INTERNAL = 0
    const val REASON_USER_REQUEST = 1
    const val REASON_AUDIO_FOCUS_LOSS = 2
    const val REASON_AUDIO_BECOMING_NOISY = 3
    const val REASON_REMOTE = 4
    const val REASON_END_OF_MEDIA_ITEM = 5

    data class State(
        val userIntent: Boolean = false,
        /** Focus transient/permanent loss or a refused/delayed focus
         *  request: sounding is suppressed, intent is untouched. */
        val focusSuppressed: Boolean = false,
        val ducked: Boolean = false,
    ) {
        /** What the engine may actually sound with. */
        val effectivePlayWhenReady: Boolean
            get() = userIntent && !focusSuppressed
        /** Icon: ❚❚ while intent holds, buffering included. */
        val iconPlaying: Boolean get() = userIntent
    }

    fun onUserToggle(state: State, wants: Boolean): State =
        state.copy(userIntent = wants)

    /** Transient AND permanent loss: suppress only, never end intent. */
    fun onFocusLoss(state: State): State =
        state.copy(focusSuppressed = true)

    fun onFocusGain(state: State): State =
        state.copy(focusSuppressed = false, ducked = false)

    fun onDuck(state: State): State = state.copy(ducked = true)

    /** Headphones unplugged: the one system event that ends intent. */
    fun onNoisy(state: State): State =
        State(userIntent = false)

    /**
     * Toggle epoch counts explicit user/remote toggles only. Focus
     * loss, noisy, recovery restarts and programmatic starts must not
     * bump it, or a refresh captured before them reads as "user
     * toggled since capture" and resurrects the wrong intent.
     */
    fun shouldBumpToggleEpoch(reason: Int): Boolean =
        reason == REASON_USER_REQUEST || reason == REASON_REMOTE

    /**
     * Intent for the libmpv fallback. [captured] is the intent taken
     * before Media3 was stopped for the handover and [current] is the
     * live userIntent (preserved across the stop, unlike the stopped
     * engine's playWhenReady which reads false and used to AND the
     * captured intent away). A toggle since capture wins outright;
     * with no toggle, an intent ended since capture (noisy) still
     * wins over the capture.
     */
    fun fallbackIntent(
        captured: Boolean, capturedEpoch: Int,
        current: Boolean, currentEpoch: Int,
    ): Boolean = if (currentEpoch != capturedEpoch) current
        else captured && current
}
