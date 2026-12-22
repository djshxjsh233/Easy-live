package com.muse.purelive.player

/**
 * Pure aspect-fit sizing, JVM-testable. A portrait stream's box
 * follows the stream ratio at full width: capping the box height at
 * 560dp while keeping full width made the fitted surface
 * 560*ratio wide (315dp for 9:16 on a 360-400dp phone) -- a narrow
 * pillar with black bars both sides (user field report 2026-12-22).
 */
object AspectFitPolicy {
    /** Box height for a full-width portrait box at [ratio] (w/h). */
    fun portraitBoxHeight(boxWidth: Float, ratio: Float): Float =
        if (ratio > 0f) boxWidth / ratio else boxWidth * 9f / 16f

    /** Largest [ratio] rectangle inside the box, centred by caller. */
    fun fitSize(boxWidth: Float, boxHeight: Float, ratio: Float):
        Pair<Float, Float> {
        val r = if (ratio > 0f) ratio else 16f / 9f
        val w = minOf(boxWidth, boxHeight * r)
        return w to w / r
    }
}
