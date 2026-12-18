package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NotificationPermissionPolicyTest {
    @Test
    fun `asks once on android 13 plus when not granted`() {
        assertTrue(NotificationPermissionPolicy.shouldRequest(33, granted = false, askedBefore = false, autoTest = false))
        assertTrue(NotificationPermissionPolicy.shouldRequest(37, granted = false, askedBefore = false, autoTest = false))
    }

    @Test
    fun `never asks below android 13 or when already granted`() {
        assertFalse(NotificationPermissionPolicy.shouldRequest(32, granted = false, askedBefore = false, autoTest = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(37, granted = true, askedBefore = false, autoTest = false))
    }

    @Test
    fun `denial is respected and smoke runs get no dialog`() {
        assertFalse(NotificationPermissionPolicy.shouldRequest(37, granted = false, askedBefore = true, autoTest = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(37, granted = false, askedBefore = false, autoTest = true))
    }

    @Test
    fun `status label matches sdk and grant`() {
        assertEquals(
            "当前系统版本无需授权，后台播放通知默认显示。",
            NotificationPermissionPolicy.statusLabel(32, granted = false),
        )
        assertEquals(
            "已开启，后台播放时可从通知栏暂停/停止。",
            NotificationPermissionPolicy.statusLabel(37, granted = true),
        )
        assertEquals(
            "未开启，后台播放时通知栏没有控制入口；点下方按钮去系统设置开启。",
            NotificationPermissionPolicy.statusLabel(37, granted = false),
        )
    }
}
