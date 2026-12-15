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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.muse.purelive.player.LivePlayer
import com.muse.purelive.site.Bilibili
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
    var url by remember { mutableStateOf(autoPlayUrl ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(autoPlayUrl) {
        if (!autoPlayUrl.isNullOrBlank()) player.play(autoPlayUrl)
    }
    DisposableEffect(Unit) {
        player.onError = { error = it }
        onDispose { player.release() }
    }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player.exoPlayer } },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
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
                LangLiveSection(player)
                Spacer(Modifier.height(24.dp))
                BilibiliSection(player)
                Spacer(Modifier.height(16.dp))
                Text("PureLive Native 0.3.0 · Media3 内核 · 浪Live/哔哩哔哩 已接入", color = Color.Gray)
            }
        }
    }
}


@Composable
fun LangLiveSection(player: LivePlayer) {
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
                        if (r.streamUrls.isNotEmpty()) player.playUrls(r.streamUrls, r.headers)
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
fun BilibiliSection(player: LivePlayer) {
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
                        if (r.streamUrls.isNotEmpty()) player.playUrls(r.streamUrls, r.headers)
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
