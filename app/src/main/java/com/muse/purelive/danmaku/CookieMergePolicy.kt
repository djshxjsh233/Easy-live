package com.muse.purelive.danmaku

/** Merge Set-Cookie fragments into an existing Cookie header by name:
 *  same-name values replace, everything else is kept. Replacing the
 *  whole header with a partial set-cookie subset dropped ttwid and
 *  sent im/fetch back to empty-JSON bootstrap every round. */
object CookieMergePolicy {
    fun merge(existing: String, updates: List<String>): String {
        val byName = LinkedHashMap<String, String>()
        for (part in existing.split(';')) {
            val t = part.trim(); if (t.isEmpty()) continue
            byName[t.substringBefore('=').trim()] = t
        }
        for (u in updates) {
            val t = u.trim().substringBefore(';').trim(); if (t.isEmpty()) continue
            byName[t.substringBefore('=').trim()] = t
        }
        return byName.values.joinToString("; ")
    }
    fun hasTtwid(cookie: String): Boolean =
        cookie.split(';').any { it.trim().startsWith("ttwid=") && it.trim().length > 6 }
}
