package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class DouyinDanmakuTest {
    @Test
    fun `decodes gzip WebcastChatMessage envelope`() {
        // PushFrame(gzip) -> Response -> Message -> Common/User/ChatMessage.
        val frame = Base64.getDecoder().decode(
            "MgRnemlwQkwfiwgAcqQnawL/4zLlEgpPTUpOLC5xzkgs8U0tLk5MTxWS4WITeMku0ckmxMWRLMX2dEP/sxl9UmxP9i54unSvxCV+ANlCC9o3AAAA"
        )
        val messages = DouyinDanmaku().decodeForTest(frame, "777")

        assertEquals(1, messages.size)
        assertEquals(1001L, messages[0].id)
        assertEquals("小明", messages[0].user)
        assertEquals("你好", messages[0].text)
        assertEquals(0xFFFFFF, messages[0].colorRgb)
    }

    @Test
    fun `decodes im fetch response cursor and interval`() {
        // Response: 1=Message(WebcastChatMessage), 2=cursor,
        // 3=fetch_interval, 5=internal_ext (live-verified fields).
        fun varint(v: Long): ByteArray {
            var x = v; val out = mutableListOf<Byte>()
            do { var b = (x and 0x7f).toInt(); x = x ushr 7
                if (x != 0L) b = b or 0x80; out += b.toByte() } while (x != 0L)
            return out.toByteArray()
        }
        fun bytes(field: Int, raw: ByteArray) =
            varint(((field shl 3) or 2).toLong()) + varint(raw.size.toLong()) + raw
        fun str(field: Int, s: String) = bytes(field, s.toByteArray(Charsets.UTF_8))
        fun num(field: Int, v: Long) = varint((field shl 3).toLong()) + varint(v)
        // Field 9 as a protobuf group (wire 3..4): live payloads
        // carry group fields in some rooms; skipping must work.
        val group = varint(((9 shl 3) or 3).toLong()) + num(1, 5) +
            varint(((9 shl 3) or 4).toLong())
        val common = num(2, 1001) + num(3, 777) + group
        val user = num(1, 42) + str(3, "小明")
        val chat = bytes(1, common) + bytes(2, user) + str(3, "你好")
        val envelope = str(1, "WebcastChatMessage") + bytes(2, chat) + num(3, 1001)
        val response = bytes(1, envelope) + str(2, "cursor-1") +
            num(3, 2000) + str(5, "internal_src:dim")
        val result = DouyinDanmaku().decodeResponseForTest(response, "777")
        assertEquals(1, result.messages.size)
        assertEquals("你好", result.messages[0].text)
        assertEquals("cursor-1", result.cursor)
        assertEquals("internal_src:dim", result.internalExt)
        assertEquals(2000L, result.intervalMs)
    }

    @Test
    fun `one malformed envelope does not poison the batch`() {
        fun varint(v: Long): ByteArray {
            var x = v; val out = mutableListOf<Byte>()
            do { var b = (x and 0x7f).toInt(); x = x ushr 7
                if (x != 0L) b = b or 0x80; out += b.toByte() } while (x != 0L)
            return out.toByteArray()
        }
        fun bytes(field: Int, raw: ByteArray) =
            varint(((field shl 3) or 2).toLong()) + varint(raw.size.toLong()) + raw
        fun str(field: Int, s: String) = bytes(field, s.toByteArray(Charsets.UTF_8))
        fun num(field: Int, v: Long) = varint((field shl 3).toLong()) + varint(v)
        // Poison envelope: field 2 declares 50 bytes, carries 1.
        val poison = str(1, "WebcastChatMessage") +
            varint(((2 shl 3) or 2).toLong()) + varint(50) + byteArrayOf(1)
        val common = num(2, 1001) + num(3, 777)
        val user = num(1, 42) + str(3, "小明")
        val chat = bytes(1, common) + bytes(2, user) + str(3, "你好")
        val good = str(1, "WebcastChatMessage") + bytes(2, chat) + num(3, 1001)
        val response = bytes(1, poison) + bytes(1, good) + str(2, "cursor-2")
        val result = DouyinDanmaku().decodeResponseForTest(response, "777")
        assertEquals(1, result.messages.size)
        assertEquals("cursor-2", result.cursor)
    }

    @Test
    fun `drops chat from another room`() {
        val frame = Base64.getDecoder().decode(
            "MgRnemlwQkwfiwgAcqQnawL/4zLlEgpPTUpOLC5xzkgs8U0tLk5MTxWS4WITeMku0ckmxMWRLMX2dEP/sxl9UmxP9i54unSvxCV+ANlCC9o3AAAA"
        )
        assertEquals(0, DouyinDanmaku().decodeForTest(frame, "888").size)
    }

    @Test
    fun `fetch url and ua match official polling shape`() {
        // Regression 2026-12-21: truncated UA without
        // "(KHTML, like Gecko)" made im/fetch answer the empty
        // JSON on every poll (probe A/B verified); official SDK
        // polling also carries fetch_rule/last_rtt and
        // browser_name=Mozilla (navigator.appCodeName).
        assertTrue(DouyinDanmaku.UA.contains("(KHTML, like Gecko)"))
        val url = DouyinDanmaku().fetchUrlForTest(
            DouyinDanmakuArgs("123", "7721591855309310760", "7311111111111111111", "ttwid=x"))
        assertTrue(url.startsWith("https://live.douyin.com/webcast/im/fetch/?"))
        for (part in listOf(
            "resp_content_type=protobuf", "did_rule=3", "aid=6383",
            "endpoint=live_pc", "support_wrds=1", "identity=audience",
            "room_id=7721591855309310760", "need_persist_msg_count=15",
            "insert_task_id=", "live_reason=", "version_code=180800",
            "fetch_rule=1", "last_rtt=0", "browser_name=Mozilla",
        )) assertTrue(url.contains(part), part)
        // 1:1 field set vs official im SDK polling (props +
        // startProps + getQuery + common browser params,
        // douyin_live bundle 2026-12-21): no missing, no extra.
        val keys = url.substringAfter('?').split('&')
            .map { it.substringBefore('=') }
        assertEquals(
            setOf(
                "resp_content_type", "did_rule", "aid", "live_id",
                "app_name", "endpoint", "support_wrds",
                "user_unique_id", "device_platform",
                "cookie_enabled", "screen_width", "screen_height",
                "browser_language", "browser_platform",
                "browser_name", "browser_version", "browser_online",
                "tz_name", "identity", "room_id",
                "need_persist_msg_count", "insert_task_id",
                "live_reason", "version_code", "fetch_rule",
                "last_rtt", "cursor", "internal_ext",
            ),
            keys.toSet(),
        )
        assertEquals(28, keys.size)
    }
}
