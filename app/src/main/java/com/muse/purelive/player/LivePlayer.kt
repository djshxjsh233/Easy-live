package com.muse.purelive.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.util.Log

/**
 * Media3 live engine aligned with the original pure_live player:
 * - DefaultHttpDataSource (connect 5s / read 8s / cross-protocol
 *   redirects), the data source the original Huya FLV lines play on
 * - generous buffer window so a rolling HLS playlist / FLV hiccup is
 *   absorbed instead of surfacing as an ~8s drop
 * - automatic retry on transient network errors via load error handling
 * - own audio-focus management (handleAudioFocus=false): user intent
 *   lives here, focus loss only suppresses sounding, so a stall or a
 *   refused focus re-request never flips the icon to ▶ or ends intent
 *   (PlaybackIntentPolicy; douyin field report 2026-12-22)
 */
class LivePlayer(context: Context) {
    val exoPlayer: ExoPlayer

    var onError: ((String) -> Unit)? = null
    /** All CDN lines exhausted: caller may fall back to libmpv with
     *  these. Intent is captured before Media3 stops and passed out:
     *  reading it back from the stopped engine returned false and
     *  ANDed the fallback/refresh intent away. */
    var onAllLinesFailed: ((List<String>, Map<String, String>, Boolean) -> Unit)? = null
    private var failoverUrls: List<String> = emptyList()
    private var failoverHeaders: Map<String, String> = emptyMap()
    private var failoverIndex = 0
    var onPlayingChanged: ((Boolean) -> Unit)? = null
    /** Fired once per continuous 30s playing stretch, when the
     *  recovery budget resets: the caller clears its own
     *  refresh/codec counters too, or they stayed spent for the
     *  whole room after one bad patch. */
    var onSustainedPlay: (() -> Unit)? = null
    /** User play intent (intent, Media3 reason, source). Drives the
     *  play/pause icon: isPlaying is false while buffering and the
     *  engine playWhenReady is false while focus-suppressed, both of
     *  which made the icon read "tap to play" when a tap paused. */
    var onPlayIntentChanged: ((Boolean, Int, String) -> Unit)? = null
    /** Focus suppression on/off while intent holds (banner + log). */
    var onFocusSuppressedChanged: ((Boolean) -> Unit)? = null
    private var intentState = PlaybackIntentPolicy.State()
    /** The one user-intent source for this engine. */
    val userIntent: Boolean get() = intentState.userIntent
    val focusSuppressed: Boolean get() = intentState.focusSuppressed
    private val audioFocus = MpvAudioFocus(context, owner = "media3")
    // True while we set exo.playWhenReady ourselves, so the listener
    // does not mistake our suppression flips for user/session toggles.
    private var applyingIntent = false
    // >0 while a caller that does its own resume/start work is
    // inside audioFocus.request(): a synchronous grant fires RESUME
    // inline, and running onIntentPlay there too double-recovered.
    private var resumeCallbackDepth = 0
    /** Decoded video size, for portrait/landscape fullscreen decisions. */
    var onVideoSizeChanged: ((Int, Int) -> Unit)? = null
    // Full passes over the line list before giving up: huya lines die
    // after seconds on a real device, and a fresh pass (like the
    // user's manual refresh) plays again, so exhausting the list once
    // must not end playback while the user is still in the room.
    private var lineCycles = 0
    /** Human-readable recovery note (retrying / switching line) for the UI. */
    var onReconnecting: ((String) -> Unit)? = null
    /** Actual line now playing (index, count): manual switch, automatic
     *  failover, line cycling and fresh starts all report through here
     *  so the UI never shows a line that is not playing. */
    var onLineChanged: ((Int, List<String>) -> Unit)? = null
    /** Signed CDN line is nearing its transport lease (~125s, Huya):
     *  caller should re-fetch/sign fresh URLs and restart the same line. */
    var onLineExpiring: (() -> Unit)? = null
    /** Rebuffer storm (LongPlayPolicy): caller may drop one
     *  quality tier to keep long playback smooth. */
    var onRebufferStorm: ((Int) -> Unit)? = null
    /** First FLV drop in this room: caller re-fetches fresh
     *  signed URLs (new CDN node) once; true = handled. */
    var onFlvDropRefetch: (() -> Boolean)? = null
    /** Room identity for per-room FLV adaptation; set by caller
     *  before playUrls. Change resets failure/sticky state. */
    var roomKey: String? = null
    private var lastRoomKey: String? = null
    private var flvFailures = 0
    private var stickyHls = false
    val isStickyHls: Boolean get() = stickyHls
    /** Room identity update; a change resets FLV adaptation. */
    fun noteRoom(key: String?) {
        roomKey = key
        if (key != lastRoomKey) {
            lastRoomKey = key; flvFailures = 0; stickyHls = false
            Log.i("PureLiveNative", "flvAdaptReset room=$key")
        }
    }
    private val rebufferEpisodes = mutableListOf<Long>()
    private var rebufferStartedAtMs = 0L
    private var stallExtensionsUsed = 0
    // Lease notice is per signed URL, not per generation: failover
    // to another same-batch line (or a failed refresh) must re-arm
    // the check instead of waiting for the server cut.
    private var leaseNotifiedUrl: String? = null
    private var leaseNotifiedAtMs = 0L
    // Start of the current continuous playing stretch (0 = not
    // playing); the recovery budget resets only after a full
    // sustained stretch, not on stacked per-stint timers.
    private var playingSinceMs = 0L
    // Room title/anchor for the media notification; set before each
    // start so the session never shows a blank/dead title.
    private var roomTitle = "Easy-live"
    private var roomArtist = ""
    fun setRoomMetadata(title: String, artist: String) {
        roomTitle = title; roomArtist = artist
    }
    val currentLineIndex: Int get() = failoverIndex
    val lineUrls: List<String> get() = failoverUrls

