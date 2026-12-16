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
}
