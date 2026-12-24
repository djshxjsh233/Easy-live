package com.muse.purelive.site

import org.json.JSONObject

/**
 * Douyin quality ladder, 1:1 with the official payload
 * (verified live 2026-12-21, enter API + HTML state):
 *  - `live_core_sdk_data.pull_data.options.qualities[]` is the
 *    server's own tier list: {name:标清/高清/超清/蓝光/原画,
 *    sdk_key:ld/sd/hd/uhd/origin, level, resolution, v_bit_rate}
 *    and `options.default_quality` the server default.
 *  - `pull_data.stream_data` (JSON string) `data.<sdk_key>.main`
 *    carries {flv,hls} per sdk_key.
 *  - Legacy maps `hls_pull_url_map` / `flv_pull_url` use the
 *    other key scheme FULL_HD1/HD1/SD2/SD1 for the SAME tiers.
 * Merging both schemes without canonicalising produced the
 * duplicate menu origin/hd/超清/sd/高清/ld/标清 (user screenshot
 * 2026-12-21); the English entries held FLV-only lines, which
 * black-screen in Media3 (HEVC-in-FLV), so only the Chinese
 * entries played. Canonicalise every key to its sdk_key tier,
 * label from the server options name (hardcoded map only as
 * fallback), HLS lines before FLV within a tier.
 */
object DouyinQualityLadder {
    /** Legacy map key -> sdk_key tier. */
    private fun canonical(key: String): String = when (key.trim().lowercase()) {
        "full_hd1", "origion", "origin" -> "origin"
        "hd1", "hd" -> "hd"
        "sd2", "sd" -> "sd"
        "sd1", "ld" -> "ld"
        else -> key.trim().lowercase()
    }

    /** Fallback labels only; server options name wins. */
    private val fallbackLabels = mapOf(
        "origin" to "原画", "uhd" to "蓝光", "hd" to "超清",
        "sd" to "高清", "ld" to "标清", "md" to "流畅",
    )

    fun candidates(streamUrl: JSONObject?): Set<String> {
        if (streamUrl == null) return emptySet()
        val array = streamUrl.optJSONArray("candidate_resolution") ?: return emptySet()
        return (0 until array.length()).map { canonical(array.optString(it)) }
            .filter { it.isNotEmpty() }.toSet()
    }

    fun sdkKeyAllowed(key: String, candidates: Set<String>): Boolean =
        candidates.isEmpty() || canonical(key) in candidates

    /** Label a stored/selected English key migrates to. */
    fun migrateLabel(label: String?): String? =
        label?.let { fallbackLabels[canonical(it)] ?: it }

