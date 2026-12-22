package com.muse.purelive.player

/** Pure decision for where an mpv load goes, JVM-testable. */
object MpvLoadPolicy {
    enum class Action { LOAD, LOAD_AUDIO_ONLY, PENDING }
    fun decide(
        surfaceReady: Boolean, detachedAudioOnly: Boolean,
        activityStopped: Boolean = false,
    ): Action = when {
        surfaceReady -> Action.LOAD
        // Already detached once (background/PiP-closed): vid=no is
        // set, so load now as audio-only instead of parking the
        // stream in pending and going silent until foreground.
        detachedAudioOnly -> Action.LOAD_AUDIO_ONLY
        // First-ever mpv switch while backgrounded: no surface
        // was ever attached, so detach never ran and the load
        // parked in pending -- silent until foreground, with the
        // old Media3 lines already stopped. Activity stop is
        // the missing input: no surface can appear while
        // stopped, so load audio-only now; attach on return
        // re-enables vid on the already-playing stream.
        activityStopped -> Action.LOAD_AUDIO_ONLY
        else -> Action.PENDING
    }
}
