package com.muse.purelive.player

/**
 * Pure volume-gesture math, JVM unit-testable.
 *
 * A vertical drag arrives as many small events (a few px each).
 * Converting each event straight to whole volume steps truncates
 * almost every event to zero, so a full-screen swipe barely moved
 * the volume. Carry the fractional remainder across events instead:
 * a swipe over the full height covers the full volume range.
 */
/**
 * Whether player gestures (tap controls, double-tap fullscreen,
 * vertical volume/brightness drag) may run. In PiP the window is
 * picture-only: a drag there silently changed volume/brightness
 * and a tap flipped invisible control state, with no hint shown.
 */
object PlayerGesturePolicy {
    fun gesturesEnabled(pipMode: Boolean): Boolean = !pipMode
}

object VolumeGesturePolicy {
    /**
     * Returns (whole steps to apply now, fractional remainder to
     * carry into the next drag event). Dragging up (negative
     * dragAmount) raises the volume.
     */
    fun accumulate(
        previousRemainder: Float,
        dragAmount: Float,
        heightPx: Int,
        maxVolume: Int,
    ): Pair<Int, Float> {
        if (heightPx <= 0 || maxVolume <= 0) return 0 to 0f
        val total = previousRemainder + (-dragAmount / heightPx * maxVolume)
        val steps = total.toInt()
        return steps to (total - steps)
    }
}

/**
 * Starting point for the brightness gesture. The window override is
 * -1 (BRIGHTNESS_OVERRIDE_NONE) until the gesture first runs;
 * assuming 0.5 then made the first drag jump the screen to ~50%
 * whatever the system brightness actually was.
 */
object BrightnessGesturePolicy {
    /**
     * @param windowOverride current window screenBrightness (0..1,
     *   negative = follow system)
     * @param systemBrightness255 Settings.System SCREEN_BRIGHTNESS
     *   (0..255, negative/unknown when unreadable)
     */
    fun initial(windowOverride: Float, systemBrightness255: Int): Float = when {
        windowOverride.isFinite() && windowOverride >= 0f ->
            windowOverride.coerceIn(0.01f, 1f)
        systemBrightness255 in 0..255 ->
            (systemBrightness255 / 255f).coerceIn(0.01f, 1f)
        else -> 0.5f
    }
}
