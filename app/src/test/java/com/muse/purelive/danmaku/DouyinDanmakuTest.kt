package com.muse.purelive.danmaku

import org.junit.jupiter.api.Assertions.assertEquals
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
    fun `drops chat from another room`() {
        val frame = Base64.getDecoder().decode(
            "MgRnemlwQkwfiwgAcqQnawL/4zLlEgpPTUpOLC5xzkgs8U0tLk5MTxWS4WITeMku0ckmxMWRLMX2dEP/sxl9UmxP9i54unSvxCV+ANlCC9o3AAAA"
        )
        assertEquals(0, DouyinDanmaku().decodeForTest(frame, "888").size)
    }
}
