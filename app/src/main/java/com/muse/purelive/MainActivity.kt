package com.muse.purelive

import android.os.Bundle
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
import com.muse.purelive.site.Zhanqi
import com.muse.purelive.site.Huya
import com.muse.purelive.site.LangLive
import com.muse.purelive.site.LiveRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val autoPlayUrl = intent?.getStringExtra("auto_play_url")
        setContent { App(autoPlayUrl) }
    }
}

@Composable
fun App(autoPlayUrl: String? = null) {
    val context = LocalContext.current
    val player = remember { LivePlayer(context) }
    val danmaku = remember { BilibiliDanmaku() }
    var url by remember { mutableStateOf(autoPlayUrl ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var danmakuMessages by remember { mutableStateOf<List<DanmakuMessage>>(emptyList()) }
    var danmakuStatus by remember { mutableStateOf<String?>(null) }
    var danmakuOn by remember { mutableStateOf(true) }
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
        danmaku.onMessage = { msg -> danmakuMessages = (danmakuMessages + msg).takeLast(100) }
        danmaku.onStatus = { danmakuStatus = it }
        onDispose { danmaku.stop(); player.release() }
    }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AndroidView(
                    factory = { ctx -> PlayerView(ctx).apply { this.player = player.exoPlayer } },
                    modifier = Modifier.fillMaxSize(),
                )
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
            danmakuStatus?.let {
                Text(it, color = Color.Gray, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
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
                BilibiliSection(player) { room -> startBilibiliDanmaku(room) }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "虎牙", "房间号或 huya.com 链接", Huya::fetchRoom) {
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "斗鱼", "房间号或 douyu.com 链接", Douyu::fetchRoom,
                    liveNoStreamNote = "直播中（斗鱼取流需请求签名，已跳过，暂不能播放）") {
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "战旗", "房间号或 zhanqi.tv 链接", Zhanqi::fetchRoom,
                    liveNoStreamNote = "直播中（战旗取流需请求签名，已跳过，暂不能播放）") {
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(24.dp))
                SiteSection(player, "抖音", "房间号或 live.douyin.com 链接", Douyin::fetchRoom,
                    liveNoStreamNote = "直播中（未取到播放地址，可能被风控）") {
                    danmaku.stop(); danmakuStatus = null; danmakuMessages = emptyList()
                }
                Spacer(Modifier.height(16.dp))
                Text("PureLive Native 0.6.0 · Media3 内核 · 浪Live/哔哩哔哩+弹幕/虎牙/斗鱼/战旗/抖音 已接入", color = Color.Gray)
            }
        }
    }
}


@Composable
fun LangLiveSection(player: LivePlayer, onPlay: () -> Unit = {}) {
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
                        if (r.streamUrls.isNotEmpty()) { onPlay(); player.playUrls(r.streamUrls, r.headers) }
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
    onPlay: () -> Unit = {},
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
                        if (r.streamUrls.isNotEmpty()) { onPlay(); player.playUrls(r.streamUrls, r.headers) }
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
