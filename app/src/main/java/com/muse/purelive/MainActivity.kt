package com.muse.purelive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
            Column(Modifier.padding(16.dp)) {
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
                Spacer(Modifier.height(16.dp))
                Text("PureLive Native 0.1.0 · Media3 内核 · 站点解析接入中", color = Color.Gray)
            }
        }
    }
}
