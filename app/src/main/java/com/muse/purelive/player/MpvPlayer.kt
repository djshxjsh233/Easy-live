package com.muse.purelive.player

import android.content.Context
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
 * libmpv fallback engine (dev.jdtech.mpv:libmpv AAR, GPL-3.0-or-later).
 * Used only when Media3 exhausts every CDN line: mpv/FFmpeg demuxes formats
 * Media3 cannot and tolerates broken timestamps. Hardware decode via
 * mediacodec, software fallback automatic.
 */
class MpvEngine(context: Context) {
    private val mpv: MPVLib? = runCatching { MPVLib.create(context.applicationContext) }.getOrNull()
    @Volatile private var surfaceReady = false
    @Volatile private var pending: Pair<List<String>, Map<String, String>>? = null

    init {
        mpv?.apply {
            setOptionString("vo", "gpu")
            setOptionString("gpu-context", "android")
            setOptionString("hwdec", "mediacodec,mediacodec-copy,no")
            setOptionString("cache", "yes")
            setOptionString("cache-secs", "10")
            setOptionString("demuxer-max-bytes", "32MiB")
            setOptionString("force-window", "no")
            init()
        }
        if (mpv == null) Log.e("PureLiveNative", "libmpv create failed")
    }

    val available: Boolean get() = mpv != null

    fun attach(holder: SurfaceHolder) {
        mpv?.attachSurface(holder.surface)
        mpv?.setOptionString("force-window", "yes")
        surfaceReady = true
        pending?.let { (urls, headers) -> pending = null; playUrls(urls, headers) }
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
    fun playUrls(urls: List<String>, headers: Map<String, String> = emptyMap()) {
        val m = mpv ?: return
        val commands = MpvPlaylist.loadCommands(urls)
        if (commands.isEmpty()) return
        if (!surfaceReady) { pending = urls to headers; return }
        headers["User-Agent"]?.let { m.setPropertyString("user-agent", it) }
        val fields = headers.filterKeys { it != "User-Agent" }
            .entries.joinToString(",") { "${it.key}: ${it.value}" }
        m.setPropertyString("http-header-fields", fields)
        Log.i("PureLiveNative", "mpv loadfile lines=${commands.size}")
        commands.forEach { m.command(it) }
        m.setPropertyBoolean("pause", false)
    }

    fun stop() {
        pending = null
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
