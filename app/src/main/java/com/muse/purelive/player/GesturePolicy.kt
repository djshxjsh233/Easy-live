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
