package com.muse.purelive

import android.app.PictureInPictureParams
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.muse.purelive.danmaku.BilibiliDanmaku
import com.muse.purelive.danmaku.DanmakuMessage
import com.muse.purelive.player.LivePlayer
import com.muse.purelive.site.Bilibili
import com.muse.purelive.site.Douyin
import com.muse.purelive.site.Douyu
import com.muse.purelive.site.Huya
import com.muse.purelive.site.Kuaishou
import com.muse.purelive.site.QualityOption
import com.muse.purelive.player.PlaybackService
import com.muse.purelive.site.LangLive
import com.muse.purelive.site.LiveRoom
import com.muse.purelive.data.Favorites
import com.muse.purelive.data.SavedRoom
import com.muse.purelive.player.MpvEngine
import com.muse.purelive.player.MpvSurface
import com.muse.purelive.site.RoomList
import com.muse.purelive.site.RoomSummary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    var pipPlayer: LivePlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val autoPlayUrl = intent?.getStringExtra("auto_play_url")
        setContent { App(autoPlayUrl) }
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9)).build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (pipPlayer?.isPlaying == true) enterPip()
    }
}

@Composable
fun App(autoPlayUrl: String? = null) {
    val context = LocalContext.current
    val player = remember { LivePlayer(context) }
    val mpv = remember { MpvEngine(context) }
    val favoritesStore = remember { Favorites(context) }
    var useMpv by remember { mutableStateOf(false) }
    var engineNote by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(favoritesStore.favorites()) }
    var history by remember { mutableStateOf(favoritesStore.history()) }
    val danmaku = remember { BilibiliDanmaku() }
    var url by remember { mutableStateOf(autoPlayUrl ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var danmakuMessages by remember { mutableStateOf<List<DanmakuMessage>>(emptyList()) }
    var danmakuStatus by remember { mutableStateOf<String?>(null) }
    var danmakuOn by remember { mutableStateOf(true) }
    var qualities by remember { mutableStateOf<List<QualityOption>>(emptyList()) }
    var qualityHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedQuality by remember { mutableStateOf<String?>(null) }
    val activity = context as? MainActivity
    LaunchedEffect(player) {
        activity?.pipPlayer = player
        PlaybackService.playerRef = player.exoPlayer
        runCatching {
            context.startService(Intent(context, PlaybackService::class.java))
        }
    }
    fun onRoomQualities(room: LiveRoom) {
        qualities = room.qualities
        qualityHeaders = room.headers
        selectedQuality = room.qualities.firstOrNull()?.label
    }
    val scope = rememberCoroutineScope()
    fun startBilibiliDanmaku(room: LiveRoom) {
        danmakuMessages = emptyList()
        danmakuStatus = "弹幕连接中…"
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Bilibili.fetchDanmaku(room.roomId) } }
                .onSuccess { danmaku.start(it) }
                .onFailure { danmakuStatus = it.message ?: "弹幕连接失败" }
        }
    }
    LaunchedEffect(autoPlayUrl) {
        if (!autoPlayUrl.isNullOrBlank()) player.play(autoPlayUrl)
    }
    DisposableEffect(Unit) {
        player.onError = { error = it }
        player.onAllLinesFailed = { urls, headers ->
            if (mpv.available) {
                useMpv = true
                engineNote = "Media3 线路全失败，已切 libmpv 兜底内核"
                mpv.play(urls.first(), headers)
            } else {
                error = "播放失败（libmpv 不可用）"
            }
        }
        danmaku.onMessage = { msg -> danmakuMessages = (danmakuMessages + msg).takeLast(100) }
        danmaku.onStatus = { danmakuStatus = it }
        onDispose { danmaku.stop(); mpv.destroy(); player.release() }
    }
    fun playSiteRoom(site: String, roomId: String) {
        error = null
        scope.launch {
            val fetch: (String) -> LiveRoom = when (site) {
                "哔哩哔哩" -> Bilibili::fetchRoom
                "虎牙" -> Huya::fetchRoom
                "斗鱼" -> Douyu::fetchRoom
                "抖音" -> Douyin::fetchRoom
                "快手" -> Kuaishou::fetchRoom
                else -> LangLive::fetchRoom
            }
            runCatching { withContext(Dispatchers.IO) { fetch(roomId) } }
                .onSuccess { room ->
                    favoritesStore.recordHistory(
                        SavedRoom(room.site, room.roomId, room.nickname, "", 0))
                    history = favoritesStore.history()
                    if (room.streamUrls.isNotEmpty()) {
                        useMpv = false; mpv.stop(); engineNote = null
                        onRoomQualities(room)
                        player.playUrls(room.streamUrls, room.headers)
                        if (site == "哔哩哔哩") startBilibiliDanmaku(room)
                        else { danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList() }
                    } else {
                        error = if (room.isLive) "直播中，但暂未取到播放地址" else "未开播"
                    }
                }
                .onFailure { error = it.message ?: "解析失败" }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                if (useMpv) {
                    MpvSurface(mpv, Modifier.fillMaxSize())
                } else {
                    AndroidView(
                        factory = { ctx -> PlayerView(ctx).apply { this.player = player.exoPlayer } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (danmakuOn && danmakuMessages.isNotEmpty()) {
                    Column(
                        Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.35f)).padding(6.dp)
                    ) {
                        danmakuMessages.takeLast(8).forEach { msg ->
                            Text(
                                if (msg.user.isEmpty()) msg.text else "${msg.user}: ${msg.text}",
                                color = Color(0xFF000000 or msg.colorRgb.toLong()),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (danmakuStatus != null) {
                    TextButton(
                        onClick = { danmakuOn = !danmakuOn },
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) { Text(if (danmakuOn) "弹幕开" else "弹幕关", color = Color.White) }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (qualities.isNotEmpty()) {
                    qualities.forEach { q ->
                        FilterChip(
                            selected = selectedQuality == q.label,
                            onClick = {
                                selectedQuality = q.label
                                player.playUrls(q.urls, qualityHeaders)
                            },
                            label = { Text(q.label) },
                        )
                    }
                } else {
                    listOf("自动" to 0, "1080P" to 1080, "720P" to 720, "480P" to 480).forEach { (label, cap) ->
                        FilterChip(
                            selected = selectedQuality == label,
                            onClick = { selectedQuality = label; player.setQualityCap(cap) },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { activity?.enterPip() }) { Text("悬浮窗") }
            }
            danmakuStatus?.let {
                Text(it, color = Color.Gray, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                engineNote?.let {
                    Text(it, color = Color(0xFFFFCC80), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                RoomListSection(
                    onPlay = { summary -> playSiteRoom(summary.site, summary.roomId) },
                    isFavorite = { summary -> favorites.any { it.site == summary.site && it.roomId == summary.roomId } },
                    onToggleFavorite = { summary ->
                        favoritesStore.toggleFavorite(
                            SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0))
                        favorites = favoritesStore.favorites()
                    },
                )
                if (favorites.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text("我的收藏", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    favorites.forEach { saved ->
                        SavedRoomRow(saved, "★") { playSiteRoom(saved.site, saved.roomId) }
                    }
                }
                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("观看历史", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            favoritesStore.clearHistory(); history = emptyList()
                        }) { Text("清空") }
                    }
                    history.take(20).forEach { saved ->
                        SavedRoomRow(saved, "↺") { playSiteRoom(saved.site, saved.roomId) }
                    }
                }
                Spacer(Modifier.height(24.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("直播流地址 (FLV/HLS)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { error = null; player.play(url.trim()) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("播放") }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(24.dp))
                LangLiveSection(player) { danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList() }
                Spacer(Modifier.height(24.dp))
                BilibiliSection(player) { room -> onRoomQualities(room); startBilibiliDanmaku(room) }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "虎牙", "房间号或 huya.com 链接", Huya::fetchRoom) { room ->
                    onRoomQualities(room)
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "斗鱼", "房间号或 douyu.com 链接", Douyu::fetchRoom,
                    liveNoStreamNote = "直播中（斗鱼取流需请求签名，已跳过，暂不能播放）") { room ->
                    onRoomQualities(room)
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "抖音", "房间号或 live.douyin.com 链接", Douyin::fetchRoom,
                    liveNoStreamNote = "直播中（未取到播放地址，可能被风控）") { room ->
                    onRoomQualities(room)
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "快手", "快手ID或 live.kuaishou.com/u/ 链接", Kuaishou::fetchRoom,
                    liveNoStreamNote = "直播中（公开列表未收录，房间页取流需签名，已跳过）") { room ->
                    onRoomQualities(room)
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(16.dp))
                Text("PureLive Native 0.8.0 · Media3+libmpv双内核 · 房间列表/收藏/历史 · 哔哩哔哩+弹幕/虎牙/斗鱼/抖音/快手/浪Live", color = Color.Gray)
            }
        }
    }
}


@Composable
fun LangLiveSection(player: LivePlayer, onPlay: (LiveRoom) -> Unit = {}) {
    var roomInput by remember { mutableStateOf("") }
    var room by remember { mutableStateOf<LiveRoom?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("浪Live", color = Color.White, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = roomInput, onValueChange = { roomInput = it },
        label = { Text("房间号或 lang.live 链接") },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = {
            status = "解析中…"; room = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { LangLive.fetchRoom(roomInput) } }
                    .onSuccess { r ->
                        room = r
                        status = if (r.isLive) "直播中" else "未开播"
                        if (r.streamUrls.isNotEmpty()) { onPlay(r); player.playUrls(r.streamUrls, r.headers) }
                    }
                    .onFailure { status = it.message ?: "解析失败" }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("解析并播放") }
    status?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Color.LightGray) }
    room?.let { r ->
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(r.nickname, style = MaterialTheme.typography.titleMedium)
                Text("${r.site} · 房间 ${r.roomId} · ${if (r.isLive) "直播中" else "未开播"}",
                    color = Color.Gray)
            }
        }
    }
}


@Composable
fun BilibiliSection(player: LivePlayer, onLiveRoom: (LiveRoom) -> Unit = {}) {
    var roomInput by remember { mutableStateOf("") }
    var room by remember { mutableStateOf<LiveRoom?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("哔哩哔哩", color = Color.White, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = roomInput, onValueChange = { roomInput = it },
        label = { Text("房间号或 live.bilibili.com 链接") },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = {
            status = "解析中…"; room = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { Bilibili.fetchRoom(roomInput) } }
                    .onSuccess { r ->
                        room = r
                        status = if (r.isLive) "直播中" else "未开播"
                        if (r.streamUrls.isNotEmpty()) { player.playUrls(r.streamUrls, r.headers); onLiveRoom(r) }
                    }
                    .onFailure { status = it.message ?: "解析失败" }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("解析并播放") }
    status?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Color.LightGray) }
    room?.let { r ->
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(r.nickname, style = MaterialTheme.typography.titleMedium)
                Text("${r.site} · 房间 ${r.roomId} · ${if (r.isLive) "直播中" else "未开播"}",
                    color = Color.Gray)
            }
        }
    }
}


@Composable
fun SiteSection(
    player: LivePlayer, title: String, hint: String,
    fetch: (String) -> LiveRoom, liveNoStreamNote: String? = null,
    onPlay: (LiveRoom) -> Unit = {},
) {
    var roomInput by remember { mutableStateOf("") }
    var room by remember { mutableStateOf<LiveRoom?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = roomInput, onValueChange = { roomInput = it },
        label = { Text(hint) }, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = {
            status = "解析中…"; room = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { fetch(roomInput) } }
                    .onSuccess { r ->
                        room = r
                        status = when {
                            !r.isLive -> "未开播"
                            r.streamUrls.isNotEmpty() -> "直播中"
                            else -> liveNoStreamNote ?: "直播中"
                        }
                        if (r.streamUrls.isNotEmpty()) { onPlay(r); player.playUrls(r.streamUrls, r.headers) }
                    }
                    .onFailure { status = it.message ?: "解析失败" }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("解析并播放") }
    status?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Color.LightGray) }
    room?.let { r ->
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(r.nickname, style = MaterialTheme.typography.titleMedium)
                Text("${r.site} · 房间 ${r.roomId} · ${if (r.isLive) "直播中" else "未开播"}",
                    color = Color.Gray)
            }
        }
    }
}


