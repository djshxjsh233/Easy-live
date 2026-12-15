package com.muse.purelive.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import okhttp3.OkHttpClient
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Media3 live engine tuned for low-latency live streams:
 * - small buffer window so playback stays near the live edge
 * - OkHttp data source with connection reuse / preconnect-friendly pool
 * - automatic retry on transient network errors via load error handling
 */
class LivePlayer(context: Context) {
    val exoPlayer: ExoPlayer

    var onError: ((String) -> Unit)? = null
    private var failoverUrls: List<String> = emptyList()
    private var failoverHeaders: Map<String, String> = emptyMap()
    private var failoverIndex = 0
    var onPlayingChanged: ((Boolean) -> Unit)? = null

    init {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val dataSourceFactory = OkHttpDataSource.Factory(okHttp)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")

        // Tuned from official Bilibili web player behaviour: ~1s to first
        // frame, 3-5s behind live edge, ~10s local window.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 3_000,
                /* maxBufferMs = */ 12_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        exoPlayer = ExoPlayer.Builder(context)
            .setTrackSelectionParameters(
                TrackSelectionParameters.Builder(context)
                    // HEVC/AV1 hardware first, AVC fallback (official ladder).
                    .setPreferredVideoMimeTypes(
                        MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_H264,
                    )
                    .build()
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Multi-CDN failover: try the next ranked line before surfacing.
                if (failoverIndex + 1 < failoverUrls.size) {
                    failoverIndex++
                    Log.i("PureLiveNative", "failover to line $failoverIndex")
                    playInternal(failoverUrls[failoverIndex], failoverHeaders)
                } else {
                    onError?.invoke(error.message ?: "播放错误")
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.i("PureLiveNative", "isPlaying=$isPlaying")
                onPlayingChanged?.invoke(isPlaying)
            }
        })
    }

    fun play(url: String, headers: Map<String, String> = emptyMap()) =
        playUrls(listOf(url), headers)

    fun playUrls(urls: List<String>, headers: Map<String, String> = emptyMap()) {
        if (urls.isEmpty()) return
        failoverUrls = urls; failoverHeaders = headers; failoverIndex = 0
        playInternal(urls.first(), headers)
    }

    private fun playInternal(url: String, headers: Map<String, String>) {
        if (headers.isNotEmpty()) {
            val factory = OkHttpDataSource.Factory(
                OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
            ).setUserAgent(headers["User-Agent"] ?: "Mozilla/5.0")
                .setDefaultRequestProperties(headers)
            exoPlayer.setMediaSource(
                DefaultMediaSourceFactory(factory).createMediaSource(liveItem(url))
            )
            exoPlayer.prepare(); exoPlayer.playWhenReady = true; return
        }
        exoPlayer.setMediaItem(liveItem(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private fun liveItem(url: String): MediaItem =
        MediaItem.Builder().setUri(url)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(4_000)
                    .setMinPlaybackSpeed(0.95f)
                    .setMaxPlaybackSpeed(1.08f)
                    .build()
            )
            .build()

    fun release() = exoPlayer.release()
}
