package com.muse.purelive.player

/**
 * Pure orientation decisions, JVM unit-testable. The app takes over
 * rotation itself (OrientationEventListener + requestedOrientation),
 * so playback rotates even when the system rotation lock is on,
 * like pure_live.
 */
object OrientationPolicy {
    /** Portrait stream (douyin/kuaishou vertical live): h > w. */
    fun isPortraitVideo(width: Int, height: Int): Boolean =
        width > 0 && height > width

    enum class DeviceTilt { PORTRAIT, LANDSCAPE, UNKNOWN }

    /** OrientationEventListener degrees -> tilt bucket. */
    fun tilt(degrees: Int): DeviceTilt = when (degrees) {
        in 45..134, in 225..314 -> DeviceTilt.LANDSCAPE
        in 315..359, in 0..44, in 135..224 -> DeviceTilt.PORTRAIT
        else -> DeviceTilt.UNKNOWN // ORIENTATION_UNKNOWN (-1)
    }

    /**
     * Fullscreen target for a tilt while playing: landscape tilt on a
     * landscape stream enters fullscreen; portrait tilt leaves it.
     * Portrait streams fullscreen in portrait, so tilt never forces
     * them sideways (that shrank vertical live into a small strip).
     * Null = keep current state.
     */
    fun fullscreenForTilt(
        tilt: DeviceTilt,
        portraitVideo: Boolean,
        currentlyFullscreen: Boolean,
    ): Boolean? = when {
        portraitVideo -> null
        tilt == DeviceTilt.LANDSCAPE && !currentlyFullscreen -> true
        tilt == DeviceTilt.PORTRAIT && currentlyFullscreen -> false
        else -> null
    }
}