@Composable
fun SavedRoomRow(saved: SavedRoom, icon: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick() }) {
        Column(Modifier.padding(12.dp)) {
            Text("$icon ${saved.nickname.ifEmpty { saved.roomId }}",
                style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text("${saved.site} · 房间 ${saved.roomId}" +
                if (saved.title.isNotEmpty()) " · ${saved.title}" else "",
                color = Color.Gray, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
fun RoomListSection(
    onPlay: (RoomSummary) -> Unit,
    isFavorite: (RoomSummary) -> Boolean,
    onToggleFavorite: (RoomSummary) -> Unit,
) {
    var site by remember { mutableStateOf(RoomList.sites.first()) }
    var rooms by remember { mutableStateOf<List<RoomSummary>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(1) }
    val scope = rememberCoroutineScope()
    fun load(targetSite: String, targetPage: Int, append: Boolean) {
        status = "加载中…"
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { RoomList.fetch(targetSite, targetPage) } }
                .onSuccess { list ->
                    rooms = if (append) (rooms + list).distinctBy { it.site + it.roomId } else list
                    page = targetPage
                    status = if (rooms.isEmpty()) "列表为空" else null
                }
                .onFailure { status = it.message ?: "列表加载失败" }
        }
    }
    LaunchedEffect(Unit) { load(site, 1, append = false) }
    Text("直播列表", color = Color.White, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(RoomList.sites) { s ->
            FilterChip(
                selected = site == s,
                onClick = { site = s; rooms = emptyList(); load(s, 1, append = false) },
                label = { Text(s) },
            )
        }
    }
    status?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Color.LightGray) }
    rooms.forEach { room ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onPlay(room) }) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(room.title.ifEmpty { room.nickname },
                        style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text("${room.nickname} · 房间 ${room.roomId} · ${formatViewers(room.viewers)}人气",
                        color = Color.Gray, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                TextButton(onClick = { onToggleFavorite(room) }) {
                    Text(if (isFavorite(room)) "★" else "☆")
                }
            }
        }
    }
    if (rooms.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { load(site, page + 1, append = true) },
            modifier = Modifier.fillMaxWidth()) { Text("加载更多") }
    }
}

fun formatViewers(v: Long): String = when {
    v >= 100_000_000 -> String.format("%.1f亿", v / 100_000_000.0)
    v >= 10_000 -> String.format("%.1f万", v / 10_000.0)
    else -> v.toString()
}
