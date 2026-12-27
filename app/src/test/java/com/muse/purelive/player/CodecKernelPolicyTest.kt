package com.muse.purelive.player

import com.muse.purelive.data.PlaybackEngine
import com.muse.purelive.data.PlayerKernel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodecKernelPolicyTest {
    private fun decide(kernel: PlayerKernel, url: String, codec: String?, format: String? = null) =
        CodecKernelPolicy.decideLine(kernel, url, codec, format)

    @Test fun flvHevcForcesMpvWhateverUserPicked() {
        for (kernel in PlayerKernel.entries) {
            val d = decide(kernel, "https://cdn/live.flv?token=x", "hevc")
            assertEquals(PlaybackEngine.MPV, d.engine, "$kernel")
            assertTrue(d.forcedMpv, "$kernel")
            assertEquals("flv-hevc", d.reason)
        }
        // Server format proves FLV even when the url has no suffix
        // (Bilibili format_name=flv + codec_name=hevc).
        val d = decide(PlayerKernel.AUTO, "https://cdn/live?x=1", "hevc", "flv")
        assertEquals(PlaybackEngine.MPV, d.engine)
        assertTrue(d.forcedMpv)
    }

    @Test fun hlsHevcStaysOnUserKernel() {
        // HEVC in HLS hardware-decodes in Media3; no override.
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.AUTO, "https://cdn/live.m3u8", "hevc").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.MEDIA3, "https://cdn/live.m3u8", "hevc").engine)
        assertEquals(PlaybackEngine.MPV,
            decide(PlayerKernel.MPV, "https://cdn/live.m3u8", "hevc").engine)
        assertFalse(decide(PlayerKernel.AUTO, "https://cdn/live.m3u8", "hevc").forcedMpv)
        // Bilibili ts/fmp4 formats are the HLS family.
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.AUTO, "https://cdn/live", "hevc", "ts").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.AUTO, "https://cdn/live", "hevc", "fmp4").engine)
    }

    @Test fun flvAvcStaysOnUserKernel() {
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.AUTO, "https://cdn/live.flv", "avc").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(PlayerKernel.MEDIA3, "https://cdn/live.flv", "h264").engine)
        assertEquals(PlaybackEngine.MPV,
            decide(PlayerKernel.MPV, "https://cdn/live.flv", "avc").engine)
        assertFalse(decide(PlayerKernel.AUTO, "https://cdn/live.flv", "avc").forcedMpv)
    }

    @Test fun missingCodecStaysOnUserKernel() {
        // Unknown codec is never guessed from the container: the
        // existing failover/fallback chain handles a decode failure.
        for (codec in listOf<String?>(null, "", "  ")) {
            assertEquals(PlaybackEngine.MEDIA3,
                decide(PlayerKernel.AUTO, "https://cdn/live.flv", codec).engine)
            assertEquals(PlaybackEngine.MEDIA3,
                decide(PlayerKernel.MEDIA3, "https://cdn/live.flv", codec).engine)
            assertEquals(PlaybackEngine.MPV,
                decide(PlayerKernel.MPV, "https://cdn/live.flv", codec).engine)
            assertFalse(decide(PlayerKernel.AUTO, "https://cdn/live.flv", codec).forcedMpv)
        }
        // Unknown container + hevc does not force either.
        assertFalse(decide(PlayerKernel.AUTO, "https://cdn/live", "hevc").forcedMpv)
        // Query strings never prove a container.
        assertFalse(decide(PlayerKernel.AUTO,
            "https://cdn/live?format=.flv", "hevc").forcedMpv)
    }

    @Test fun switchingBackRestoresUserKernel() {
        // Stateless per start: forced line, then ordinary line /
        // next room, returns to exactly the user's kernel. The
        // stored setting is an input here, never mutated.
        val user = PlayerKernel.MEDIA3
        assertEquals(PlaybackEngine.MPV,
            decide(user, "https://cdn/a.flv", "hevc").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(user, "https://cdn/a.m3u8", "hevc").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(user, "https://cdn/b.flv", "avc").engine)
        assertEquals(PlaybackEngine.MPV,
            decide(user, "https://cdn/b.flv", "hevc").engine)
        assertEquals(PlaybackEngine.MEDIA3,
            decide(user, "https://cdn/c.flv", "").engine)
        assertEquals(PlayerKernel.MEDIA3, user)
    }

    @Test fun codecSpellingsNormalize() {
        assertEquals("hevc", CodecKernelPolicy.normalizeCodec("HEVC"))
        assertEquals("hevc", CodecKernelPolicy.normalizeCodec("h265"))
        assertEquals("hevc", CodecKernelPolicy.normalizeCodec("hev1.1.6.L120"))
        assertEquals("avc", CodecKernelPolicy.normalizeCodec("h264"))
        assertEquals("avc", CodecKernelPolicy.normalizeCodec("264"))
        assertEquals("avc", CodecKernelPolicy.normalizeCodec("avc1.640028"))
        assertEquals("av1", CodecKernelPolicy.normalizeCodec("av01.0.08M"))
        assertEquals("", CodecKernelPolicy.normalizeCodec(null))
        assertEquals("", CodecKernelPolicy.normalizeCodec(" "))
    }

    @Test fun logLineShape() {
        val forced = decide(PlayerKernel.AUTO, "https://cdn/a.flv", "hevc")
        assertEquals(
            "kernel_auto site=抖音 container=flv codec=hevc kernel=mpv reason=flv-hevc",
            CodecKernelPolicy.logLine("抖音", forced))
        val user = decide(PlayerKernel.AUTO, "https://cdn/a.m3u8", "")
        assertEquals(
            "kernel_auto site=unknown container=hls codec=unknown kernel=media3 reason=user",
            CodecKernelPolicy.logLine(null, user))
    }

    @Test fun barePoolMetadataCodecUnknownNotGuessed() {
        // Douyin encode is not assumed (AVC rooms measured
        // 2026-12-27): bare pool codec unknown, user kernel;
        // server v_codec on ladder lines still routes FLV+HEVC.
        val lines = listOf("https://cdn/a.m3u8?x=1", "https://cdn/b.flv?x=1",
            "https://cdn/c")
        val (codecs, formats) = CodecKernelPolicy.barePoolMetadata("抖音", lines)
        assertEquals(listOf("", "", ""), codecs)
        assertEquals(listOf("hls", "flv", ""), formats)
        assertEquals(PlaybackEngine.MEDIA3, CodecKernelPolicy.decideLine(
            PlayerKernel.MEDIA3, lines[1], codecs[1], formats[1]).engine)
        assertEquals(PlaybackEngine.MPV, CodecKernelPolicy.decideLine(
            PlayerKernel.MEDIA3, lines[1], "hevc", formats[1]).engine)
        val (otherCodecs, otherFormats) =
            CodecKernelPolicy.barePoolMetadata("快手", lines)
        assertEquals(listOf("", "", ""), otherCodecs)
        assertEquals(listOf("hls", "flv", ""), otherFormats)
    }
}