    private fun notifyLineChanged() {
        Log.i("PureLiveNative", "lineChanged index=$failoverIndex count=${failoverUrls.size}")
        onLineChanged?.invoke(failoverIndex, failoverUrls)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var retriesUsed = 0
    // Bumped on every new play/release so stale retry/watchdog callbacks die.
    private var generation = 0
    // Bumped on every recover(): a delayed retry/cycle callback from
    // an earlier recover must not overwrite the line a later recover
    // already moved to, nor resurrect playback after the give-up
    // stop (generation alone did not change between recovers).
    private var recoverToken = 0
    private var stallWatchdog: Runnable? = null
    private var frozenChecker: Runnable? = null
    @Volatile private var lastFrameAtMs = 0L
    @Volatile private var lastPlayStartMs = 0L
    /** False while the activity is stopped: frames legitimately stop
     *  rendering in background audio playback, so the frozen-picture
     *  watchdog must not fire then. PiP keeps the activity started. */
    @Volatile var foreground = true
    private var frameWatchdog: Runnable? = null
    private var hasRenderedFrame = false
    // True once lines are handed to libmpv; background resync must not
    // silently restart Media3 behind the mpv surface.
    private var fallbackActive = false
    // Error arrived while user-paused: recovering then churned
    // lines/refresh/kernel behind a paused room. Remember it and
    // recover on the next explicit play instead.
    private var pendingPausedError: String? = null

    init {
        val dataSourceFactory = httpFactory(emptyMap())

        // minBuffer >= 15s: the old 8s window matched the Huya HLS
        // playlist window (~3 segments) and playback died at ~8s.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                // vs libmpv cache-secs=10 / demuxer 32MiB: Media3
                // keeps loading to 20s buffered (HLS live window
                // permitting), capped at 60s.
                /* minBufferMs = */ 20_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 5_000,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        exoPlayer = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(segmentRetryPolicy()))
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Audio focus is managed by audioFocus below, NOT Media3:
            // handleAudioFocus=true converted a refused re-request
            // during a transient holder into a permanent pause that
            // flipped the icon to ▶ and never auto-resumed. Noisy is
            // likewise ours, so it ends intent exactly once.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            .setHandleAudioBecomingNoisy(false)
            // Original default: whole picture fit, never crop-zoom.
            .setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            .build()

        // HEVC/AV1 hardware first, AVC fallback (official codec ladder).
        exoPlayer.trackSelectionParameters = TrackSelectionParameters.Builder(context)
            .setPreferredVideoMimeTypes(
                MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_H264,
            )
            .build()

        // Every rendered video frame refreshes the frozen-picture clock.
        // Callback may run off the main thread: only touch the volatile.
        exoPlayer.setVideoFrameMetadataListener { _, _, _, _ ->
            lastFrameAtMs = SystemClock.elapsedRealtime()
        }

        audioFocus.userWantsPlay = { userIntent }
        audioFocus.onAction = { action -> onAudioFocusAction(action) }

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.i("PureLiveNative", "playerError code=${error.errorCode} ${error.message}")
                if ((!userIntent || focusSuppressed) &&
                    failoverUrls.isNotEmpty() && !fallbackActive) {
                    // Paused or focus-suppressed: recovering now churns
                    // lines (and focus requests) behind a silent room;
                    // remember and recover on play / focus gain.
                    pendingPausedError = error.message ?: "播放错误"
                    Log.i("PureLiveNative",
                        "playerError deferred intent=$userIntent suppressed=$focusSuppressed")
                    return
                }
                if (!hasRenderedFrame) retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
                recover(
                    transient = ReconnectPolicy.isTransientErrorCode(error.errorCode),
                    failureMessage = error.message ?: "播放错误",
                )
            }
            override fun onPlaybackStateChanged(state: Int) {
                Log.i("PureLiveNative",
                    "playbackState state=$state intent=$userIntent " +
                        "playWhenReady=${exoPlayer.playWhenReady} " +
                        "suppression=${exoPlayer.playbackSuppressionReason} " +
                        "focusSuppressed=$focusSuppressed line=$failoverIndex")
                // Long-play rebuffer accounting: buffering after
                // the first frame while the user wants playback.
                if (state == Player.STATE_BUFFERING && hasRenderedFrame &&
                    userIntent && !focusSuppressed && rebufferStartedAtMs == 0L) {
                    rebufferStartedAtMs = SystemClock.elapsedRealtime()
                    rebufferEpisodes += rebufferStartedAtMs
                    val pruned = LongPlayPolicy.pruneEpisodes(
                        rebufferEpisodes, rebufferStartedAtMs)
                    rebufferEpisodes.clear(); rebufferEpisodes += pruned
                    Log.i("PureLiveNative",
                        "rebufferStart count120s=${rebufferEpisodes.size} " +
                            "line=$failoverIndex")
                    if (LongPlayPolicy.isStorm(
                            rebufferEpisodes, rebufferStartedAtMs)) {
                        onRebufferStorm?.invoke(rebufferEpisodes.size)
                    }
                }
                if (state == Player.STATE_READY && rebufferStartedAtMs != 0L) {
                    Log.i("PureLiveNative",
                        "rebufferEnd durationMs=" +
                            "${SystemClock.elapsedRealtime() - rebufferStartedAtMs} " +
                            "line=$failoverIndex")
                    rebufferStartedAtMs = 0L
                    stallExtensionsUsed = 0
                }
                // Live FLV lines can end cleanly (server closes the stream)
                // with STATE_ENDED and no error: treat as a drop and recover
                // instead of sitting paused on the last frame. While
                // focus-suppressed the recovery waits for gain instead
                // of churning lines behind a call.
                if (state == Player.STATE_ENDED && userIntent &&
                    focusSuppressed && failoverUrls.isNotEmpty() &&
                    !fallbackActive) {
                    pendingPausedError = "直播流中断"
                    Log.i("PureLiveNative", "stream ended while suppressed, deferring")
                    return
                }
                if (state == Player.STATE_ENDED && userIntent &&
                    !focusSuppressed && failoverUrls.isNotEmpty()) {
                    // This line is proven bad (server closed it): go straight
                    // to the next line / refresh, never retry the same one.
                    Log.i("PureLiveNative", "live stream ended, recovering")
                    retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
                    recover(transient = true, failureMessage = "直播流中断")
                    return
                }
                // Stall watchdog: buffering continuously for 12s while the
                // user wants playback means this line is effectively dead
                // (no error ever arrives), so run the same recovery path.
                armStallWatchdog()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                Log.i("PureLiveNative",
                    "playWhenReadyChanged value=$playWhenReady reason=$reason " +
                        "intent=$userIntent suppressed=$focusSuppressed " +
                        "state=${exoPlayer.playbackState} " +
                        "suppression=${exoPlayer.playbackSuppressionReason} " +
                        "line=$failoverIndex applying=$applyingIntent")
                if (applyingIntent) return // our own suppression/intent flip
                // External toggle (media session / notification /
                // headset): this is user intent, with its real reason.
                setUserIntent(playWhenReady, reason, source = "session")
            }
            override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                Log.i("PureLiveNative",
                    "suppressionReasonChanged reason=$reason intent=$userIntent " +
                        "focusSuppressed=$focusSuppressed line=$failoverIndex")
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val displayW = (videoSize.width *
                        videoSize.pixelWidthHeightRatio).toInt()
                        .coerceAtLeast(1)
                    val rotated = videoSize.unappliedRotationDegrees == 90 ||
                        videoSize.unappliedRotationDegrees == 270
                    Log.i("PureLiveNative", "videoSize ${videoSize.width}x${videoSize.height}" +
                        " sar=${videoSize.pixelWidthHeightRatio}" +
                        " rot=${videoSize.unappliedRotationDegrees}")
                    if (rotated) onVideoSizeChanged?.invoke(videoSize.height, displayW)
                    else onVideoSizeChanged?.invoke(displayW, videoSize.height)
                }
            }
            override fun onRenderedFirstFrame() {
                hasRenderedFrame = true
                Log.i("PureLiveNative", "firstFrame rendered")
                frameWatchdog?.let { handler.removeCallbacks(it) }
                frameWatchdog = null
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.i("PureLiveNative", "isPlaying=$isPlaying")
                // Only a sustained play (>30s) earns a fresh recovery
                // budget (retries AND line cycles); brief plays on a
                // flapping line must still exhaust lines and trigger
                // a fresh-URL refresh instead of looping. Resetting
                // only retries made the cycle budget once-per-room,
                // so a long watch eventually skipped line cycling.
                if (isPlaying) {
                    if (playingSinceMs == 0L) {
                        playingSinceMs = SystemClock.elapsedRealtime()
                        val gen = generation
                        handler.postDelayed({
                            if (gen == generation &&
                                ReconnectPolicy.shouldResetBudget(
                                    playingSinceMs,
                                    SystemClock.elapsedRealtime(),
                                    exoPlayer.isPlaying)) {
                                retriesUsed = 0; lineCycles = 0
                                // Sustained play earns a fresh FLV
                                // failure count: two drops hours
                                // apart must not stick HLS.
                                flvFailures = 0
                                onSustainedPlay?.invoke()
                            }
                        }, ReconnectPolicy.SUSTAINED_PLAY_MS)
                    }
                } else {
                    playingSinceMs = 0L
                }
                onPlayingChanged?.invoke(isPlaying)
            }
        })
    }


    /**
     * Single entry for user intent on this engine (icon, PiP, media
     * session, programmatic starts). Focus loss never calls this:
     * it only suppresses sounding via [onAudioFocusAction].
     */
    fun setUserIntent(
        wants: Boolean,
        reason: Int = PlaybackIntentPolicy.REASON_USER_REQUEST,
        source: String,
    ) {
        val changed = intentState.userIntent != wants
        intentState = PlaybackIntentPolicy.onUserToggle(intentState, wants)
        Log.i("PureLiveNative",
            "playIntent intent=$wants reason=$reason source=$source " +
                "suppressed=$focusSuppressed state=${exoPlayer.playbackState} " +
                "line=$failoverIndex")
        if (wants) {
            // Request first: a refused/delayed grant suppresses via
            // the focus callback and must not be unpaused after.
            resumeCallbackDepth++
            try { audioFocus.request() } finally { resumeCallbackDepth-- }
            applyEffectivePlayWhenReady()
            onIntentPlay(source)
        } else {
            val wasSuppressed = focusSuppressed
            audioFocus.userPaused()
            intentState = intentState.copy(focusSuppressed = false, ducked = false)
            if (wasSuppressed) onFocusSuppressedChanged?.invoke(false)
            exoPlayer.volume = 1f
            applyEffectivePlayWhenReady()
            cancelStallWatchdog(); cancelFrameWatchdog()
        }
        if (changed) onPlayIntentChanged?.invoke(wants, reason, source)
    }

    /** Resume-side work once intent turns on (ended/idle/deferred). */
    private fun onIntentPlay(source: String) {
        if (fallbackActive || failoverUrls.isEmpty()) return
        if (focusSuppressed) return // gain re-runs this
        // Paused until the server closed the line: play() alone
        // never restarts a live stream, recover now instead of
        // sitting on the dead frame until the frozen watchdog.
        if (EndedResumePolicy.shouldRecoverOnResume(
                exoPlayer.playbackState == Player.STATE_ENDED,
                true, true, fallbackActive)) {
            pendingPausedError = null
            Log.i("PureLiveNative", "resume on ended stream source=$source, recovering")
            retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
            recover(transient = true, failureMessage = "直播流中断")
            return
        }
        if (EndedResumePolicy.shouldReloadOnResume(
                exoPlayer.playbackState == Player.STATE_IDLE,
                true, true, fallbackActive)) {
            // Notification/headset stop left the engine IDLE:
            // reload the same line instead of a dead play key.
            pendingPausedError = null
            Log.i("PureLiveNative", "resume on idle stream source=$source, reloading")
            generation++
            handler.removeCallbacksAndMessages(null)
            retriesUsed = 0; lineCycles = 0
            playInternal(failoverUrls[failoverIndex], failoverHeaders, true)
            return
        }
        val deferred = pendingPausedError
        if (deferred != null) {
            pendingPausedError = null
            if (!hasRenderedFrame)
                retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
            Log.i("PureLiveNative", "resume after deferred error source=$source, recovering")
            recover(transient = true, failureMessage = deferred)
            return
        }
        // Paused/suppressed time must not count as frozen time.
        lastFrameAtMs = SystemClock.elapsedRealtime()
        armStallWatchdog(); armFrameWatchdog()
    }

    private fun applyEffectivePlayWhenReady() {
        // Handed to libmpv: Media3 must stay silent whatever a
        // stray session toggle says.
        val effective = intentState.effectivePlayWhenReady && !fallbackActive
        if (exoPlayer.playWhenReady == effective) return
        applyingIntent = true
        try { exoPlayer.playWhenReady = effective }
        finally { applyingIntent = false }
    }

    private fun setFocusSuppressed(suppressed: Boolean, why: String) {
        if (intentState.focusSuppressed == suppressed) {
            applyEffectivePlayWhenReady(); return
        }
        intentState = if (suppressed)
            PlaybackIntentPolicy.onFocusLoss(intentState)
            else PlaybackIntentPolicy.onFocusGain(intentState)
        Log.i("PureLiveNative",
            "focusSuppressed=$suppressed why=$why intent=$userIntent line=$failoverIndex")
        applyEffectivePlayWhenReady()
        if (suppressed) {
            cancelStallWatchdog(); cancelFrameWatchdog()
        } else {
            lastFrameAtMs = SystemClock.elapsedRealtime()
        }
        onFocusSuppressedChanged?.invoke(suppressed)
        if (!suppressed && userIntent && resumeCallbackDepth == 0)
            onIntentPlay("focusGain")
    }

    private fun onAudioFocusAction(action: MpvAudioFocusPolicy.Action) {
        Log.i("PureLiveNative",
            "media3FocusAction action=$action intent=$userIntent line=$failoverIndex")
        when (action) {
            MpvAudioFocusPolicy.Action.PAUSE_TRANSIENT,
            MpvAudioFocusPolicy.Action.PAUSE_PERMANENT ->
                // Suppress only: intent and icon stay ❚❚, gain or a
                // granted re-request resumes automatically.
                setFocusSuppressed(true, action.name)
            MpvAudioFocusPolicy.Action.PAUSE_NOISY -> {
                // Headphones unplugged: the one system event that
                // ends intent (icon ▶, no auto-resume).
                intentState = PlaybackIntentPolicy.onNoisy(intentState)
                exoPlayer.volume = 1f
                applyEffectivePlayWhenReady()
                cancelStallWatchdog(); cancelFrameWatchdog()
                Log.i("PureLiveNative", "playIntent intent=false reason=3 source=noisy")
                onPlayIntentChanged?.invoke(false,
                    PlaybackIntentPolicy.REASON_AUDIO_BECOMING_NOISY, "noisy")
            }
            MpvAudioFocusPolicy.Action.DUCK -> {
                intentState = PlaybackIntentPolicy.onDuck(intentState)
                exoPlayer.volume = MpvAudioFocusPolicy.DUCK_VOLUME_PERCENT / 100f
            }
            MpvAudioFocusPolicy.Action.UNDUCK -> {
                intentState = intentState.copy(ducked = false)
                exoPlayer.volume = 1f
            }
            MpvAudioFocusPolicy.Action.RESUME ->
                setFocusSuppressed(false, action.name)
            MpvAudioFocusPolicy.Action.RESUME_AND_UNDUCK -> {
                exoPlayer.volume = 1f
                setFocusSuppressed(false, action.name)
            }
            MpvAudioFocusPolicy.Action.NONE -> Unit
        }
    }

    fun playUrls(
        urls: List<String>, headers: Map<String, String> = emptyMap(),
        startLineIndex: Int = 0,
        // Recovery re-fetches pass the user's pause intent through:
        // a paused room whose lines died must not start sounding
        // again just because fresh lines arrived.
        autoPlay: Boolean = true,
    ) {
        var clean = LinePolicy.cleanUrls(urls)
        var effectiveStart = startLineIndex
        if (clean.isEmpty()) return
        noteRoom(roomKey)
        if (stickyHls) {
            // This viewing stuck to HLS after repeated FLV drops:
            // fresh/quality lines start HLS, never bounce to FLV.
            clean = clean.sortedBy {
                if (CodecKernelPolicy.containerOf(it) ==
                    CodecKernelPolicy.Container.HLS) 0 else 1 }
            effectiveStart = 0
            Log.i("PureLiveNative", "flvStickyHls start lines=${clean.size}")
        }
        generation++; recoverToken++
        cancelStallWatchdog()
        handler.removeCallbacksAndMessages(null)
        failoverUrls = clean; failoverHeaders = headers
        // Quality switch / re-fetch keeps the line index when the new
        // list has it (LinePolicy), otherwise first line.
        failoverIndex = LinePolicy.keepIndex(effectiveStart, clean.size)
        retriesUsed = 0; hasRenderedFrame = false; fallbackActive = false; lineCycles = 0; pendingPausedError = null
        playingSinceMs = 0L
        val gen = generation
        notifyLineChanged()
        // onLineChanged is synchronous and may take over (codecAuto
        // stops Media3 / starts mpv, bumping generation): playing
        // here anyway restarted Media3 under mpv (double audio).
        if (gen != generation || fallbackActive) return
        playInternal(clean[failoverIndex], headers, autoPlay)
    }

    /**
     * Manual line switch (original pure_live setCellLine): same player,
     * same quality line list, stream swapped in place. Room, danmaku
     * and quality are untouched. Automatic failover continues from
     * this line (retry it, then next, then a fresh pass), with a fresh
     * retry/cycle budget for the user's explicit choice.
     */
    fun switchLine(index: Int): Boolean {
        if (!LinePolicy.isValid(index, failoverUrls.size)) return false
        // Same line is a no-op only while it can still play; idle/
        // ended (terminal error / notification stop) must reload.
        if (index == failoverIndex && !fallbackActive &&
            !LinePolicy.shouldReloadOnReselect(
                terminalError = false,
                idleOrEnded = exoPlayer.playbackState == Player.STATE_IDLE ||
                    exoPlayer.playbackState == Player.STATE_ENDED)) return true
        generation++; recoverToken++
        cancelStallWatchdog()
        cancelFrameWatchdog()
        handler.removeCallbacksAndMessages(null)
        failoverIndex = index
        retriesUsed = 0; hasRenderedFrame = false; fallbackActive = false; lineCycles = 0; pendingPausedError = null
        if (CodecKernelPolicy.containerOf(failoverUrls[index]) ==
            CodecKernelPolicy.Container.FLV) {
            // Manual FLV pick overrides adaptation for this room.
            stickyHls = false; flvFailures = 0
        }
        Log.i("PureLiveNative", "manualLineSwitch index=$index count=${failoverUrls.size}")
        val gen = generation
        notifyLineChanged()
        if (gen == generation && !fallbackActive)
            playInternal(failoverUrls[index], failoverHeaders, userIntent)
        return true
    }

    private fun cancelStallWatchdog() {
        stallWatchdog?.let { handler.removeCallbacks(it) }
        stallWatchdog = null
    }

    private fun cancelFrameWatchdog() {
        frameWatchdog?.let { handler.removeCallbacks(it) }
        frameWatchdog = null
    }

    private fun armStallWatchdog() {
        cancelStallWatchdog()
        if (!WatchdogPolicy.shouldArmStall(
                exoPlayer.playbackState == Player.STATE_BUFFERING,
                userIntent, failoverUrls.isNotEmpty(),
                fallbackActive, focusSuppressed)
        ) return
        val gen = generation
        val bufferedAtArm = exoPlayer.bufferedPosition
        val watchdog = Runnable {
            if (gen == generation && !fallbackActive &&
                exoPlayer.playbackState == Player.STATE_BUFFERING &&
                userIntent && !focusSuppressed
            ) {
                // Progress-aware: buffered position advancing
                // means slow, not dead; extend bounded times.
                // No progress in 6s recovers (was a flat 12s).
                if (LongPlayPolicy.stallProgressed(
                        bufferedAtArm, exoPlayer.bufferedPosition,
                        stallExtensionsUsed)) {
                    stallExtensionsUsed++
                    Log.i("PureLiveNative",
                        "stall progressing extend=$stallExtensionsUsed " +
                            "line=$failoverIndex")
                    armStallWatchdog()
                } else {
                    Log.i("PureLiveNative",
                        "stall watchdog fired line=$failoverIndex " +
                            "bufferedMs=${exoPlayer.bufferedPosition - exoPlayer.currentPosition}")
                    stallExtensionsUsed = 0
                    recover(transient = true, failureMessage = "播放卡顿，线路无响应")
                }
            }
        }
        stallWatchdog = watchdog
        handler.postDelayed(watchdog, LongPlayPolicy.STALL_CHECK_MS)
    }

    private fun armFrameWatchdog() {
        cancelFrameWatchdog()
        if (!WatchdogPolicy.shouldArmFrame(
                hasRenderedFrame, userIntent,
                failoverUrls.isNotEmpty(), fallbackActive, foreground,
                focusSuppressed)
        ) return
        val gen = generation
        val watchdog = Runnable {
            if (gen == generation && !fallbackActive && foreground &&
                failoverUrls.isNotEmpty() &&
                !hasRenderedFrame && userIntent && !focusSuppressed
            ) {
                Log.i("PureLiveNative", "no first frame in 10s, switching line")
                retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
                recover(transient = true, failureMessage = "画面无输出，切换线路")
            }
        }
        frameWatchdog = watchdog
        handler.postDelayed(watchdog, FRAME_TIMEOUT_MS)
    }

    private fun cancelFrozenChecker() {
        frozenChecker?.let { handler.removeCallbacks(it) }
        frozenChecker = null
    }

    /** Poll every 2s: picture frozen (audio may continue) -> next line. */
    private fun startFrozenChecker() {
        cancelFrozenChecker()
        val gen = generation
        val checker = object : Runnable {
            override fun run() {
                if (gen != generation || failoverUrls.isEmpty()) return
                if (focusSuppressed ||
                    exoPlayer.playbackSuppressionReason !=
                        Player.PLAYBACK_SUPPRESSION_REASON_NONE)
                    lastFrameAtMs = SystemClock.elapsedRealtime()
                if (FrozenFramePolicy.isFrozen(
                        SystemClock.elapsedRealtime(), lastFrameAtMs,
                        hasRenderedFrame, userIntent, foreground,
                        exoPlayer.playbackState == Player.STATE_BUFFERING,
                        failoverUrls.isNotEmpty() &&
                            exoPlayer.playbackState != Player.STATE_IDLE,
                        fallbackActive,
                        focusSuppressed ||
                            exoPlayer.playbackSuppressionReason !=
                                Player.PLAYBACK_SUPPRESSION_REASON_NONE)
                ) {
                    Log.i("PureLiveNative", "frozen frame watchdog fired")
                    retriesUsed = ReconnectPolicy.MAX_SAME_LINE_RETRIES
                    recover(transient = true, failureMessage = "画面冻结，切换线路")
                    return
                }
                checkLineLease()
                handler.postDelayed(this, FROZEN_CHECK_MS)
            }
        }
        frozenChecker = checker
        handler.postDelayed(checker, FROZEN_CHECK_MS)
    }

    /** Activity back in foreground: restart the frozen clock from now. */
    fun noteForeground() {
        foreground = true
        lastFrameAtMs = SystemClock.elapsedRealtime()
        // Returning to the app with intent held but focus lost to
        // another app: re-request once (the LOSS path deliberately
        // does not steal focus back on its own).
        if (userIntent && focusSuppressed && !fallbackActive &&
            failoverUrls.isNotEmpty()) {
            Log.i("PureLiveNative", "foreground focus re-request line=$failoverIndex")
            audioFocus.request()
        }
        // A line (re)started in background had no frame watchdog;
        // arm it now that a surface exists again.
        if (!hasRenderedFrame) armFrameWatchdog()
    }

    /**
     * Signed Huya CDN lines carry their issue instant in `seqid`; the
     * server closes the connection ~125s after that even while wsTime is
     * valid. Ask the caller for fresh URLs once the current line is
     * ~100s old, so playback hands over before the visible cut.
     */
    private fun checkLineLease() {
        // Paused rooms must not churn re-fetches, and a room handed to
        // libmpv must not be yanked back to Media3 by the lease check.
        if (fallbackActive ||
            !LineLeasePolicy.shouldRefresh(
                userIntent && !focusSuppressed,
                failoverUrls.isNotEmpty())) return
        val url = failoverUrls.getOrNull(failoverIndex) ?: return
        val issuedAt = com.muse.purelive.site.HuyaStreamUrls.signedAtMs(url) ?: return
        val nowMs = System.currentTimeMillis()
        val age = nowMs - issuedAt
        // Same URL re-notifies after a gap: a failed refresh (or a
        // refresh returning the identical signed URL) otherwise
        // never re-armed and the server cut the line at ~125s.
        if (LineLeasePolicy.shouldNotify(
                age, leaseNotifiedUrl == url, nowMs - leaseNotifiedAtMs)) {
            leaseNotifiedUrl = url; leaseNotifiedAtMs = nowMs
            Log.i("PureLiveNative", "line lease age=${age}ms, refreshing urls")
            onLineExpiring?.invoke()
        }
    }

    /**
     * Bounded recovery: retry the same line with backoff for transient
     * failures, then fail over to the next CDN line, then hand all lines
     * to the libmpv fallback (or surface the error if there is none).
     */
    private fun recover(transient: Boolean, failureMessage: String) {
        // Lines already handed to libmpv/refresh: a late Media3
        // error/ended/watchdog must not restart recovery behind
        // the mpv surface. playUrls/switchLine/clearFallback
        // re-enable it for the next Media3 start.
        if (fallbackActive) return
        // Per-room FLV adaptation before generic recovery.
        val currentUrl = failoverUrls.getOrNull(failoverIndex)
        if (currentUrl != null && CodecKernelPolicy.containerOf(currentUrl) ==
            CodecKernelPolicy.Container.FLV && !stickyHls) {
            flvFailures++
            val hasHls = failoverUrls.any {
                CodecKernelPolicy.containerOf(it) ==
                    CodecKernelPolicy.Container.HLS }
            Log.i("PureLiveNative",
                "flvFailure count=$flvFailures line=$failoverIndex " +
                    "hadFrame=$hasRenderedFrame hasHls=$hasHls")
            if (FlvAdaptPolicy.shouldStickHls(flvFailures, hasHls)) {
                stickyHls = true
                failoverUrls = failoverUrls.sortedBy {
                    if (CodecKernelPolicy.containerOf(it) ==
                        CodecKernelPolicy.Container.HLS) 0 else 1 }
                failoverIndex = 0; retriesUsed = 0; lineCycles = 0
                generation++; recoverToken++
                cancelStallWatchdog(); cancelFrameWatchdog()
                cancelFrozenChecker()
                Log.i("PureLiveNative",
                    "flvStickyHls engaged failures=$flvFailures")
                onReconnecting?.invoke("FLV 线路不稳，已切 HLS 保流畅…")
                val gen = generation
                notifyLineChanged()
                if (gen == generation && !fallbackActive)
                    playInternal(failoverUrls[0], failoverHeaders, userIntent)
                return
            }
            if (FlvAdaptPolicy.shouldRefetchFirst(
                    flvFailures, hasRenderedFrame) &&
                onFlvDropRefetch?.invoke() == true) {
                Log.i("PureLiveNative", "flvDropRefetch handled")
                return
            }
        }
        recoverToken++
        val token = recoverToken
        cancelStallWatchdog()
        cancelFrameWatchdog()
        // Frozen checker must not fire during the backoff window and
        // start a second recover over this one; playInternal re-arms.
        cancelFrozenChecker()
        if (failoverUrls.isEmpty()) {
            onError?.invoke(failureMessage)
            return
        }
        when (ReconnectPolicy.decide(transient, retriesUsed, failoverIndex, failoverUrls.size)) {
            ReconnectPolicy.Action.RETRY_SAME_LINE -> {
                val delay = ReconnectPolicy.backoffMs(retriesUsed)
                retriesUsed++
                val gen = generation
                val url = failoverUrls[failoverIndex]
                Log.i("PureLiveNative", "retry line $failoverIndex attempt $retriesUsed in ${delay}ms")
                onReconnecting?.invoke("断线重连中（第 $retriesUsed 次）…")
                handler.postDelayed({
                    // Respect a pause pressed during the backoff window
                    // instead of force-resuming playback. Token check:
                    // a newer recover/stop supersedes this callback.
                    if (gen == generation && token == recoverToken && !fallbackActive)
                        playInternal(url, failoverHeaders, userIntent)
                }, delay)
            }
            ReconnectPolicy.Action.NEXT_LINE -> {
                failoverIndex++
                retriesUsed = 0
                Log.i("PureLiveNative", "failover to line $failoverIndex")
                val gen = generation
                notifyLineChanged()
                // Synchronous callback may have handed the room to
                // mpv (FLV+HEVC landing): do not restart Media3.
                if (gen != generation || fallbackActive ||
                    failoverIndex >= failoverUrls.size) return
                onReconnecting?.invoke("已切换备用线路 ${failoverIndex + 1}/${failoverUrls.size} 重连中…")
                playInternal(failoverUrls[failoverIndex], failoverHeaders, userIntent)
            }
            ReconnectPolicy.Action.GIVE_UP -> {
                // Huya lines die after seconds but reconnecting plays
                // again (user's manual refresh proved it): cycle the
                // line list a few passes before refreshing URLs / mpv,
                // so a drop self-heals instead of ending playback.
                if (ReconnectPolicy.shouldCycleLines(lineCycles, failoverUrls.size)) {
                    lineCycles++
                    failoverIndex = 0; retriesUsed = 0
                    val gen = generation
                    Log.i("PureLiveNative", "cycling lines pass $lineCycles")
                    onReconnecting?.invoke("线路中断，自动重连中…")
                    handler.postDelayed({
                        if (gen == generation && token == recoverToken &&
                            !fallbackActive && failoverUrls.isNotEmpty()) {
                            notifyLineChanged()
                            if (gen == generation && !fallbackActive &&
                                failoverUrls.isNotEmpty())
                                playInternal(failoverUrls[0], failoverHeaders, userIntent)
                        }
                    }, 1_000L)
                    return
                }
                // Stop Media3 before handing over: on the black-screen
                // path its audio is still playing, and on the stall path
                // it may start late -- either would double up with the
                // libmpv fallback (or with the refreshed lines).
                cancelFrozenChecker()
                // Capture intent BEFORE stopping and pass it out;
                // userIntent itself is preserved across the stop so
                // later reads stay truthful too.
                val capturedIntent = userIntent
                applyingIntent = true
                try { exoPlayer.playWhenReady = false }
                finally { applyingIntent = false }
                exoPlayer.stop()
                if (onAllLinesFailed != null && failoverUrls.isNotEmpty()) {
                    fallbackActive = true
                    Log.i("PureLiveNative",
                        "all Media3 lines failed, libmpv fallback intent=$capturedIntent")
                    onAllLinesFailed?.invoke(
                        failoverUrls, failoverHeaders, capturedIntent)
                } else {
                    onError?.invoke(failureMessage)
                }
            }
        }
    }

    private fun playInternal(url: String, headers: Map<String, String>, autoPlay: Boolean = true) {
        // Per-attempt frame state: a previous line rendering must not make
        // this line look healthy (error retry + watchdog both key off it).
        hasRenderedFrame = false
        lastFrameAtMs = SystemClock.elapsedRealtime()
        lastPlayStartMs = lastFrameAtMs
        startFrozenChecker()
        // Line identity for field logs: index/container/host only,
        // never the signed query.
        Log.i("PureLiveNative",
            "playLine index=$failoverIndex count=${failoverUrls.size} " +
                "container=${CodecKernelPolicy.containerOf(url).name.lowercase()} " +
                "host=${runCatching { java.net.URI(url).host }.getOrNull()} " +
                "intent=$autoPlay suppressed=$focusSuppressed")
        // Intent first, focus request second, engine last: a
        // refused/delayed grant suppresses sounding but the intent
        // (and icon) survive, and the retry loop/gain resumes.
        val intentChanged = intentState.userIntent != autoPlay
        intentState = PlaybackIntentPolicy.onUserToggle(intentState, autoPlay)
        if (autoPlay) {
            resumeCallbackDepth++
            try { audioFocus.request() } finally { resumeCallbackDepth-- }
        } else audioFocus.userPaused()
        if (!autoPlay) {
            intentState = intentState.copy(focusSuppressed = false, ducked = false)
            exoPlayer.volume = 1f
        }
        // Black-screen watchdog: audio may play with no video frame ever
        // rendered (e.g. HEVC-in-FLV). If no first frame in 10s of wanted
        // playback, this line is unusable: skip to the next line instead
        // of sitting black. Armed after intent is applied below.
        if (headers.isNotEmpty()) {
            val factory = httpFactory(headers)
            exoPlayer.setMediaSource(
                DefaultMediaSourceFactory(factory)
                    .setLoadErrorHandlingPolicy(segmentRetryPolicy())
                    .createMediaSource(liveItem(url))
            )
        } else {
            exoPlayer.setMediaItem(liveItem(url))
        }
        exoPlayer.prepare()
        applyEffectivePlayWhenReady()
        armFrameWatchdog(); armStallWatchdog()
        if (intentChanged) onPlayIntentChanged?.invoke(autoPlay,
            PlaybackIntentPolicy.REASON_INTERNAL, "playInternal")
    }

    /** DefaultHttpDataSource aligned with original pure_live parameters. */
    private fun httpFactory(headers: Map<String, String>): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .setConnectTimeoutMs(HttpTimeoutPolicy.CONNECT_MS)
            .setReadTimeoutMs(HttpTimeoutPolicy.READ_MS)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)

    /**
     * Segment/playlist loads retry 3x with 0.5/1/2s backoff inside
     * Media3 so a hiccup never surfaces as a visible reconnect;
     * 403/404 (dead signed URL) fail fast into line failover instead
     * of hammering it. Non-retriable errors keep Media3's verdict.
     */
    private fun segmentRetryPolicy(): LoadErrorHandlingPolicy =
        object : DefaultLoadErrorHandlingPolicy() {
            override fun getMinimumLoadableRetryCount(dataType: Int): Int =
                SegmentRetryPolicy.RETRY_COUNT
            override fun getRetryDelayMsFor(
                loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
            ): Long {
                if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET)
                    return C.TIME_UNSET
                val status = (loadErrorInfo.exception as?
                    HttpDataSource.InvalidResponseCodeException)?.responseCode
                val delay = SegmentRetryPolicy.delayMs(
                    loadErrorInfo.errorCount, status)
                Log.i("PureLiveNative",
                    "loadRetry errorCount=${loadErrorInfo.errorCount} " +
                        "http=$status delayMs=$delay line=$failoverIndex")
                return delay ?: C.TIME_UNSET
            }
        }

    private fun liveItem(url: String): MediaItem =
        MediaItem.Builder().setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(roomTitle)
                    .setArtist(roomArtist.ifBlank { null })
                    .build())
            .setLiveConfiguration(
                LiveOffsetPolicy.forUrl(url).let { cfg ->
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(cfg.targetOffsetMs)
                        .setMinOffsetMs(cfg.minOffsetMs)
                        .setMaxOffsetMs(cfg.maxOffsetMs)
                        .setMinPlaybackSpeed(cfg.minSpeed)
                        .setMaxPlaybackSpeed(cfg.maxSpeed)
                        .build()
                }
            )
            .build()

    /**
     * Long background stay: the decoder may keep audio at the live edge
     * while the picture stays frozen on the destroyed surface (seen on
     * pure_live). Reload the current line so picture and audio rejoin
     * the live edge together; the frame watchdog then verifies a frame
     * really renders again and switches line if it does not.
     */
    fun resumeFromBackground(elapsedMs: Long) {
        if (!BackgroundResyncPolicy.shouldResync(
                elapsedMs, userIntent, failoverUrls.isNotEmpty() && !fallbackActive,
                msSinceLastStart = if (lastPlayStartMs == 0L) Long.MAX_VALUE
                    else SystemClock.elapsedRealtime() - lastPlayStartMs)
        ) return
        Log.i("PureLiveNative", "background return resync elapsed=${elapsedMs}ms line=$failoverIndex")
        onReconnecting?.invoke("后台返回，画面重同步中…")
        // Fresh reload supersedes a deferred paused error:
        // leaving it set made the next pause->play recover a
        // healthy stream (playUrls/switchLine/stop all clear it).
        pendingPausedError = null
        playInternal(failoverUrls[failoverIndex], failoverHeaders, userIntent)
    }

    val isPlaying: Boolean get() = exoPlayer.isPlaying
    /** Play intent with lines loaded (buffering/reconnecting counts):
     * PiP entry keyed on isPlaying missed exactly those moments,
     * while libmpv entered PiP on intent -- inconsistent. */
    val wantsPlayback: Boolean get() =
        userIntent && failoverUrls.isNotEmpty() && !fallbackActive

    /**
     * Terminal fallback failure (MEDIA3-only / libmpv unavailable):
     * libmpv never took the room, so clear fallbackActive or the
     * ENDED/IDLE resume recovery stays blocked and play is dead.
     */
    fun clearFallback() { fallbackActive = false }

    /**
     * Hand the room to libmpv from a path that did not go through
     * recover() (refresh found no fresh lines / refresh failed):
     * Media3 may still be playing the retained lines there, and
     * starting mpv over it doubled the audio. Stop Media3 and mark
     * the fallback so late callbacks/watchdogs stay out; lines and
     * index are kept for a possible clearFallback() resume.
     */
    fun handOverToFallback() {
        // Invalidate queued retry/cycle callbacks too, like stop():
        // they only checked gen/token and could restart Media3
        // under mpv after the handover.
        generation++; recoverToken++
        fallbackActive = true
        cancelFrozenChecker(); cancelStallWatchdog(); cancelFrameWatchdog()
        applyingIntent = true
        try { exoPlayer.playWhenReady = false }
        finally { applyingIntent = false }
        exoPlayer.stop()
        // Release Media3 focus before the caller requests mpv focus:
        // requesting mpv first made the two requests fight and the
        // loser read as a permanent loss. Intent is preserved.
        audioFocus.deactivate()
        intentState = intentState.copy(focusSuppressed = false, ducked = false)
        exoPlayer.volume = 1f
        Log.i("PureLiveNative",
            "media3 stopped for mpv handover line=$failoverIndex intent=$userIntent")
    }

    /** Stop playback and forget lines (back to list). */
    fun stop() {
        generation++; recoverToken++
        cancelFrozenChecker()
        cancelStallWatchdog()
        cancelFrameWatchdog()
        handler.removeCallbacksAndMessages(null)
        failoverUrls = emptyList(); failoverIndex = 0; retriesUsed = 0; pendingPausedError = null
        playingSinceMs = 0L; leaseNotifiedUrl = null; leaseNotifiedAtMs = 0L
        notifyLineChanged()
        val hadIntent = userIntent
        intentState = PlaybackIntentPolicy.State()
        audioFocus.deactivate()
        exoPlayer.volume = 1f
        applyingIntent = true
        try { exoPlayer.playWhenReady = false }
        finally { applyingIntent = false }
        exoPlayer.stop(); exoPlayer.clearMediaItems()
        if (hadIntent) onPlayIntentChanged?.invoke(false,
            PlaybackIntentPolicy.REASON_INTERNAL, "stop")
        Log.i("PureLiveNative", "player stopped (back to list)")
    }

    fun release() {
        generation++; recoverToken++
        cancelFrozenChecker()
        cancelStallWatchdog()
        cancelFrameWatchdog()
        handler.removeCallbacksAndMessages(null)
        audioFocus.deactivate()
        exoPlayer.release()
    }

    private companion object {
        const val STALL_TIMEOUT_MS = 6_000L // = LongPlayPolicy.STALL_CHECK_MS
        const val FRAME_TIMEOUT_MS = 10_000L
        const val FROZEN_CHECK_MS = 2_000L
    }
}
