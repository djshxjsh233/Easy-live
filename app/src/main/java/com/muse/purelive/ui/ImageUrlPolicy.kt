package com.muse.purelive.ui

/**
 * Cover/avatar/category image URL normalization, one place for
 * every AsyncImage model. Several sites hand back
 * protocol-relative URLs ("//i0.hdslb.com/..."): only the
 * bilibili native search rewrote those, every other list /
 * category / summary path passed them straight to Coil, which
 * cannot load a scheme-less URL and drew the grey placeholder.
 * Blank becomes null so callers keep their isNullOrBlank
 * placeholder branch; an explicit http:// URL is left alone
 * (cleartext is allowed and some CDNs are http-only).
 */
object ImageUrlPolicy {
    fun normalize(url: String?): String? {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return null
        return if (u.startsWith("//")) "https:$u" else u
    }
}
