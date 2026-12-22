package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MpvLoadPolicyTest {
    @Test fun detachedLoadsAudioOnlyNotPending() {
        assertEquals(MpvLoadPolicy.Action.LOAD,
            MpvLoadPolicy.decide(surfaceReady = true, detachedAudioOnly = false))
        assertEquals(MpvLoadPolicy.Action.LOAD_AUDIO_ONLY,
            MpvLoadPolicy.decide(surfaceReady = false, detachedAudioOnly = true))
        assertEquals(MpvLoadPolicy.Action.PENDING,
            MpvLoadPolicy.decide(surfaceReady = false, detachedAudioOnly = false))
    }
    @Test fun leaseRenotifyLeavesRoomBeforeCut() {
        // 100s first notify + 6s renotify = 106s, ahead of ~125s cut.
        assertEquals(6_000L, LineLeasePolicy.RENOTIFY_MS)
    }

    @Test fun firstBackgroundSwitchLoadsAudioOnly() {
        // No surface ever attached, no detach, activity stopped:
        // audio-only now, not parked silent in pending.
        assertEquals(MpvLoadPolicy.Action.LOAD_AUDIO_ONLY,
            MpvLoadPolicy.decide(surfaceReady = false,
                detachedAudioOnly = false, activityStopped = true))
        // Foreground switch before surface attach still parks
        // briefly for the surface.
        assertEquals(MpvLoadPolicy.Action.PENDING,
            MpvLoadPolicy.decide(surfaceReady = false,
                detachedAudioOnly = false, activityStopped = false))
    }
}
