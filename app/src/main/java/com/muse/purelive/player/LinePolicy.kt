package com.muse.purelive.player

/**
 * Pure line-selection logic aligned with the original pure_live player
 * (multiview_page.dart / multiview_controller.dart), JVM unit-testable:
 * - the line selector entry only appears when there is more than one
 *   line (`if (state.lines.length > 1)` in the original control bar);
 * - switching quality keeps the current line index when the new
 *   quality has that many lines, otherwise falls back to the first
 *   line (original `setCellQuality` keep-line logic);
 * - switching line swaps the stream on the same player, same quality,
 *   without rebuilding the room or touching danmaku (original
 *   `setCellLine`).
 *
 * Automatic failover after a manual switch continues from the manual
 * line: same-line retry, then the next line, then a fresh pass from
 * the first line (ReconnectPolicy), so the manual choice is the new
 * starting point rather than being overridden back to line 1.
 */
object LinePolicy {
    /** Original: selector entry hidden unless there is a choice. */
    fun shouldShowSelector(lineCount: Int): Boolean = lineCount > 1

    fun isValid(index: Int, lineCount: Int): Boolean = index in 0 until lineCount

    /**
     * Line index to use after a quality switch / re-fetch: keep the
     * current index if the new list has it, else the first line.
     */
    fun keepIndex(currentIndex: Int, newLineCount: Int): Int =
        if (isValid(currentIndex, newLineCount)) currentIndex else 0

    /** Usable lines only: trimmed, blanks/duplicates dropped,
     *  order kept. Trimming before dedupe: the same line with
     *  stray whitespace (server padding) used to survive as a
     *  second "line" that failed identically, and the padded
     *  copy itself could fail to load. */
    fun cleanUrls(urls: List<String>): List<String> =
        urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Re-picking the current quality/line is normally a no-op, but
     * after a terminal error (or an idle/ended engine) it must
     * reload: the no-op left a dead button over a black screen with
     * no way to retry the same quality/line. An informational
     * banner ("刷新失败，继续播放当前线路") is not terminal:
     * re-picking must not restart a healthy stream over it.
     */
    fun shouldReloadOnReselect(
        terminalError: Boolean, idleOrEnded: Boolean,
    ): Boolean = terminalError || idleOrEnded

    /**
     * Stream type only when the URL path itself proves it; unknown
     * shapes stay unlabelled instead of guessing.
     */
    fun typeLabel(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> "HLS"
            path.endsWith(".flv") -> "FLV"
            else -> null
        }
    }

    /** Menu label, e.g. 线路2 · HLS (type omitted when unprovable). */
    fun label(index: Int, url: String): String =
        "线路${index + 1}" + (typeLabel(url)?.let { " · $it" } ?: "")

    /** Control-bar label for the line actually playing. */
    fun currentLabel(index: Int, lineCount: Int): String =
        if (lineCount <= 0) "线路" else "线路${keepIndex(index, lineCount) + 1}"

    /**
     * Rotate a line list so playback (libmpv playlist) starts at the
     * line that was current in Media3 instead of jumping back to
     * line 1 while the UI still shows the failed-over line.
     */
    fun rotate(urls: List<String>, startIndex: Int): List<String> {
        if (urls.isEmpty()) return urls
        val start = keepIndex(startIndex, urls.size)
        return urls.drop(start) + urls.take(start)
    }

    /** Map a position inside a rotated list back to the original index. */
    fun originalIndex(startIndex: Int, rotatedPosition: Int, lineCount: Int): Int =
        if (lineCount <= 0) 0 else (keepIndex(startIndex, lineCount) + rotatedPosition).mod(lineCount)
}
