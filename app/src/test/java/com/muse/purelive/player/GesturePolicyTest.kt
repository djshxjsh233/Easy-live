package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GesturePolicyTest {
    @Test fun smallDragsAccumulateIntoSteps() {
        // 15 events of -10px on a 1000px tall player, max volume 15:
        // each event is 0.15 steps, together 2.25 -> 2 whole steps.
        var remainder = 0f
        var steps = 0
        repeat(15) {
            val (s, r) = VolumeGesturePolicy.accumulate(remainder, -10f, 1000, 15)
            steps += s; remainder = r
        }
        assertEquals(2, steps)
        assertEquals(0.25f, remainder, 0.001f)
    }

    @Test fun fullHeightSwipeCoversFullRange() {
        val (steps, remainder) = VolumeGesturePolicy.accumulate(0f, -1000f, 1000, 15)
        assertEquals(15, steps)
        assertEquals(0f, remainder, 0.001f)
    }

    @Test fun draggingDownLowersVolume() {
        var remainder = 0f
        var steps = 0
        repeat(15) {
            val (s, r) = VolumeGesturePolicy.accumulate(remainder, 10f, 1000, 15)
            steps += s; remainder = r
        }
        assertEquals(-2, steps)
    }

    @Test fun degenerateInputsAreSafe() {
        assertEquals(0 to 0f, VolumeGesturePolicy.accumulate(0.5f, -10f, 0, 15))
        assertEquals(0 to 0f, VolumeGesturePolicy.accumulate(0.5f, -10f, 1000, 0))
    }
}
