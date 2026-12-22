package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class TarsTest {
    @Test fun roundTrip() {
        val out = ByteArrayOutputStream()
        Tars.writeInt(out, 0, 1400)
        Tars.writeString(out, 1, "你好弹幕")
        // Incoming SimpleList bytes as the server sends: head, element
        // head, size field (its own head + int), payload. (writeBytes
        // emits a different shape, but the join packet built with it
        // is verified working against the live server; do not change.)
        Tars.head(out, 2, 13); Tars.head(out, 0, 0); Tars.writeInt(out, 0, 3)
        out.write(byteArrayOf(1, 2, 3))
        var uri = -1L; var text = ""; var bytes = ByteArray(0)
        Tars.Reader(out.toByteArray()).fields { tag, t, r ->
            when (tag) {
                0 -> uri = r.readInt(t)
                1 -> text = r.readString(t)
                2 -> bytes = r.readBytes(t)
                else -> r.skip(t)
            }
        }
        assertEquals(1400L, uri)
        assertEquals("你好弹幕", text)
        assertArrayEquals(byteArrayOf(1, 2, 3), bytes)
    }

    @Test fun truncatedPacketDoesNotThrow() {
        // int32 head with only 1 payload byte, string claiming 200 bytes
        // with 2 present, bytes claiming a huge length.
        val r1 = Tars.Reader(byteArrayOf(0x02, 0x7F))
        assertEquals(0L, r1.readInt(2))
        val r2 = Tars.Reader(byteArrayOf(200.toByte(), 'a'.code.toByte(), 'b'.code.toByte()))
        assertEquals("ab", r2.readString(6))
        val out = ByteArrayOutputStream()
        Tars.head(out, 0, 0); Tars.head(out, 0, 2)
        out.write(byteArrayOf(0x7F, -1, -1, -1, 9))
        assertArrayEquals(byteArrayOf(9), Tars.Reader(out.toByteArray()).readBytes(13))
    }

    @Test fun negativeLengthsAreClamped() {
        val out = ByteArrayOutputStream()
        Tars.head(out, 0, 0); Tars.writeInt(out, 0, -5)
        out.write(byteArrayOf(1, 2))
        assertArrayEquals(ByteArray(0), Tars.Reader(out.toByteArray()).readBytes(13))
        // List skip with negative count must not throw.
        val list = ByteArrayOutputStream()
        Tars.head(list, 0, 9); Tars.writeInt(list, 0, -3)
        Tars.Reader(list.toByteArray()).skip(9)
    }

    @Test fun skipTruncatedString() {
        val r = Tars.Reader(byteArrayOf(50, 1, 2))
        r.skip(6)
        assertEquals(3, r.pos)
    }

    @Test fun skipMapConsumesSizeAndPairs() {
        // Map field (tag0,type8): size=2, then k/v pairs, then a
        // following int field that must still decode aligned.
        val out = ByteArrayOutputStream()
        Tars.head(out, 0, 8)
        Tars.writeInt(out, 0, 2)
        Tars.writeString(out, 0, "k1"); Tars.writeInt(out, 0, 11)
        Tars.writeString(out, 0, "k2"); Tars.writeString(out, 0, "v2")
        Tars.writeInt(out, 1, 1400)
        var uri = -1L
        Tars.Reader(out.toByteArray()).fields { tag, t, r ->
            when (tag) {
                1 -> uri = r.readInt(t)
                else -> r.skip(t)
            }
        }
        assertEquals(1400L, uri)
        // Huge claimed map size is bounded, no hang/throw.
        val big = ByteArrayOutputStream()
        Tars.head(big, 0, 8); Tars.writeInt(big, 0, 2_000_000_000L)
        Tars.Reader(big.toByteArray()).fields { _, t, r -> r.skip(t) }
    }
}
