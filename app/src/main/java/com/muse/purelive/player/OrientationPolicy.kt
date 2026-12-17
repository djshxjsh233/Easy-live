package com.muse.purelive.player

/**
 * Pure orientation decisions, JVM unit-testable.
 *
 * Rotation rule (user-corrected 2026-12-17): rotating the phone must
 * NOT enter or leave fullscreen and must NOT switch between portrait
 * and landscape. Fullscreen is entered only by the fullscreen/rotate
 * button. Inside fullscreen the picture only follows a 180-degree
 * flip: landscape stays landscape (normal <-> reverse, volume keys
 * up <-> down) and portrait stays portrait (normal <-> reverse).
 * That is exactly Android's sensorLandscape / sensorPortrait.
 */
object OrientationPolicy {
    /** Portrait stream (douyin/kuaishou vertical live): h > w. */
    fun isPortraitVideo(width: Int, height: Int): Boolean =
        width > 0 && height > width

    enum class FullscreenOrientation { SENSOR_LANDSCAPE, SENSOR_PORTRAIT }

    /** Fullscreen orientation family for a stream; never cross-family. */
    fun fullscreenOrientation(portraitVideo: Boolean): FullscreenOrientation =
        if (portraitVideo) FullscreenOrientation.SENSOR_PORTRAIT
        else FullscreenOrientation.SENSOR_LANDSCAPE

    enum class FlipOrientation { LANDSCAPE, REVERSE_LANDSCAPE, PORTRAIT, REVERSE_PORTRAIT }

    /**
     * Explicit 180-degree flip target inside fullscreen, from
     * OrientationEventListener degrees. sensorPortrait alone does
     * not flip to reverse portrait on devices that disallow upside
     * -down rotation (measured on the emulator: gravity reversed,
     * display stayed ROTATION_0), so fullscreen explicitly requests
     * the reverse direction. Cross-family tilts return null: tilting
     * sideways never switches portrait<->landscape and never enters
     * or leaves fullscreen.
     */
    fun flipOrientation(portraitVideo: Boolean, degrees: Int): FlipOrientation? =
        if (portraitVideo) when (degrees) {
            in 315..359, in 0..44 -> FlipOrientation.PORTRAIT
            in 135..224 -> FlipOrientation.REVERSE_PORTRAIT
            else -> null
        } else when (degrees) {
            in 45..134 -> FlipOrientation.LANDSCAPE
            in 225..314 -> FlipOrientation.REVERSE_LANDSCAPE
            else -> null
        }
}
