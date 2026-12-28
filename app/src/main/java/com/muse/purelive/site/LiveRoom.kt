package com.muse.purelive.site

/**
 * One quality tier and its lines. [codecs] / [formats] are parallel
 * to [urls] (same index = same line) and carry the server-reported
 * video codec (Bilibili codec_name, Kuaishou descriptor, Douyin
 * options codec / verified encode) and container format (Bilibili
 * format_name, Douyin stream_data hls/flv key). "" or a shorter list
 * means the server did not say -- never guessed from the URL; the
 * kernel policy (CodecKernelPolicy) treats unknown as "user kernel".
 * Huya (codec=264 request) and Douyu (hevc=0 request) are AVC by
 * construction and deliberately leave these empty.
 */
data class QualityOption(
    val label: String,
    val urls: List<String>,
    val codecs: List<String> = emptyList(),
    val formats: List<String> = emptyList(),
    /**
     * Stable tier identity (bilibili qn / douyu rate / huya
     * bitRate / douyin sdk_key / kuaishou level), distinct from
     * the display label: two tiers can share a label (douyin
     * origin+uhd both 蓝光, kuaishou same name at two levels)
     * and merging/selecting by label lost a whole tier.
     * Empty = legacy construction, label is the identity.
     */
    val id: String = "",
    /**
     * Server-declared picture size for this tier (douyin
     * options.qualities[].resolution, kuaishou representation
     * width/height or the room landscape flag as 9x16/16x9), 0x0
     * when the server does not say. Geometry hint only: it frames
     * the player before the first frame and a plausible decoder
     * size replaces it (StreamGeometryPolicy, pure_live geometry
     * hint). Never used to crop.
     */
    val width: Int = 0,
    val height: Int = 0,
    /** Server-declared tier bitrate in kbps (douyu multirates
     *  `bit`), 0 when the server does not say. Entry-cap policy
     *  only; never shown as a measured rate. */
    val bitrateKbps: Int = 0,
) {
    val effectiveId: String get() = id.ifEmpty { label }
    fun codecAt(index: Int): String = codecs.getOrElse(index) { "" }
    fun formatAt(index: Int): String = formats.getOrElse(index) { "" }

    /**
     * Drop blank/duplicate urls (LinePolicy.cleanUrls semantics)
     * keeping the parallel metadata aligned with the survivors;
     * cleaning urls alone would shift codecs onto the wrong lines.
     */
    fun cleaned(): QualityOption {
        // Trim first, dedupe on the trimmed value, and keep the
        // parallel codec/format of the surviving index: cleaning
        // urls alone (or deduping untrimmed) shifted metadata
        // onto the wrong lines / kept a padded duplicate.
        val seen = mutableSetOf<String>()
        val keep = urls.indices.filter {
            val u = urls[it].trim()
            u.isNotEmpty() && seen.add(u)
        }
        if (keep.size == urls.size &&
            keep.all { urls[it] == urls[it].trim() }) return this
        return QualityOption(
            label,
            keep.map { urls[it].trim() },
            keep.map { codecAt(it) },
            keep.map { formatAt(it) },
            id, width, height, bitrateKbps,
        )
    }
}

data class LiveRoom(
    val site: String,
    val roomId: String,
    val nickname: String,
    val isLive: Boolean,
    val streamUrl: String?,
    val headers: Map<String, String>,
    val streamUrls: List<String> = listOfNotNull(streamUrl),
    val qualities: List<QualityOption> = emptyList(),
    val danmakuId: String = "",
    val extra: Map<String, String> = emptyMap(),
    // Room title/cover/avatar as separate fields: fetchers used to
    // glue "nickname · title" into nickname, which then polluted
    // favorites/history cards (title shown as anchor, duplicated).
    val title: String = "",
    val cover: String? = null,
    val avatar: String? = null,
)
