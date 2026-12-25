package com.muse.purelive.player

/**
 * Picture ratio modes, aligned with the original pure_live
 * (app_consts videoFitType + zh labels, tap-to-cycle in the player
 * panel): 默认比例 / 居中裁剪 / 填充屏幕 / 适应高度 / 适应宽度 /
 * 等比缩小. The original maps cover->RESIZE_MODE_ZOOM and
 * fill->RESIZE_MODE_FILL on Media3 and contain for the rest; here
 * every mode is encoded in the surface rectangle itself so both
 * kernels (Media3 FIT inside the rect, libmpv keepaspect inside
 * the rect) render it identically, and only 填充屏幕 additionally
 * stretches inside the rect (Media3 RESIZE_MODE_FILL / mpv
 * keepaspect=no). Overflow rects are centred and clipped by the
 * player box. Default stays 默认比例: whole picture, original
 * aspect, portrait full width -- the confirmed v0.10.0 behaviour.
 */
enum class VideoFitMode {
    CONTAIN, COVER, FILL, FIT_HEIGHT, FIT_WIDTH, SCALE_DOWN
}

object VideoFitPolicy {
    fun parse(raw: String?): VideoFitMode =
        VideoFitMode.entries.firstOrNull { it.name == raw }
            ?: VideoFitMode.CONTAIN

    fun label(mode: VideoFitMode): String = when (mode) {
        VideoFitMode.CONTAIN -> "默认比例"
        VideoFitMode.COVER -> "居中裁剪"
        VideoFitMode.FILL -> "填充屏幕"
        VideoFitMode.FIT_HEIGHT -> "适应高度"
        VideoFitMode.FIT_WIDTH -> "适应宽度"
        VideoFitMode.SCALE_DOWN -> "等比缩小"
    }

    fun description(mode: VideoFitMode): String = when (mode) {
        VideoFitMode.CONTAIN -> "原始比例完整显示，不裁剪不拉伸"
        VideoFitMode.COVER -> "等比放大填满画面，超出部分居中裁掉"
        VideoFitMode.FILL -> "拉伸填满画面，比例会变形"
        VideoFitMode.FIT_HEIGHT -> "高度贴满，宽度按原始比例（可能裁边或留边）"
        VideoFitMode.FIT_WIDTH -> "宽度贴满，高度按原始比例（可能裁边或留边）"
        VideoFitMode.SCALE_DOWN -> "等比缩小显示，不放大到超过原始尺寸"
    }

    /** Tap-to-cycle order, same as the original panel button. */
    fun next(mode: VideoFitMode): VideoFitMode =
        VideoFitMode.entries[(mode.ordinal + 1) % VideoFitMode.entries.size]

    /** Only 填充屏幕 deforms the picture inside its rectangle. */
    fun stretches(mode: VideoFitMode): Boolean =
        mode == VideoFitMode.FILL

    /**
     * Surface size (dp) for [mode] inside a boxW x boxH box showing
     * a stream of [ratio] (w/h). [intrinsicWidthDp] caps 等比缩小
     * at the stream's own size; unknown (<=0) falls back to contain
     * scaled by [SCALE_DOWN_FACTOR] so the mode still visibly
     * differs instead of silently equalling 默认比例.
     */
    const val SCALE_DOWN_FACTOR = 0.75f

    fun surfaceSize(
        mode: VideoFitMode, boxWidth: Float, boxHeight: Float,
        ratio: Float, intrinsicWidthDp: Float = 0f,
    ): Pair<Float, Float> {
        val r = if (ratio.isFinite() && ratio > 0f) ratio else 16f / 9f
        val bw = if (boxWidth.isFinite() && boxWidth > 0f) boxWidth else 1f
        val bh = if (boxHeight.isFinite() && boxHeight > 0f) boxHeight else 1f
        return when (mode) {
            VideoFitMode.CONTAIN -> AspectFitPolicy.fitSize(bw, bh, r)
            VideoFitMode.COVER -> {
                val w = maxOf(bw, bh * r)
                w to w / r
            }
            VideoFitMode.FILL -> bw to bh
            VideoFitMode.FIT_HEIGHT -> (bh * r) to bh
            VideoFitMode.FIT_WIDTH -> bw to (bw / r)
            VideoFitMode.SCALE_DOWN -> {
                val (w, h) = AspectFitPolicy.fitSize(bw, bh, r)
                val cap = if (intrinsicWidthDp.isFinite() &&
                    intrinsicWidthDp > 0f) intrinsicWidthDp
                    else w * SCALE_DOWN_FACTOR
                val capped = minOf(w, cap)
                capped to capped / r
            }
        }
    }
}
