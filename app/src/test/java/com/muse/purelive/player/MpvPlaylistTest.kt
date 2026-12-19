package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MpvPlaylistTest {
    @Test
    fun `first line replaces playlist and the rest append in order`() {
        val cmds = MpvPlaylist.loadCommands(listOf("a", "b", "c"))
        assertEquals(3, cmds.size)
        assertEquals(listOf("loadfile", "a"), cmds[0].toList())
        assertEquals(listOf("loadfile", "b", "append"), cmds[1].toList())
        assertEquals(listOf("loadfile", "c", "append"), cmds[2].toList())
    }

    @Test
    fun `blank and duplicate lines are dropped`() {
        val cmds = MpvPlaylist.loadCommands(listOf("", "a", "a", "  ", "b"))
        assertEquals(2, cmds.size)
        assertEquals("a", cmds[0][1])
        assertEquals("b", cmds[1][1])
    }

    @Test
    fun `no usable lines means no commands`() {
        assertTrue(MpvPlaylist.loadCommands(emptyList()).isEmpty())
        assertTrue(MpvPlaylist.loadCommands(listOf("", " ")).isEmpty())
    }

    @Test
    fun `pause toggle before surface attach rewrites pending autoplay`() {
        assertEquals(false,
            MpvPlaylist.pendingAutoPlayAfterPauseToggle(hasPending = true, paused = true))
        assertEquals(true,
            MpvPlaylist.pendingAutoPlayAfterPauseToggle(hasPending = true, paused = false))
        assertEquals(null,
            MpvPlaylist.pendingAutoPlayAfterPauseToggle(hasPending = false, paused = true))
    }

    @Test
    fun `pending play behind unattached surface stops previous room`() {
        assertTrue(MpvPlaylist.shouldStopBeforePending(surfaceReady = false))
        assertFalse(MpvPlaylist.shouldStopBeforePending(surfaceReady = true))
    }

    @Test
    fun `cleaned start index maps through blanks and duplicates`() {
        val urls = listOf("", "a", " ", "b", "a", "c")
        assertEquals(listOf("a", "b", "c"), MpvPlaylist.cleanUrls(urls))
        assertEquals(0, MpvPlaylist.cleanedStartIndex(urls, 0)) // blank -> first
        assertEquals(0, MpvPlaylist.cleanedStartIndex(urls, 1))
        assertEquals(1, MpvPlaylist.cleanedStartIndex(urls, 3))
        assertEquals(0, MpvPlaylist.cleanedStartIndex(urls, 4)) // dup of a
        assertEquals(2, MpvPlaylist.cleanedStartIndex(urls, 5))
        assertEquals(0, MpvPlaylist.cleanedStartIndex(listOf("", " "), 1))
    }
}
