package com.muse.purelive.player

/**
 * Pure command planning for the libmpv fallback playlist, JVM-testable.
 *
 * When Media3 exhausts every CDN line the fallback used to load only the
 * first line -- the one already proven dead or undecodable -- and sit on
 * it forever. Queueing every line as an mpv playlist lets mpv itself
 * advance to the next line when one errors out or ends (live drop),
 * mirroring the Media3 failover order.
 */
object MpvPlaylist {
    /** loadfile commands: first replaces the playlist, rest append. */
    fun loadCommands(urls: List<String>): List<Array<String>> {
        val clean = urls.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return emptyList()
        return clean.mapIndexed { index, url ->
            if (index == 0) arrayOf("loadfile", url)
            else arrayOf("loadfile", url, "append")
        }
    }

    /**
     * Pause intent for a play request still waiting for its surface.
     * Toggling pause before the surface attaches must rewrite the
     * pending request, or attach replays the original autoPlay and
     * overrules the user. Null when nothing is pending.
     */
    /**
     * Whether queueing a play request behind a not-yet-attached
     * surface must stop whatever mpv is currently playing. The
     * pending request only starts on attach; without stopping,
     * the previous room kept sounding over the new room's page
     * until the surface happened to re-attach.
     */
    fun shouldStopBeforePending(surfaceReady: Boolean): Boolean =
        !surfaceReady

    fun pendingAutoPlayAfterPauseToggle(
        hasPending: Boolean,
        paused: Boolean,
    ): Boolean? = if (hasPending) !paused else null
}
