package com.muse.purelive.player

import com.muse.purelive.data.PlaybackEngine
import com.muse.purelive.data.PlayerKernel
import com.muse.purelive.data.PlayerKernelPolicy

/**
 * Automatic kernel decision from the line's server-reported codec
 * and container (user decision 2026-12-21: auto-switch, auto-judge).
 *
 * Media3's FLV extractor cannot decode HEVC-in-FLV (black screen
 * with audio; Douyin verified 2026-12-15, all probed rooms
 * hevc+aac), while HEVC in HLS/TS hardware-decodes fine and libmpv
 * decodes FLV+HEVC. So exactly one combination forces libmpv:
 *
 * - FLV + HEVC -> libmpv, whatever kernel the user picked
 *   (including MEDIA3-only: the line is unplayable there, and the
 *   stored setting is NOT rewritten -- the next ordinary line /
 *   room starts back on the user's kernel).
 * - HLS + HEVC, FLV + AVC, anything else -> the user's kernel.
 * - Codec missing/unknown -> the user's kernel; a decode failure
 *   then rides the existing line-failover / refresh / mpv-fallback
 *   chain instead of a second guessing layer here.
 *
 * Codec comes only from server metadata carried on the line
 * (QualityOption.codecs: Bilibili codec_name, Kuaishou descriptor,
 * Douyin options codec / verified site encode); it is never guessed
 * from the URL. The container comes from the server format field
 * when present (Bilibili format_name, Douyin stream_data hls/flv
 * keys), else from the URL path suffix.
 *
 * Stateless on purpose: every start (room, quality, line, refresh,
 * failover landing) re-decides from that line alone, which is what
 * makes switching back to an ordinary line restore the user's
 * kernel with no sticky state to clear.
 */
object CodecKernelPolicy {
    enum class Container { FLV, HLS, UNKNOWN }

    data class Decision(
        val engine: PlaybackEngine,
        /** True only for the FLV+HEVC override. */
        val forcedMpv: Boolean,
        /** Log reason: flv-hevc | user. */
        val reason: String,
        val container: Container,
        /** Normalized codec, "" when the server did not say. */
        val codec: String,
    )

    /**
     * Normalize a server codec spelling to avc/hevc/av1 where it is
     * provably one of those; anything else stays as its lowercase
     * self (never treated as HEVC), blank stays "" (unknown).
     */
    fun normalizeCodec(raw: String?): String {
        val v = raw?.trim()?.lowercase().orEmpty()
        if (v.isEmpty()) return ""
        return when {
            // Descriptor strings can carry parameters
            // (e.g. "hev1.1.6.L120", "avc1.640028").
            v == "hevc" || v == "h265" || v == "265" ||
                v.startsWith("hev1") || v.startsWith("hvc1") ||
                v.contains("hevc") || v.contains("h265") -> "hevc"
            v == "avc" || v == "h264" || v == "264" ||
                v.startsWith("avc1") || v.contains("h264") -> "avc"
            v == "av1" || v.startsWith("av01") -> "av1"
            else -> v
        }
    }

    /**
     * Container from the server format field first (flv / ts /
     * fmp4 / hls as Bilibili format_name and Douyin stream_data
     * keys report them), then the URL path suffix. Query strings
     * never prove a container.
     */
    fun containerOf(url: String, serverFormat: String? = null): Container {
        when (serverFormat?.trim()?.lowercase()) {
            "flv" -> return Container.FLV
            "hls", "m3u8", "m3u", "ts", "fmp4" -> return Container.HLS
        }
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".flv") -> Container.FLV
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> Container.HLS
            else -> Container.UNKNOWN
        }
    }

    fun decide(
        userKernel: PlayerKernel,
        codec: String?,
        container: Container,
    ): Decision {
        val normalized = normalizeCodec(codec)
        val forced = container == Container.FLV && normalized == "hevc"
        return if (forced) Decision(
            engine = PlaybackEngine.MPV, forcedMpv = true,
            reason = "flv-hevc", container = container, codec = normalized,
        ) else Decision(
            engine = PlayerKernelPolicy.initialEngine(userKernel),
            forcedMpv = false, reason = "user",
            container = container, codec = normalized,
        )
    }

    /**
     * Parallel codec/format metadata for a bare streamUrls pool (no
     * quality ladder): container provable from the URL suffix, codec
     * unknown. Douyin's encode is NOT assumed: HEVC rooms
     * (2026-12-15) and AVC rooms (2026-12-27) both exist and the
     * ladder carries the server v_codec per line; the bare pool
     * only serves rooms with no ladder, where guessing HEVC would
     * force libmpv on AVC lines. Every bare-pool entry path must
     * use this, not empty lists.
     */
    fun barePoolMetadata(site: String?, lines: List<String>):
        Pair<List<String>, List<String>> {
        val codecs = lines.map { "" }
        val formats = lines.map {
            when (containerOf(it)) {
                Container.FLV -> "flv"
                Container.HLS -> "hls"
                Container.UNKNOWN -> ""
            }
        }
        return codecs to formats
    }

    /** Decide for one line of a quality's parallel metadata. */
    fun decideLine(
        userKernel: PlayerKernel,
        url: String,
        codec: String?,
        serverFormat: String?,
    ): Decision = decide(userKernel, codec, containerOf(url, serverFormat))

    /**
     * The one log line every start emits, so a kernel switch (or
     * the restore back to the user's kernel) is provable from logs:
     * kernel_auto site=.. container=flv|hls|unknown
     * codec=hevc|avc|..|unknown kernel=mpv|media3
     * reason=flv-hevc|user
     */
    fun logLine(site: String?, decision: Decision): String =
        "kernel_auto site=${site?.takeIf { it.isNotBlank() } ?: "unknown"} " +
            "container=${decision.container.name.lowercase()} " +
            "codec=${decision.codec.ifEmpty { "unknown" }} " +
            "kernel=${if (decision.engine == PlaybackEngine.MPV) "mpv" else "media3"} " +
            "reason=${decision.reason}"
}
