package com.muse.purelive.player

import android.content.Context
import java.io.File
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.jdtech.mpv.MPVLib

/**
 * libmpv fallback engine (io.github.midasvo:libmpv AAR, the maintained
 * successor coordinate of dev.jdtech.mpv:libmpv, same dev.jdtech.mpv
 * package, GPL-3.0-or-later).
 * Used only when Media3 exhausts every CDN line: mpv/FFmpeg demuxes formats
 * Media3 cannot and tolerates broken timestamps. Hardware decode via
 * mediacodec, software fallback automatic.
 */
class MpvEngine(context: Context) {
    private val mpv: MPVLib? = runCatching { MPVLib.create(context.applicationContext) }.getOrNull()
    @Volatile private var surfaceReady = false
    @Volatile private var detachedAudioOnly = false
    // Activity stopped (background): no surface can appear, so
    // a load with no surface yet goes audio-only instead of
    // parking in pending (first background switch to libmpv).
    @Volatile private var activityStopped = false

    fun noteActivityStopped() { activityStopped = true }
    fun noteActivityStarted() { activityStopped = false }
    private data class PendingPlay(
        val urls: List<String>, val headers: Map<String, String>,
        val start: Int, val autoPlay: Boolean,
    )
    @Volatile private var pending: PendingPlay? = null
    /** Original line index the rotated mpv playlist starts at. */
    @Volatile var startLineIndex = 0
        private set
    /** Cleaned playlist length the position mapping is based on. */
    @Volatile private var playlistLineCount = 0
    /** Pause state we last commanded; mpv has no listener here, so
     *  the UI play/pause icon and PiP entry read this. */
    @Volatile var paused = true
        private set
    @Volatile private var cachedVideoSize: Pair<Int, Int>? = null
    @Volatile private var videoSizeAttempts = 0
    // Playlist position the cached size belongs to: mpv advancing
    // to another line itself must not keep the old line's shape.
    @Volatile private var cachedVideoPos = -1

    init {
        mpv?.apply {
            setOptionString("vo", "gpu")
            setOptionString("gpu-context", "android")
            setOptionString("hwdec", "mediacodec,mediacodec-copy,no")
            setOptionString("cache", "yes")
            // Long-play cache (2026-12-27): 10s/32MiB rebuffered on
            // jittery CDN lines; 30s/64MiB absorbs pauses.
            setOptionString("cache-secs", "30")
            setOptionString("demuxer-max-bytes", "64MiB")
            setOptionString("force-window", "no")
            // Natural fit: whole picture letterboxed, never
            // cropped/zoomed to fill (portrait streams).
            setOptionString("keepaspect", "yes")
            setOptionString("panscan", "0")
            setOptionString("video-zoom", "0")
            // mpv 0.42 routes http(s) through libcurl with tls-verify
            // on but no CA bundle in this build; FFmpeg networking
            // (curl off) has the same problem: its mbedTLS verifies
            // against no roots and every https line dies with
            // "certificate is not correctly signed by the trusted
            // CA" (measured 2026-12-17, all 4 bilibili lines).
            // Point tls-ca-file at a bundle built from the Android
            // system CA store so verification stays ON with real
            // roots instead of disabling it.
            setOptionString("curl-enabled", "no")
            val caBundle = caBundleFile(context)
            if (caBundle != null) {
                setOptionString("tls-verify", "yes")
                setOptionString("tls-ca-file", caBundle)
            } else {
                // No roots to verify against: verification would
                // kill every https line (black screen). These are
                // public CDN streams with no credentials, so play
                // unverified rather than not at all, and say so.
                setOptionString("tls-verify", "no")
                Log.i("PureLiveNative", "mpvTlsVerifyOffNoCaBundle")
            }
            // No yt-dlp on Android: the hook only delays line
            // failover with a doomed subprocess on every load fail.
            setOptionString("ytdl", "no")
            init()
        }
        if (mpv == null) Log.e("PureLiveNative", "libmpv create failed")
    }

    val available: Boolean get() = mpv != null

