package com.muse.purelive.danmaku

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Pure cursor/dedupe decisions for kuaishou danmaku polling.
 * An empty-string cursor in one response reset incremental polling
 * and replayed the old feed; a dedupe digest of only
 * timestamp+userId+content dropped every later identical message
 * (e.g. another user's "666") when those fields were missing.
 */
object KuaishouDanmakuPolicy {
    /** Empty server cursor keeps the previous one. */
    fun mergeCursor(old: String, server: String): String =
        server.ifEmpty { old }

    /**
     * Dedupe key, or null when the feed carries nothing that can
     * tell two identical messages apart (no id, no time, no user):
     * showing a possible duplicate beats silently eating messages.
     */
    fun dedupeKey(
        rawId: String, timestamp: Long, userId: String,
        authorName: String, content: String,
    ): String? {
        val id = rawId.trim()
        // "0"/"00" is the missing-field placeholder, not a real id:
        // keying on it showed only the first such message per room.
        if (id.isNotEmpty() && id.any { it != '0' }) return id
        if (timestamp == 0L && userId.isEmpty() &&
            authorName.isEmpty()) return null
        val raw = "$timestamp\u0000$userId\u0000$authorName\u0000$content"
        val bytes = MessageDigest.getInstance("SHA-1")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Parse a feed response body. Some hosts return the whole
     * payload double-encoded: the body itself is a JSON string
     * literal ("{\"result\":1,...}"), so JSONObject(body) throws
     * "Value {...} of type String cannot be converted" and every
     * poll failed (seen in v0.9.74 smoke). Peel string layers
     * (bounded) until an object remains.
     */
    fun parseBody(body: String): JSONObject {
        var text = body.trim().trimStart('\uFEFF').trim()
        repeat(3) {
            if (!text.startsWith("\"")) return JSONObject(text)
            text = JSONArray("[$text]").getString(0).trim()
        }
        return JSONObject(text)
    }

    /** Some feed responses nest the actual payload as a JSON string in `data`. */
    fun payload(root: JSONObject): JSONObject {
        return when (val data = root.opt("data")) {
            is JSONObject -> data
            is String -> if (data.startsWith("{"))
                runCatching { JSONObject(data) }.getOrDefault(root) else root
            else -> root
        }
    }

    /** Server-suggested poll interval, clamped to a sane anonymous-feed range. */
    fun pollDelayMs(root: JSONObject): Long {
        val seconds = root.optDouble("pullCycleSeconds", 3.0)
        return (seconds * 1000.0).toLong().coerceIn(1_000L, 10_000L)
    }

    /** `liveStreamFeeds` may be a JSON array or an escaped JSON string. */
    fun feedsArray(root: JSONObject): JSONArray? {
        root.optJSONArray("liveStreamFeeds")?.let { return it }
        val encoded = root.optString("liveStreamFeeds").trim()
        if (!encoded.startsWith("[")) return null
        return runCatching { JSONArray(encoded) }.getOrNull()
    }
}
