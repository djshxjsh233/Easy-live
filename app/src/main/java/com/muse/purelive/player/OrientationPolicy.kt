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

    /** True once a real decoded size is known. */
    fun sizeKnown(width: Int, height: Int): Boolean =
        width > 0 && height > 0

    /**
     * Fullscreen family for a decoded size, or null while the size
     * is still unknown (0x0 before the first frame): guessing
     * landscape then flipping cross-family when a portrait stream
     * reports its size rotated the whole UI twice. Unknown size
     * must not request a new orientation at all.
     */
    fun fullscreenOrientationOrNull(
        width: Int, height: Int,
    ): FullscreenOrientation? = if (!sizeKnown(width, height)) null
        else fullscreenOrientation(isPortraitVideo(width, height))

    /**
     * Non-player pages (hot/category/favorites/settings/search)
     * lock portrait. The lock used to live only inside the
     * player composable, so before the first room -- and after
     * leaving the player by a path that never re-ran its effect
     * -- the manifest's unspecified orientation let list pages
     * rotate landscape. Fullscreen and PiP are the exceptions:
     * fullscreen follows the stream family, PiP must not force
     * orientation on the host window.
     */
    fun lockPortraitOutsidePlayer(
        showPlayer: Boolean, inPip: Boolean,
    ): Boolean = !showPlayer && !inPip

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
            // OrientationEventListener degrees (official docs):
            // 90 = left side at the top, 270 = right side at the
            // top. Volume keys sit on the right side, so 270 is
            // "volume keys up" and the picture top must point to
            // that side: that is plain LANDSCAPE. The previous
            // mapping was inverted (user real-device 2026-12-18:
            // volume keys up showed the picture upside down).
            in 45..134 -> FlipOrientation.REVERSE_LANDSCAPE
            in 225..314 -> FlipOrientation.LANDSCAPE
            else -> null
        }
}