    /**
     * Export the Android system CA store into one PEM bundle
     * FFmpeg/mbedTLS can verify against. Reading
     * /system/etc/security/cacerts directly stopped working when
     * the store moved into the Conscrypt APEX (Android 14+): the
     * directory read returned nothing, no bundle was built, and
     * every https line failed verification (measured 2026-12-17,
     * kernel=mpv black screen, no caBundle log). AndroidCAStore
     * is the supported API across versions. Cached in the app
     * cache dir; rebuilt when missing/empty.
     */
    private fun caBundleFile(context: Context): String? = runCatching {
        val bundle = File(context.cacheDir, "cacerts.pem")
        // A truncated bundle (killed mid-write) is non-empty and
        // was reused forever, failing every https line; require
        // the closing marker, and write via temp+rename below.
        val bundleValid = bundle.isFile && bundle.length() > 0L &&
            runCatching {
                bundle.inputStream().use { input ->
                    val tail = ByteArray(64)
                    val skip = (bundle.length() - tail.size).coerceAtLeast(0L)
                    input.skip(skip)
                    val n = input.read(tail)
                    n > 0 && String(tail, 0, n).contains("END CERTIFICATE")
                }
            }.getOrDefault(false)
        if (!bundleValid) {
            val store = java.security.KeyStore.getInstance("AndroidCAStore")
            store.load(null, null)
            val aliases = store.aliases().toList()
            if (aliases.isEmpty()) return null
            val encoder = java.util.Base64.getMimeEncoder(64, "\n".toByteArray())
            val tmp = File(context.cacheDir, "cacerts.pem.tmp")
            tmp.bufferedWriter().use { out ->
                var written = 0
                for (alias in aliases) {
                    val cert = store.getCertificate(alias) ?: continue
                    out.write("-----BEGIN CERTIFICATE-----\n")
                    out.write(encoder.encodeToString(cert.encoded))
                    out.write("\n-----END CERTIFICATE-----\n")
                    written++
                }
                if (written == 0) { tmp.delete(); return null }
                Log.i("PureLiveNative", "mpv caBundle certs=$written")
            }
            if (!tmp.renameTo(bundle)) {
                tmp.copyTo(bundle, overwrite = true); tmp.delete()
            }
        }
        Log.i("PureLiveNative", "mpv caBundle bytes=${bundle.length()}")
        bundle.absolutePath
    }.onFailure {
        Log.e("PureLiveNative", "mpv caBundle failed", it)
    }.getOrNull()

    private var attachedHolder: SurfaceHolder? = null

    fun attach(holder: SurfaceHolder) {
        attachedHolder = holder
        mpv?.attachSurface(holder.surface)
        // Tell the VO the real surface size now and on every
        // resize (onSurfaceSize): without it mpv keeps the size
        // from attach time -- entering a portrait room attaches
        // in the 16:9 placeholder box, then the box grows tall
        // and the stale 16:9 buffer is stretched vertically into
        // a narrow pillar (user field report 2026-12-28, every
        // site's portrait rooms ~31% wide = 9:16 squared).
        val frame = holder.surfaceFrame
        if (frame.width() > 0 && frame.height() > 0)
            onSurfaceSize(frame.width(), frame.height())
        // Re-enable the video track detach() switched off for
        // background audio-only playback; surface first, then vid,
        // so the decoder restarts onto a live surface.
        runCatching { mpv?.setPropertyString("vid", "auto") }
        mpv?.setOptionString("force-window", "yes")
        surfaceReady = true
        detachedAudioOnly = false
        activityStopped = false
        pending?.let { pending = null; playUrls(it.urls, it.headers, it.start, it.autoPlay) }
    }

