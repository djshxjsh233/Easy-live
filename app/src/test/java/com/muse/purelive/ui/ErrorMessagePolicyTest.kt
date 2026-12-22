package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorMessagePolicyTest {
    @Test fun `network exceptions become actionable Chinese`() {
        assertTrue(ErrorMessagePolicy.userMessage(
            UnknownHostException("api.live.bilibili.com"), "失败")
            .contains("网络"))
        assertTrue(ErrorMessagePolicy.userMessage(
            SocketTimeoutException("timeout"), "失败").contains("超时"))
    }

    @Test fun `http codes are classified`() {
        assertTrue(ErrorMessagePolicy.userMessage(
            IllegalStateException("请求失败 HTTP 403"), "失败")
            .contains("风控"))
        assertTrue(ErrorMessagePolicy.userMessage(
            IllegalStateException("API HTTP 500"), "失败")
            .contains("服务器"))
        assertTrue(ErrorMessagePolicy.userMessage(
            IllegalStateException("请求失败 HTTP 404"), "失败")
            .contains("不存在"))
    }

    @Test fun `machine code form is translated, chinese passes through`() {
        assertTrue(ErrorMessagePolicy.userMessage(
            IllegalStateException("API status_code=8"), "失败")
            .contains("code=8"))
        assertEquals("未开播", ErrorMessagePolicy.userMessage(
            IllegalStateException("未开播"), "失败"))
        assertEquals("房间不存在", ErrorMessagePolicy.userMessage(
            IllegalStateException("房间不存在"), "失败"))
    }

    @Test fun `raw english and null fall back`() {
        assertTrue(ErrorMessagePolicy.userMessage(
            IllegalStateException(
                "Value {\"a\":1} of type java.lang.String " +
                    "cannot be converted to JSONObject"),
            "解析失败").contains("数据异常"))
        assertEquals("解析失败", ErrorMessagePolicy.userMessage(
            RuntimeException("something exploded"), "解析失败"))
        assertEquals("解析失败", ErrorMessagePolicy.userMessage(
            null, "解析失败"))
    }

    @Test fun `connect refused is not timeout, future timeout is`() {
        assertTrue(ErrorMessagePolicy.userMessage(
            java.net.ConnectException("refused"), "失败").contains("拒绝"))
        assertTrue(ErrorMessagePolicy.userMessage(
            java.util.concurrent.TimeoutException(), "失败").contains("超时"))
        assertTrue(ErrorMessagePolicy.userMessage(
            java.io.InterruptedIOException(), "失败").contains("超时"))
    }
}
