package com.muse.purelive.player

/**
 * Stream geometry acquisition, aligned with the original pure_live
 * (live_stream_geometry_hint.dart + portrait_stream_support.dart):
 *
 * 1. Platform-declared geometry first: the selected quality tier's
 *    server resolution (douyin options.qualities[].resolution, e.g.
 *    "720x1280") or the room's landscape flag (kuaishou) classifies
 *    the programme BEFORE the first frame, so a portrait room opens
 *    in a full-width portrait box instead of a 16:9 box that jumps
 *    ~500dp taller once the decoder reports its size.
 * 2. A plausible post-rotation decoder size (Media3
 *    onVideoSizeChanged with SAR/rotation applied, libmpv
 *    width/height) is authoritative and replaces the hint: the hint
 *    never overrides it and never manufactures crop coordinates.
 * 3. Malformed decoder metadata (ratio outside the displayable
 *    [1/2.39, 2.39] band, e.g. a broken sample-aspect ratio turning
 *    9:16 into a narrow strip) falls back to the hint, else to the
 *    conventional 9:16 / 16:9 for its orientation.
 *
 * Pure and JVM-testable; callers keep hint and decoder sizes apart
 * and render only the resolved geometry.
 */
object StreamGeometryPolicy {
    data class Geometry(val width: Int, val height: Int, val source: String) {
        val known: Boolean get() = width > 0 && height > 0
        val ratio: Float get() =
            if (known) width.toFloat() / height.toFloat() else 16f / 9f
    }

    val UNKNOWN = Geometry(0, 0, "unknown")

    // Displayable ratio band (pure_live PortraitPresentationPolicy /
    // Android PiP limits): outside it the metadata is malformed.
    const val MIN_RATIO = 1.0 / 2.39
    const val MAX_RATIO = 2.39

    /** "720x1280" / "720×1280" -> 720 to 1280; anything else null. */
    fun parseResolution(text: String?): Pair<Int, Int>? {
        val match = Regex("""(\d{2,5})\s*[xX×*]\s*(\d{2,5})""")
            .find(text?.trim().orEmpty()) ?: return null
        val w = match.groupValues[1].toIntOrNull() ?: return null
        val h = match.groupValues[2].toIntOrNull() ?: return null
        return if (validatedHint(w, h)) w to h else null
    }

    /**
     * Server-declared dimensions are trusted only inside generous
     * live bounds (pure_live _validatedHint): a placeholder or a
     * square audio card must not frame the player.
     */
    fun validatedHint(width: Int, height: Int): Boolean {
        if (width < 120 || height < 120 ||
            width > 16384 || height > 16384) return false
        val ratio = width.toDouble() / height.toDouble()
        return ratio in 0.30..3.50
    }

    /** Conventional shape from an orientation flag alone (kuaishou
     *  room.landscape): a hint only, the decoder's exact ratio
     *  replaces it on the first frame. */
    fun conventional(portrait: Boolean): Pair<Int, Int> =
        if (portrait) 9 to 16 else 16 to 9

    fun resolve(
        hintWidth: Int, hintHeight: Int,
        decoderWidth: Int, decoderHeight: Int,
    ): Geometry {
        if (decoderWidth > 0 && decoderHeight > 0) {
            val ratio = decoderWidth.toDouble() / decoderHeight.toDouble()
            if (ratio in MIN_RATIO..MAX_RATIO)
                return Geometry(decoderWidth, decoderHeight, "decoder")
            // Malformed decoder ratio: hint wins, else conventional
            // for the orientation the decoder still proves.
            if (validatedHint(hintWidth, hintHeight))
                return Geometry(hintWidth, hintHeight, "hintMalformedDecoder")
            val (w, h) = conventional(decoderHeight > decoderWidth)
            return Geometry(w, h, "decoderMalformedFallback")
        }
        if (validatedHint(hintWidth, hintHeight) ||
            // Conventional 9x16 / 16x9 flag hints are below the
            // 120px server bound by construction; accept exactly
            // those two shapes as hints too.
            (hintWidth to hintHeight) == conventional(true) ||
            (hintWidth to hintHeight) == conventional(false))
            return Geometry(hintWidth, hintHeight, "hint")
        return UNKNOWN
    }
}
