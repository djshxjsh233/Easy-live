package com.muse.purelive.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsNavPolicyTest {
    @Test fun entryListCoversEveryPreRefactorBlock() {
        // Pre-refactor single page blocks: 外观 / 播放器内核 /
        // 首选清晰度+移动网络清晰度 / 弹幕屏蔽词 / 弹幕设置 /
        // 后台播放通知 / 关于, plus 画面比例 (v0.10.1)
        // = 8 entries, none dropped, no dupes.
        assertEquals(8, SettingsNavPolicy.entries.size)
        assertEquals(SettingsNavPolicy.entries.size,
            SettingsNavPolicy.entries.toSet().size)
        assertEquals(
            listOf("外观", "播放器内核", "画面比例", "清晰度设置", "弹幕设置",
                "弹幕屏蔽词", "后台播放通知", "关于"),
            SettingsNavPolicy.entries.map { it.title })
    }

    @Test fun backFromSectionReturnsToEntryList() {
        for (section in SettingsNavPolicy.entries) {
            assertNull(SettingsNavPolicy.back(section))
            assertTrue(SettingsNavPolicy.consumesBack(section))
        }
    }

    @Test fun backFromEntryListLeavesSettings() {
        assertNull(SettingsNavPolicy.back(null))
        assertFalse(SettingsNavPolicy.consumesBack(null))
    }

    @Test fun backActionDistinguishesListAndExit() {
        assertEquals(SettingsNavPolicy.BackAction.EXIT_SETTINGS,
            SettingsNavPolicy.backAction(null))
        assertEquals(SettingsNavPolicy.BackAction.TO_LIST,
            SettingsNavPolicy.backAction(SettingsSection.ABOUT))
    }

    @Test fun exitReturnsToEntryTab() {
        assertEquals(0, SettingsNavPolicy.exitTarget(0))
        assertEquals(1, SettingsNavPolicy.exitTarget(1))
        assertEquals(2, SettingsNavPolicy.exitTarget(2))
        assertEquals(1, SettingsNavPolicy.exitTarget(3))
        assertEquals(1, SettingsNavPolicy.exitTarget(-1))
    }
}