    fun fromStreamUrl(streamUrl: JSONObject?): List<QualityOption> {
        if (streamUrl == null) return emptyList()
        val hls = streamUrl.optJSONObject("hls_pull_url_map")?.toStringPairs().orEmpty()
        val flv = streamUrl.optJSONObject("flv_pull_url")?.toStringPairs().orEmpty()
        val candidateSet = candidates(streamUrl)
        val resolutionNames = streamUrl.optJSONObject("resolution_name")
        val pullData = streamUrl.optJSONObject("live_core_sdk_data")
            ?.optJSONObject("pull_data")

        // Server tier descriptors: sdk_key -> (name, level).
        val serverNames = linkedMapOf<String, String>()
        val serverLevels = linkedMapOf<String, Int>()
        val serverResolutions = linkedMapOf<String, String>()
        val serverCodecs = linkedMapOf<String, String>()
        val options = pullData?.optJSONObject("options")
        val optionQualities = options?.optJSONArray("qualities")
        if (optionQualities != null) {
            for (i in 0 until optionQualities.length()) {
                val entry = optionQualities.optJSONObject(i) ?: continue
                val key = canonical(entry.optString("sdk_key"))
                if (key.isEmpty()) continue
                entry.optString("name").trim().takeIf { it.isNotEmpty() }
                    ?.let { serverNames.putIfAbsent(key, it) }
                serverLevels.putIfAbsent(key, entry.optInt("level", 0))
                entry.optString("resolution").trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { serverResolutions.putIfAbsent(key, it) }
                // Server codec field when the payload carries one
                // (codec / codec_name on the options tier); absent
                // today, so the verified-encode fallback below is
                // what normally fills the line metadata.
                listOf("codec", "codec_name", "video_codec")
                    .firstNotNullOfOrNull {
                        entry.optString(it).trim().takeIf { v -> v.isNotEmpty() }
                    }?.let { serverCodecs.putIfAbsent(key, it) }
            }
        }

        // tier -> url -> (codec, container format), HLS before FLV.
        // Container is the server field the url arrived under
        // (stream_data main/backup hls|flv keys, legacy Hls/Flv
        // arrays, hls_pull_url_map / flv_pull_url), not a URL guess.
        // Codec: the options tier's server codec field when present;
        // otherwise "hevc" -- Douyin's encode is HEVC in both
        // containers (verified 2026-12-15 probing 6 rooms: all
        // hevc+aac; the FLV lines black-screen in Media3, the HLS
        // lines hardware-decode). Marking it is what lets the
        // kernel policy force libmpv for FLV lines only.
        val tierUrls = linkedMapOf<String, LinkedHashMap<String, Pair<String, String>>>()
        fun add(tier: String, url: String, format: String) {
            val u = url.trim()
            if (tier.isEmpty() || !u.startsWith("http")) return
            if (tier == "ao") return // audio-only variant, not a quality
            tierUrls.getOrPut(tier) { linkedMapOf() }
                .putIfAbsent(u, (serverCodecs[tier] ?: "hevc") to format)
        }
        // Per-tier declared size: options resolution first (filled
        // above), stream_data main.sdk_params width/height or
        // resolution as fallback (pure_live geometry hint sources).
        val tierSizes = linkedMapOf<String, Pair<Int, Int>>()
        for ((tier, res) in serverResolutions) {
            com.muse.purelive.player.StreamGeometryPolicy
                .parseResolution(res)?.let { tierSizes.putIfAbsent(tier, it) }
        }
        // stream_data.data.<sdk_key>.main/backup {hls,flv}
        val streamDataText = pullData?.optString("stream_data")?.trim().orEmpty()
        if (streamDataText.startsWith("{")) {
            val data = runCatching {
                JSONObject(streamDataText).optJSONObject("data")
            }.getOrNull()
            if (data != null) {
                for (rawKey in data.keys()) {
                    val tier = canonical(rawKey)
                    val entry = data.optJSONObject(rawKey) ?: continue
                    val mainObj = entry.optJSONObject("main")
                    if (mainObj != null && tier !in tierSizes) {
                        val sdkText = mainObj.optString("sdk_params").trim()
                        val sdk = if (sdkText.startsWith("{"))
                            runCatching { JSONObject(sdkText) }.getOrNull()
                            else mainObj.optJSONObject("sdk_params")
                        val w = sdk?.optInt("width", 0) ?: 0
                        val h = sdk?.optInt("height", 0) ?: 0
                        val size = if (com.muse.purelive.player
                                .StreamGeometryPolicy.validatedHint(w, h))
                            w to h else com.muse.purelive.player
                                .StreamGeometryPolicy.parseResolution(
                                    sdk?.optString("resolution"))
                        size?.let { tierSizes.putIfAbsent(tier, it) }
                    }
                    for (line in listOf("main", "backup")) {
                        val lineObj = entry.optJSONObject(line) ?: continue
                        add(tier, lineObj.optString("hls"), "hls")
                    }
                    for (line in listOf("main", "backup")) {
                        val lineObj = entry.optJSONObject(line) ?: continue
                        add(tier, lineObj.optString("flv"), "flv")
                    }
                }
            }
        }
        // Legacy pull_data.Flv/Hls arrays (quality_name/url), if present.
        for (kind in listOf("Hls", "Flv")) {
            val list = pullData?.optJSONArray(kind) ?: continue
            for (i in 0 until list.length()) {
                val entry = list.optJSONObject(i) ?: continue
                add(canonical(entry.optString("quality_name")),
                    entry.optString("url"), kind.lowercase())
            }
        }
        // Legacy maps, HLS scheme first.
        for ((key, url) in hls) add(canonical(key), url, "hls")
        for ((key, url) in flv) add(canonical(key), url, "flv")

        val qualities = mutableListOf<Triple<String, Int, QualityOption>>()
        for ((tier, urls) in tierUrls) {
            if (candidateSet.isNotEmpty() && tier !in candidateSet &&
                tier !in serverNames) continue
            if (urls.isEmpty()) continue
            val label = serverNames[tier]
                ?: resolutionNames.optStringIgnoreCase(tier)
                ?: fallbackLabels[tier]
                // Unknown new tier: server resolution is a real
                // label; dropping the tier lost a playable rung.
                ?: serverResolutions[tier]
                ?: continue // unknown English key: never show raw
            // HLS lines first: FLV carries HEVC and black-screens
            // in Media3, keep it as last resort (the kernel policy
            // forces libmpv when an FLV line is the one started).
            val ordered = urls.entries.sortedBy {
                if (it.value.second == "hls") 0 else 1 }
            val level = serverLevels[tier] ?: 0
            qualities += Triple(tier, level, QualityOption(
                label,
                ordered.map { it.key },
                ordered.map { it.value.first },
                ordered.map { it.value.second },
                id = "tier:$tier",
                width = tierSizes[tier]?.first ?: 0,
                height = tierSizes[tier]?.second ?: 0,
            ))
        }
        val sorted = qualities.sortedWith(
            compareByDescending<Triple<String, Int, QualityOption>> {
                if (it.second > 0) it.second * 10 else rank(it.first)
            }.thenByDescending { rank(it.first) },
        )
        // Keep one entry per tier id, even when two tiers share
        // a label (uhd/origin both 蓝光): merging by label folded
        // the lower tier's lines into the higher tier as backup
        // lines and the tier itself vanished from the menu --
        // selecting it (or keeping it across a refresh) was
        // impossible. Selection is by effectiveId now.
        return sorted.map { it.third }
    }

    /** Every (key, url) pair, duplicates kept: the same tier
     *  spelled two ways in one map (FULL_HD1 + full_hd1, ORIGIN
     *  + origin) used to collapse in a lowercase-keyed map and
     *  one line was silently dropped before canonicalisation
     *  could merge them into the tier. */
    private fun JSONObject.toStringPairs(): List<Pair<String, String>> =
        keys().asSequence().map { it to optString(it) }.toList()

    private fun JSONObject?.optStringIgnoreCase(key: String): String? {
        val source = this ?: return null
        val match = source.keys().asSequence()
            .firstOrNull { canonical(it) == key } ?: return null
        return source.optString(match).ifEmpty { null }
    }

    /** Quality rank, higher is better. Case-insensitive. */
    fun rank(key: String): Int = when (key.trim().uppercase()) {
        // FULL_HD1 canonicalises to origin, so it ranks with
        // origin; ranking it with uhd sorted the same tier's
        // legacy spelling below its sdk_key spelling.
        "ORIGION", "ORIGIN", "FULL_HD1" -> 6
        "UHD" -> 5
        "HD1", "HD" -> 4
        "SD2", "SD" -> 3
        "SD1", "LD" -> 2
        "MD" -> 1
        else -> 0
    }
}
