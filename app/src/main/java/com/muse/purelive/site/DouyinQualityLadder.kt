package com.muse.purelive.site

import org.json.JSONObject

/**
 * Douyin candidate-gated quality ladder kept separate so room fetching can
 * use the live `stream_url` payload without depending on the list model.
 */
object DouyinQualityLadder {
    private val ladder = listOf(
        "FULL_HD1" to "原画", "HD1" to "超清", "SD2" to "高清", "SD1" to "标清",
    )

    fun candidates(streamUrl: JSONObject?): Set<String> {
        if (streamUrl == null) return emptySet()
        val array = streamUrl.optJSONArray("candidate_resolution") ?: return emptySet()
        return (0 until array.length()).map { array.optString(it).trim().lowercase() }
            .filter { it.isNotEmpty() }.toSet()
    }

    fun sdkKeyAllowed(key: String, candidates: Set<String>): Boolean =
        candidates.isEmpty() || key.trim().lowercase() in candidates

    fun fromStreamUrl(streamUrl: JSONObject?): List<QualityOption> {
        if (streamUrl == null) return emptyList()
        val hls = streamUrl.optJSONObject("hls_pull_url_map")?.toStringMap().orEmpty()
        val flv = streamUrl.optJSONObject("flv_pull_url")?.toStringMap().orEmpty()

        val candidateSet = streamUrl.optJSONArray("candidate_resolution")?.let { arr ->
            (0 until arr.length())
                .map { arr.optString(it).trim().lowercase() }
                .filter { it.isNotEmpty() }.toSet()
        } ?: emptySet()
        val resolutionNames = streamUrl.optJSONObject("resolution_name")

        val pullUrls = linkedMapOf<String, MutableList<String>>()
        val pullLabels = linkedMapOf<String, String>()
        val pullData = streamUrl.optJSONObject("live_core_sdk_data")?.optJSONObject("pull_data")
        for (kind in listOf("Flv", "Hls")) {
            val list = pullData?.optJSONArray(kind) ?: continue
            for (i in 0 until list.length()) {
                val entry = list.optJSONObject(i) ?: continue
                val key = entry.optString("quality_name").trim().lowercase()
                val url = entry.optString("url").trim()
                if (key.isEmpty() || !url.startsWith("http")) continue
                pullUrls.getOrPut(key) { mutableListOf() } += url
                pullLabels.putIfAbsent(key, entry.optString("quality_name").trim())
            }
        }

        val sdkKeys = (hls.keys + flv.keys).map { it.trim().lowercase() }.toSet()
        val keys = (hls.keys + flv.keys + pullUrls.keys).map { it.trim().lowercase() }.toSet()

        val qualities = mutableListOf<Pair<String, QualityOption>>()
        for (key in keys) {
            if (candidateSet.isNotEmpty() && key in sdkKeys && key !in candidateSet) continue
            val urls = linkedSetOf<String>()
            hls[key]?.let { if (it.startsWith("http")) urls += it }
            flv[key]?.let { if (it.startsWith("http")) urls += it }
            pullUrls[key]?.forEach { u -> if (u.startsWith("http")) urls += u }
            if (urls.isEmpty()) continue

            val label = resolutionNames.optStringIgnoreCase(key)
                ?: ladderLabel(key)
                ?: pullLabels[key]
                ?: key
            qualities += key to QualityOption(label, urls.toList())
        }
        return qualities.sortedWith(
            compareByDescending<Pair<String, QualityOption>> { rank(it.first) }
                .thenBy { it.second.label },
        ).map { it.second }
    }

    private fun JSONObject.toStringMap(): Map<String, String> =
        keys().asSequence().associate { it.lowercase() to optString(it) }

    private fun JSONObject?.optStringIgnoreCase(key: String): String? {
        val source = this ?: return null
        val match = source.keys().asSequence().firstOrNull { it.equals(key, ignoreCase = true) } ?: return null
        return source.optString(match).ifEmpty { null }
    }

    private fun ladderLabel(key: String): String? =
        ladder.firstOrNull { it.first.equals(key, ignoreCase = true) }?.second

    /** Quality rank, higher is better; shared with the list ladder
     *  so ORIGIN does not sink below SD1 there. Case-insensitive. */
    fun rank(key: String): Int = when (key.trim().uppercase()) {
        "ORIGION", "ORIGIN" -> 6
        "FULL_HD1", "UHD" -> 5
        "HD1", "HD" -> 4
        "SD2", "SD" -> 3
        "SD1", "LD" -> 2
        "MD" -> 1
        else -> 0
    }
}
