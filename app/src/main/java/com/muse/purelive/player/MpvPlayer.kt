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
    @Volatile private var pending: Triple<List<String>, Map<String, String>, Int>? = null
    /** Original line index the rotated mpv playlist starts at. */
    @Volatile var startLineIndex = 0
        private set
    /** Pause state we last commanded; mpv has no listener here, so
     *  the UI play/pause icon and PiP entry read this. */
    @Volatile var paused = true
        private set
    @Volatile private var cachedVideoSize: Pair<Int, Int>? = null
    @Volatile private var videoSizeAttempts = 0

    init {
        mpv?.apply {
            setOptionString("vo", "gpu")
            setOptionString("gpu-context", "android")
            setOptionString("hwdec", "mediacodec,mediacodec-copy,no")
            setOptionString("cache", "yes")
            setOptionString("cache-secs", "10")
            setOptionString("demuxer-max-bytes", "32MiB")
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
            setOptionString("tls-verify", "yes")
            caBundleFile(context)?.let { setOptionString("tls-ca-file", it) }
            // No yt-dlp on Android: the hook only delays line
            // failover with a doomed subprocess on every load fail.
            setOptionString("ytdl", "no")
            init()
        }
        if (mpv == null) Log.e("PureLiveNative", "libmpv create failed")
    }

    val available: Boolean get() = mpv != null

    /**
     * Concatenate the Android system CA store
     * (/system/etc/security/cacerts, one PEM per file) into one
     * bundle FFmpeg/mbedTLS can verify against. Cached in the app
     * cache dir; rebuilt when missing/empty. Null when the store
     * cannot be read (mpv then keeps its default behaviour).
     */
    private fun caBundleFile(context: Context): String? = runCatching {
        val bundle = File(context.cacheDir, "cacerts.pem")
        if (!bundle.isFile || bundle.length() == 0L) {
            val store = File("/system/etc/security/cacerts")
            val certs = store.listFiles()?.sortedBy { it.name }
                ?.filter { it.isFile } ?: emptyList()
            if (certs.isEmpty()) return null
            bundle.outputStream().buffered().use { out ->
                certs.forEach { cert ->
                    out.write(cert.readBytes())
                    out.write('\n'.code)
                }
            }
        }
        Log.i("PureLiveNative", "mpv caBundle bytes=${bundle.length()}")
        bundle.absolutePath
    }.getOrNull()

    fun attach(holder: SurfaceHolder) {
        mpv?.attachSurface(holder.surface)
        mpv?.setOptionString("force-window", "yes")
        surfaceReady = true
        pending?.let { (urls, headers, start) -> pending = null; playUrls(urls, headers, start) }
    }

    fun detach() {
        surfaceReady = false
        runCatching { mpv?.setOptionString("force-window", "no") }
        runCatching { mpv?.detachSurface() }
    }

    fun play(url: String, headers: Map<String, String> = emptyMap()) =
        playUrls(listOf(url), headers)

    /**
     * Queue every CDN line as an mpv playlist so mpv advances to the
     * next line itself when one errors or ends, instead of sitting on
     * the first (already failed in Media3) line forever.
     */
    fun playUrls(
        urls: List<String>, headers: Map<String, String> = emptyMap(),
        startLineIndex: Int = 0,
    ) {
        val m = mpv ?: return
        // Start at the line Media3 was on (rotated playlist), so the
        // fallback does not silently jump back to line 1.
        this.startLineIndex = LinePolicy.keepIndex(startLineIndex, urls.size)
        val rotated = LinePolicy.rotate(urls, this.startLineIndex)
        val commands = MpvPlaylist.loadCommands(rotated)
        if (commands.isEmpty()) return
        cachedVideoSize = null; videoSizeAttempts = 0
        if (!surfaceReady) { pending = Triple(urls, headers, this.startLineIndex); return }
        headers["User-Agent"]?.let { m.setPropertyString("user-agent", it) }
        val fields = headers.filterKeys { it != "User-Agent" }
            .entries.joinToString(",") { "${it.key}: ${it.value}" }
        m.setPropertyString("http-header-fields", fields)
        Log.i("PureLiveNative", "mpv loadfile lines=${commands.size} startLine=${this.startLineIndex}")
        commands.forEach { m.command(it) }
        m.setPropertyBoolean("pause", false)
        paused = false
    }

    /**
     * Original line index mpv is actually on, or null when unknown
     * (not started / property unavailable). mpv advances its playlist
     * itself when a line dies; polling this keeps the UI line label
     * truthful during fallback instead of freezing at the start line.
     */
    fun currentLineIndex(lineCount: Int): Int? {
        val m = mpv ?: return null
        if (lineCount <= 0) return null
        val pos = runCatching {
            val method = m.javaClass.getMethod("getPropertyInt", String::class.java)
            (method.invoke(m, "playlist-pos") as? Number)?.toInt()
        }.getOrNull() ?: return null
        if (pos !in 0 until lineCount) return null
        return LinePolicy.originalIndex(startLineIndex, pos, lineCount)
    }

    fun setPaused(value: Boolean) {
        paused = value
        runCatching { mpv?.setPropertyBoolean("pause", value) }
        Log.i("PureLiveNative", "mpv paused=$value")
    }

    /** Decoded video size (mpv width/height properties), or null
     *  before the first frame. Drives fullscreen orientation and
     *  the PiP aspect ratio in libmpv mode, like Media3's
     *  onVideoSizeChanged does in Media3 mode. */
    fun videoSize(): Pair<Int, Int>? {
        cachedVideoSize?.let { return it }
        // Each failed property read logs an mpv error; cap attempts
        // per playUrls so a dead stream does not spam forever.
        if (videoSizeAttempts >= 15) return null
        videoSizeAttempts++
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

    fun stop() {
        pending = null
        paused = true
        runCatching { mpv?.command(arrayOf("stop")) }
    }

    fun destroy() {
        stop()
        runCatching { mpv?.destroy() }
    }
}

@Composable
fun MpvSurface(engine: MpvEngine, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = engine.attach(holder)
                    override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) {}
                    override fun surfaceDestroyed(holder: SurfaceHolder) = engine.detach()
                })
            }
        },
        modifier = modifier,
    )
}
