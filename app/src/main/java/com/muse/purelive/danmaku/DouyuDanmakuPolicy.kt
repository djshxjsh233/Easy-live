package com.muse.purelive.danmaku

/**
 * Pure packet framing for the douyu STT stream, JVM-testable.
 * Each packet: 4-byte little-endian length (counting everything
 * after itself), the same length again, 2-byte type, 2 reserved
 * bytes, body, NUL -- so the body is length-9 bytes starting at
 * offset+12 and the next packet sits at offset+4+length.
 */
object DouyuDanmakuPolicy {
    /**
     * Body length of the packet at [offset] in a [dataSize]-byte
     * frame, or null when the header is incomplete/corrupt and
     * decoding must stop. The length is server-controlled: a
     * huge value used to overflow `offset + 4 + len` negative,
     * pass the bounds check, and throw inside String(...) on the
     * socket thread. Compared in Long so it cannot wrap.
     */
    fun packetBodyLength(len: Int, offset: Int, dataSize: Int): Int? {
        if (offset < 0 || offset + 12 > dataSize) return null
        if (len <= 8) return null
        if (len.toLong() > dataSize.toLong() - offset - 4L) return null
        return len - 9
    }

    /** Offset of the next packet in a multi-packet frame. The
     *  decoder used 12+bodyLen, landing on the trailing NUL and
     *  discarding every packet after the first in the frame. */
    fun nextPacketOffset(offset: Int, len: Int): Int = offset + 4 + len
}
