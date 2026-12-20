package com.muse.purelive.player

import com.muse.purelive.player.MpvAudioFocusPolicy.Action
import com.muse.purelive.player.MpvAudioFocusPolicy.Event
import com.muse.purelive.player.MpvAudioFocusPolicy.State
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvAudioFocusPolicyTest {
    @Test fun transientLossPausesAndGainResumesWhenUserStillWantsPlay() {
        val lost = MpvAudioFocusPolicy.decide(State(), Event.LOSS_TRANSIENT, true)
        assertEquals(Action.PAUSE_TRANSIENT, lost.action)
        assertTrue(lost.state.playbackBlocked)
        val gained = MpvAudioFocusPolicy.decide(lost.state, Event.GAIN, true)
        assertEquals(Action.RESUME, gained.action)
        assertFalse(gained.state.playbackBlocked)
    }

    @Test fun userPauseDuringTransientLossIsNotOverruledByGain() {
        val lost = MpvAudioFocusPolicy.decide(State(), Event.LOSS_TRANSIENT, true)
        // User pauses while focus-paused, then focus returns.
        val gained = MpvAudioFocusPolicy.decide(lost.state, Event.GAIN, false)
        assertEquals(Action.NONE, gained.action)
        assertFalse(gained.state.pausedByFocus)
    }

    @Test fun duckAndUnduck() {
        val ducked = MpvAudioFocusPolicy.decide(
            State(), Event.LOSS_TRANSIENT_CAN_DUCK, true)
        assertEquals(Action.DUCK, ducked.action)
        val gained = MpvAudioFocusPolicy.decide(ducked.state, Event.GAIN, true)
        assertEquals(Action.UNDUCK, gained.action)
        assertFalse(gained.state.ducked)
    }

    @Test fun duckThenTransientLossResumesAndUnducks() {
        val ducked = MpvAudioFocusPolicy.decide(
            State(), Event.LOSS_TRANSIENT_CAN_DUCK, true).state
        val lost = MpvAudioFocusPolicy.decide(ducked, Event.LOSS_TRANSIENT, true)
        assertEquals(Action.PAUSE_TRANSIENT, lost.action)
        val gained = MpvAudioFocusPolicy.decide(lost.state, Event.GAIN, true)
        assertEquals(Action.RESUME_AND_UNDUCK, gained.action)
        assertEquals(State(), gained.state)
    }

    @Test fun permanentLossAndNoisyBlockUntilExplicitPlay() {
        for (event in listOf(Event.LOSS, Event.NOISY)) {
            val lost = MpvAudioFocusPolicy.decide(State(), event, true)
            assertTrue(lost.state.blocked)
            // A later gain alone never resurrects playback.
            val gained = MpvAudioFocusPolicy.decide(lost.state, Event.GAIN, true)
            assertEquals(Action.NONE, gained.action)
            assertTrue(gained.state.blocked)
            // Explicit user play re-requests; a granted request clears.
            assertFalse(MpvAudioFocusPolicy.onRequestGranted(gained.state).blocked)
        }
        assertEquals(Action.PAUSE_PERMANENT,
            MpvAudioFocusPolicy.decide(State(), Event.LOSS, true).action)
        assertEquals(Action.PAUSE_NOISY,
            MpvAudioFocusPolicy.decide(State(), Event.NOISY, true).action)
    }

    @Test fun lossesWhileUserPausedDoNotPauseOrDuck() {
        assertEquals(Action.NONE, MpvAudioFocusPolicy.decide(
            State(), Event.LOSS_TRANSIENT, false).action)
        assertEquals(Action.NONE, MpvAudioFocusPolicy.decide(
            State(), Event.LOSS_TRANSIENT_CAN_DUCK, false).action)
        assertEquals(Action.NONE, MpvAudioFocusPolicy.decide(
            State(), Event.NOISY, false).action)
    }

    @Test fun userPauseClearsFocusState() {
        val dirty = State(pausedByFocus = true, ducked = true, blocked = true)
        assertEquals(State(), MpvAudioFocusPolicy.onUserPause())
        assertTrue(dirty.playbackBlocked)
    }

    @Test fun synchronousGrantResumesAndUnducksWithoutGainCallback() {
        val paused = State(pausedByFocus = true, ducked = true)
        val d = MpvAudioFocusPolicy.onRequestGrantedDecision(paused, true)
        assertEquals(Action.RESUME_AND_UNDUCK, d.action)
        assertEquals(State(), d.state)
        assertEquals(Action.UNDUCK, MpvAudioFocusPolicy
            .onRequestGrantedDecision(State(ducked = true), true).action)
        assertEquals(Action.NONE, MpvAudioFocusPolicy
            .onRequestGrantedDecision(State(blocked = true), true).action)
    }

    @Test fun redundantRequestSkippedOnlyWhileHeldAndNotBlocked() {
        // Held + ducked: auto-restart re-request unducked early.
        assertTrue(MpvAudioFocusPolicy.shouldSkipRequest(true, State(ducked = true)))
        assertTrue(MpvAudioFocusPolicy.shouldSkipRequest(true, State()))
        // Not held / blocked / focus-paused: request must go through.
        assertFalse(MpvAudioFocusPolicy.shouldSkipRequest(false, State()))
        assertFalse(MpvAudioFocusPolicy.shouldSkipRequest(true, State(blocked = true)))
        assertFalse(MpvAudioFocusPolicy.shouldSkipRequest(
            true, State(pausedByFocus = true, ducked = true)))
    }

    @Test fun delayedGrantResumesOnGainEvenFromBlocked() {
        // Permanent loss blocked the room; explicit play during a
        // call got REQUEST_DELAYED, and the later GAIN must resume
        // instead of leaving the room silent.
        val delayed = MpvAudioFocusPolicy.onDelayedDecision(
            MpvAudioFocusPolicy.State(blocked = true), userWantsPlay = true)
        assertEquals(MpvAudioFocusPolicy.Action.PAUSE_TRANSIENT, delayed.action)
        val gain = MpvAudioFocusPolicy.decide(delayed.state,
            MpvAudioFocusPolicy.Event.GAIN, userWantsPlay = true)
        assertEquals(MpvAudioFocusPolicy.Action.RESUME, gain.action)
    }
}
