package com.muse.purelive.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Android side of libmpv audio focus: requests AUDIOFOCUS_GAIN with
 * media/movie attributes (same as Media3's handleAudioFocus), maps
 * system focus changes and ACTION_AUDIO_BECOMING_NOISY through
 * [MpvAudioFocusPolicy], and reports the decided action. The caller
 * owns user intent and the mpv engine; this class only owns the
 * focus request, the noisy receiver and the policy state.
 *
 * One instance per activity. request() on explicit play / libmpv
 * start, userPaused() on user pause, deactivate() when leaving
 * libmpv (kernel switch, back to list, failure) so Media3's own
 * focus handling never fights a stale libmpv request.
 */
class MpvAudioFocus(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var state = MpvAudioFocusPolicy.State()
    private var noisyRegistered = false
    /** Focus currently held (granted, not permanently lost/abandoned). */
    private var held = false

    /** Decided action for the caller to apply to mpv/intent/UI. */
    var onAction: ((MpvAudioFocusPolicy.Action) -> Unit)? = null
    /** Current user intent, read at event time (never cached here). */
    var userWantsPlay: () -> Boolean = { false }

    val playbackBlocked: Boolean get() = state.playbackBlocked

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        val event = when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> MpvAudioFocusPolicy.Event.GAIN
            AudioManager.AUDIOFOCUS_LOSS -> MpvAudioFocusPolicy.Event.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                MpvAudioFocusPolicy.Event.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                MpvAudioFocusPolicy.Event.LOSS_TRANSIENT_CAN_DUCK
            else -> return@OnAudioFocusChangeListener
        }
        dispatch(event)
    }

    private val focusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build())
            .setOnAudioFocusChangeListener(
                listener, Handler(Looper.getMainLooper()))
            .setWillPauseWhenDucked(false)
            .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                dispatch(MpvAudioFocusPolicy.Event.NOISY)
        }
    }

    private fun dispatch(event: MpvAudioFocusPolicy.Event) {
        when (event) {
            MpvAudioFocusPolicy.Event.GAIN -> held = true
            MpvAudioFocusPolicy.Event.LOSS,
            MpvAudioFocusPolicy.Event.NOISY -> held = false
            else -> Unit // transient/duck: request stays in the stack
        }
        val decision = MpvAudioFocusPolicy.decide(state, event, userWantsPlay())
        state = decision.state
        // Headphones unplugged: playback pauses for good, so drop
        // the focus request + noisy receiver instead of leaving
        // both registered until the next explicit play.
        if (event == MpvAudioFocusPolicy.Event.NOISY) abandon()
        Log.i("PureLiveNative",
            "mpvAudioFocus event=$event action=${decision.action} state=$state")
        if (decision.action != MpvAudioFocusPolicy.Action.NONE)
            onAction?.invoke(decision.action)
    }

    /**
     * Request focus for an explicit play / libmpv start. Delayed
     * grant pauses until the gain arrives; a failed request pauses
     * as a permanent loss instead of sounding over the holder.
     */
    fun request() {
        registerNoisy()
        // Already holding focus (automatic restart): re-requesting
        // read as a fresh grant and unducked volume early.
        if (MpvAudioFocusPolicy.shouldSkipRequest(held, state)) {
            Log.i("PureLiveNative", "mpvAudioFocus request skipped held state=$state")
            return
        }
        when (audioManager.requestAudioFocus(focusRequest)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                held = true
                val decision = MpvAudioFocusPolicy
                    .onRequestGrantedDecision(state, userWantsPlay())
                state = decision.state
                if (decision.action != MpvAudioFocusPolicy.Action.NONE)
                    onAction?.invoke(decision.action)
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                held = false
                val decision = MpvAudioFocusPolicy
                    .onDelayedDecision(state, userWantsPlay())
                state = decision.state
                if (decision.action != MpvAudioFocusPolicy.Action.NONE)
                    onAction?.invoke(decision.action)
            }
            else -> { held = false; dispatch(MpvAudioFocusPolicy.Event.LOSS) }
        }
        Log.i("PureLiveNative", "mpvAudioFocus request state=$state")
    }

    /** User pause: abandon so gain cannot resume them, clear state. */
    fun userPaused() {
        state = MpvAudioFocusPolicy.onUserPause()
        abandon()
    }

    /** Leaving libmpv entirely: abandon and forget focus state. */
    fun deactivate() {
        state = MpvAudioFocusPolicy.State()
        abandon()
    }

    private fun abandon() {
        held = false
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        unregisterNoisy()
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                appContext.registerReceiver(
                    noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(noisyReceiver, filter)
            noisyRegistered = true
        }.onFailure {
            Log.w("PureLiveNative", "mpvAudioFocus noisy register failed", it)
        }
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        noisyRegistered = false
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
    }
}
