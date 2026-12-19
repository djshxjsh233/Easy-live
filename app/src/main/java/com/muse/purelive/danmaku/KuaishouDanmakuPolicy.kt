package com.muse.purelive.danmaku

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
        if (id.isNotEmpty()) return id
        if (timestamp == 0L && userId.isEmpty() &&
            authorName.isEmpty()) return null
        val raw = "$timestamp\u0000$userId\u0000$authorName\u0000$content"
        val bytes = MessageDigest.getInstance("SHA-1")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
