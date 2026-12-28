package com.muse.purelive.site

/**
 * Douyu entry-quality cap (measured 2026-12-28): getH5PlayV1
 * multirates carry a dynamic `bit` (kbps) per tier -- origin is
 * 3088..12680k depending on the room, with 蓝光4M=4000 / 超清=2000 /
 * 高清=900 below it. Starting every room on an 8-12Mbps origin
 * tier made startup buffering and weak-network stalls worse, so
 * the entry pick caps at the highest tier at or under ~4.5Mbps
 * when such a tier is a real mid tier (>=1.5Mbps). Rooms whose
 * only sub-cap tier is the 900k floor keep the server default:
 * dropping a 7.8Mbps origin straight to 900k would trade a
 * startup gain for a visibly broken picture. Manual in-room
 * selection still reaches origin; the stored preference is
 * untouched (same contract as the douyin cap).
 */
object DouyuQualityPolicy {
    const val CAP_KBPS = 4_500
    const val MIN_CAP_TIER_KBPS = 1_500

    /** Index of the capped entry tier, or -1 for no cap. */
    fun cappedDefaultIndex(qualities: List<QualityOption>): Int {
        val top = qualities.firstOrNull() ?: return -1
        if (top.bitrateKbps in 1..CAP_KBPS) return -1
        val idx = qualities.indexOfFirst {
            it.bitrateKbps in MIN_CAP_TIER_KBPS..CAP_KBPS
        }
        return if (idx > 0) idx else -1
    }
}
