package com.muse.purelive.ui

/**
 * POST_NOTIFICATIONS (Android 13+) was declared in the manifest but
 * never requested at runtime, so the media playback notification
 * silently never showed and, after swiping the task away (playback
 * keeps going by design), there was no notification left to stop it
 * from. Ask exactly once, when the user first opens a room; a denial
 * is respected (no nagging every room) and Settings offers the
 * system notification page as the way back. Automated smoke runs
 * never get the dialog over their screenshots.
 */
object NotificationPermissionPolicy {
    const val RUNTIME_PERMISSION_SDK = 33

    fun shouldRequest(
        sdkInt: Int,
        granted: Boolean,
        askedBefore: Boolean,
        autoTest: Boolean,
    ): Boolean =
        sdkInt >= RUNTIME_PERMISSION_SDK && !granted && !askedBefore && !autoTest

    /** Settings row text; below Android 13 no runtime grant exists. */
    fun statusLabel(sdkInt: Int, granted: Boolean): String = when {
        sdkInt < RUNTIME_PERMISSION_SDK -> "当前系统版本无需授权，后台播放通知默认显示。"
        granted -> "已开启，后台播放时可从通知栏暂停/停止。"
        else -> "未开启，后台播放时通知栏没有控制入口；点下方按钮去系统设置开启。"
    }
}
