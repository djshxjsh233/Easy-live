package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class TarsTest {
    @Test
    fun simpleListPayloadRoundTrips() {
        // Regression: readBytes skipped the size field head, truncating
        // huya push payloads to 1 byte so chat never decoded.
        val payload = ByteArray(300) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        Tars.writeInt(out, 0, 7)
        Tars.writeBytes(out, 1, payload)
        var type = -1; var got = ByteArray(0)
        Tars.Reader(out.toByteArray()).fields { tag, t, r ->
            when (tag) {
                0 -> type = r.readInt(t).toInt()
                1 -> got = r.readBytes(t)
                else -> r.skip(t)
            }
        }
        assertEquals(7, type)
        assertArrayEquals(payload, got)
    }

    @Test
    fun skipSimpleListLandsOnNextField() {
        val out = ByteArrayOutputStream()
        Tars.writeBytes(out, 0, ByteArray(300) { 1 })
        Tars.writeInt(out, 1, 1400)
        var uri = -1
        Tars.Reader(out.toByteArray()).fields { tag, t, r ->
            if (tag == 1) uri = r.readInt(t).toInt() else r.skip(t)
        }
        assertEquals(1400, uri)
    }
}