    /** Forward every surface resize to the mpv VO. Portrait box
     *  growth, fullscreen enter/exit and PiP swaps all resize the
     *  SurfaceView; a stale VO size letterboxes/stretches the
     *  picture inside the new rect instead of refitting it. */
    fun onSurfaceSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        runCatching {
            mpv?.setPropertyString("android-surface-size", "${width}x$height")
        }
        Log.i("PureLiveNative", "mpv surfaceSize ${width}x$height")
    }

    fun detach(holder: SurfaceHolder? = null) {
        // PiP enter/exit swaps SurfaceViews; a late surfaceDestroyed
        // from the old view must not detach the new view's surface.
        if (holder != null && attachedHolder != null &&
            holder !== attachedHolder) return
        attachedHolder = null
        surfaceReady = false
        detachedAudioOnly = true
        // Background/PiP-closed: drop the video track before the
        // surface goes, or the video chain stalls on the dead
        // surface and A/V sync drags the audio down with it
        // (silent background mpv). Audio keeps playing vid=no.
        runCatching { mpv?.setPropertyString("vid", "no") }
        runCatching { mpv?.setOptionString("force-window", "no") }
        runCatching { mpv?.detachSurface() }
        Log.i("PureLiveNative", "mpv detach vid=no audioOnly")
    }

    /**
     * Queue every CDN line as an mpv playlist so mpv advances to the
     * next line itself when one errors or ends, instead of sitting on
     * the first (already failed in Media3) line forever.
     */
    fun playUrls(
        urls: List<String>, headers: Map<String, String> = emptyMap(),
        startLineIndex: Int = 0,
        // Same pause-intent rule as Media3: fallback after a paused
        // room's lines died loads paused instead of sounding.
        autoPlay: Boolean = true,
    ) {
        val m = mpv ?: return
        // Clean first and base every index on the cleaned list:
        // blanks/duplicates in the raw list shifted the start line
        // and every later line label off the playing line.
        val clean = MpvPlaylist.cleanUrls(urls)
        if (clean.isEmpty()) {
            // No usable line: stop the old stream instead of leaving
            // it sounding, and drop any stale pending request.
            pending = null; paused = true
            playlistLineCount = 0; this.startLineIndex = 0
            cachedVideoSize = null; videoSizeAttempts = 0; cachedVideoPos = -1
            runCatching { m.command(arrayOf("stop")) }
            return
        }
        // Start at the line Media3 was on (rotated playlist), so the
        // fallback does not silently jump back to line 1.
        this.startLineIndex = MpvPlaylist.cleanedStartIndex(urls, startLineIndex)
        playlistLineCount = clean.size
        val rotated = LinePolicy.rotate(clean, this.startLineIndex)
        val commands = MpvPlaylist.loadCommands(rotated)
        cachedVideoSize = null; videoSizeAttempts = 0; cachedVideoPos = -1
        // Record the commanded pause state now, not only after the
        // surface attaches: currentAutoPlay()/the icon read `paused`
        // while pending, and a stale value from the previous room
        // inverted the first toggle.
        paused = !autoPlay
        if (MpvLoadPolicy.decide(surfaceReady, detachedAudioOnly,
                activityStopped) ==
                MpvLoadPolicy.Action.PENDING) {
            // Stop the previous room now: the pending request only
            // starts on attach, and the old stream kept sounding
            // over the new room until then.
            if (MpvPlaylist.shouldStopBeforePending(surfaceReady))
                runCatching { m.command(arrayOf("stop")) }
            pending = PendingPlay(clean, headers, this.startLineIndex, autoPlay); return
        }
        // Background audio-only load: keep vid=no/force-window=no
        // (detach set them); attach() only restores vid=auto, the
        // stream itself is already playing, no reload gap.
        if (!surfaceReady) {
            runCatching { m.setPropertyString("vid", "no") }
            runCatching { m.setOptionString("force-window", "no") }
        }
        // Always write UA: only setting it when present leaked the
        // previous room's UA onto a pasted stream with no headers.
        m.setPropertyString("user-agent", headers["User-Agent"] ?: DEFAULT_UA)
        val fields = headers.filterKeys { it != "User-Agent" }
            .entries.joinToString(",") { "${it.key}: ${it.value}" }
        m.setPropertyString("http-header-fields", fields)
        Log.i("PureLiveNative", "mpv loadfile lines=${commands.size} startLine=${this.startLineIndex}")
        // Pause intent before loadfile: setting it after let a
        // paused-intent load sound briefly while mpv processed
        // loadfile ahead of the pause property.
        m.setPropertyBoolean("pause", !autoPlay)
        commands.forEach { m.command(it) }
        m.setPropertyBoolean("pause", !autoPlay)
        paused = !autoPlay
    }

    /**
     * Original line index mpv is actually on, or null when unknown
     * (not started / property unavailable). mpv advances its playlist
     * itself when a line dies; polling this keeps the UI line label
     * truthful during fallback instead of freezing at the start line.
     */
    fun currentLineIndex(lineCount: Int): Int? {
        val m = mpv ?: return null
        // Map through the cleaned playlist actually loaded, not the
        // caller's raw count (blanks/duplicates would shift labels).
        val count = if (playlistLineCount > 0) playlistLineCount else lineCount
        if (count <= 0) return null
        val pos = runCatching {
            val method = m.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m, "playlist-pos") as? Number)?.toInt()
        }.getOrNull() ?: return null
        if (pos !in 0 until count) return null
        return LinePolicy.originalIndex(startLineIndex, pos, count)
    }

    /** Raw mpv playlist-pos: -1 when idle (every line ended/failed),
     *  null when the property is unavailable. currentLineIndex hides
     *  the -1, which left an all-lines-dead mpv looking like it was
     *  still playing forever. */
    fun playlistPos(): Int? {
        val m = mpv ?: return null
        return runCatching {
            val method = m.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m, "playlist-pos") as? Number)?.toInt()
        }.getOrNull()
    }

    /** Playback position in whole seconds (mpv time-pos), or
     *  null when unavailable. Stall watchdog input. */
    fun timePosSec(): Int? {
        val m = mpv ?: return null
        return runCatching {
            val method = m.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m, "time-pos") as? Number)?.toInt()
        }.getOrNull()
    }

    fun setPaused(value: Boolean) {
        paused = value
        // A toggle before the surface attaches rewrites the pending
        // request; otherwise attach replays its original autoPlay
        // and overrules the user.
        MpvPlaylist.pendingAutoPlayAfterPauseToggle(pending != null, value)
            ?.let { pending = pending?.copy(autoPlay = it) }
        runCatching { mpv?.setPropertyBoolean("pause", value) }
        Log.i("PureLiveNative", "mpv paused=$value")
    }

    /** Decoded video size (mpv width/height properties), or null
     *  before the first frame. Drives fullscreen orientation and
     *  the PiP aspect ratio in libmpv mode, like Media3's
     *  onVideoSizeChanged does in Media3 mode. */
    fun videoSize(): Pair<Int, Int>? {
        val pos = runCatching {
            val m0 = mpv ?: return null
            val method = m0.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m0, "playlist-pos") as? Number)?.toInt()
        }.getOrNull()
        if (pos != null && pos != cachedVideoPos) {
            cachedVideoPos = pos; cachedVideoSize = null; videoSizeAttempts = 0
        }
        cachedVideoSize?.let { return it }
        // Each failed property read logs an mpv error: probe eagerly
        // at first, then at a slow cadence instead of giving up, so
        // a stream starting after long buffering still reports its
        // real shape (see MpvVideoSizePolicy).
        val attempt = videoSizeAttempts++
        if (!MpvVideoSizePolicy.shouldProbe(attempt)) return null
        val m = mpv ?: return null
        fun prop(name: String): Int? = runCatching {
            val method = m.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m, name) as? Number)?.toInt()
        }.getOrNull()
        val w = prop("width") ?: return null
        val h = prop("height") ?: return null
        val size = if (w > 0 && h > 0) w to h else null
        if (size != null) cachedVideoSize = size
        return size
    }

    /** Picture ratio 填充屏幕 stretches inside the surface rect:
     * keepaspect=no; every other mode keeps the original aspect
     * inside its rect (the rect itself encodes cover/fit/contain).
     * Runtime property, applies to the playing stream at once and
     * survives line switches on this engine instance. */
    @Volatile private var keepAspect = true
    fun setKeepAspect(value: Boolean) {
        if (keepAspect == value) return
        keepAspect = value
        runCatching {
            mpv?.setPropertyString("keepaspect", if (value) "yes" else "no")
        }
        Log.i("PureLiveNative", "mpv keepaspect=$value")
    }

    /** mpv internal volume percent (ducking on audio-focus loss).
     *  System volume gestures are separate and untouched. */
    fun setVolumePercent(percent: Int) {
        runCatching {
            mpv?.setPropertyString("volume", percent.coerceIn(0, 100).toString())
        }
        Log.i("PureLiveNative", "mpv volumePercent=$percent")
    }

    fun stop() {
        pending = null
        paused = true
        playlistLineCount = 0
        cachedVideoSize = null; videoSizeAttempts = 0; cachedVideoPos = -1
        startLineIndex = 0
        runCatching { mpv?.setPropertyBoolean("pause", true) }
        runCatching { mpv?.command(arrayOf("stop")) }
    }

    fun destroy() {
        stop()
        runCatching { mpv?.destroy() }
    }

    companion object {
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
    }
}

@Composable
fun MpvSurface(engine: MpvEngine, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = engine.attach(holder)
                    override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) =
                        engine.onSurfaceSize(w, h)
                    override fun surfaceDestroyed(holder: SurfaceHolder) = engine.detach(holder)
                })
            }
        },
        modifier = modifier,
    )
}
