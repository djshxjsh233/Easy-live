package com.muse.purelive.player

/** Pure decision for where an mpv load goes, JVM-testable. */
object MpvLoadPolicy {
    enum class Action { LOAD, LOAD_AUDIO_ONLY, PENDING }
    fun decide(surfaceReady: Boolean, detachedAudioOnly: Boolean): Action = when {
        surfaceReady -> Action.LOAD
        // Already detached once (background/PiP-closed): vid=no is
        // set, so load now as audio-only instead of parking the
        // stream in pending and going silent until foreground.
        detachedAudioOnly -> Action.LOAD_AUDIO_ONLY
        else -> Action.PENDING
    }
}
