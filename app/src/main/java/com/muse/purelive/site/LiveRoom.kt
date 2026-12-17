package com.muse.purelive.site

data class QualityOption(val label: String, val urls: List<String>)

data class LiveRoom(
    val site: String,
    val roomId: String,
    val nickname: String,
    val isLive: Boolean,
    val streamUrl: String?,
    val headers: Map<String, String>,
    val streamUrls: List<String> = listOfNotNull(streamUrl),
    val qualities: List<QualityOption> = emptyList(),
    val danmakuId: String = "",
    val extra: Map<String, String> = emptyMap(),
)
