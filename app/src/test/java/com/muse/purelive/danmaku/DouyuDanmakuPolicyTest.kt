package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DouyuDanmakuPolicyTest {
    @Test fun validPacketBodyLength() {
        // len counts everything after itself: body = len - 9,
        // frame needs offset + 4 + len bytes.
        assertEquals(3, DouyuDanmakuPolicy.packetBodyLength(12, 0, 16))
        assertEquals(0, DouyuDanmakuPolicy.packetBodyLength(9, 0, 13))
        assertEquals(3, DouyuDanmakuPolicy.packetBodyLength(12, 16, 32))
    }

    @Test fun hugeLengthCannotOverflowBoundsCheck() {
        // offset + 4 + Int.MAX_VALUE wrapped negative and passed
        // the old check, then threw inside String(...).
        assertNull(DouyuDanmakuPolicy.packetBodyLength(
            Int.MAX_VALUE, 0, 64))
        assertNull(DouyuDanmakuPolicy.packetBodyLength(
            Int.MAX_VALUE, 32, 64))
        assertNull(DouyuDanmakuPolicy.packetBodyLength(-1, 0, 64))
        assertNull(DouyuDanmakuPolicy.packetBodyLength(8, 0, 64))
    }

    @Test fun truncatedPacketStopsDecoding() {
        assertNull(DouyuDanmakuPolicy.packetBodyLength(100, 0, 64))
        assertNull(DouyuDanmakuPolicy.packetBodyLength(12, 8, 16))
        assertNull(DouyuDanmakuPolicy.packetBodyLength(12, 0, 11))
    }

    @Test fun nextPacketOffsetSkipsTrailingNul() {
        // Two packets back to back: len=12 (body 3) occupies
        // 4+12=16 bytes; the next header starts at 16, not 15
        // (12+bodyLen landed on the NUL and dropped packet two).
        assertEquals(16, DouyuDanmakuPolicy.nextPacketOffset(0, 12))
        assertEquals(32, DouyuDanmakuPolicy.nextPacketOffset(16, 12))
    }
}
