package com.muse.purelive.danmaku

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import android.util.Log
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Douyu danmaku over the public STT WebSocket protocol
 * (wss://danmuproxy.douyu.com:8506), ported from pure_live.
 * No signing involved: loginreq + joingroup with gid -9999.
 */
class DouyuDanmaku {
    var onMessage: ((DanmakuMessage) -> Unit)? = null
    var onStatus: ((String) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var heartbeat: ScheduledFuture<*>? = null
    private var socket: WebSocket? = null
    @Volatile private var stopped = true
    private var nextId = 0L
    private var receivedCount = 0L
    private var roomId = ""
    @Volatile private var generation = 0
    @Volatile private var connectionId = 0
    private var reconnectAttempt = 0
    private var reconnectPending = false
    private var reconnectTask: ScheduledFuture<*>? = null
    private var stableResetTask: ScheduledFuture<*>? = null

    @Synchronized fun start(roomId: String) {
        stop()
        stopped = false
        this.roomId = roomId
        reconnectAttempt = 0
        onStatus?.invoke("斗鱼弹幕连接中…")
        connect(generation)
    }

    // Same lock as start/stop/scheduleReconnect: connect used to
    // check stopped/generation then assign socket outside the
    // lock, so a stop() landing between leaked a live socket
    // nobody closed (callbacks ignored it, the connection stayed).
    @Synchronized private fun connect(gen: Int) {
        if (stopped || gen != generation) return
        val connId = ++connectionId
        val roomId = this.roomId
        val req = Request.Builder().url("wss://danmuproxy.douyu.com:8506").build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (stopped || gen != generation || connId != connectionId) return
                // Backoff resets only after the connection proves
                // stable; resetting here made open->close flapping
                // reconnect every 2s forever.
                stableResetTask?.cancel(false)
                stableResetTask = scheduler.schedule({
                    // Same lock as scheduleReconnect/stop (see
                    // BilibiliDanmaku): cancel(false) cannot stop
                    // a running lambda clearing dead-conn backoff.
                    synchronized(this@DouyuDanmaku) {
                        if (!stopped && gen == generation && connId == connectionId)
                            reconnectAttempt = 0
                    }
                }, DanmakuReconnectPolicy.STABLE_RESET_MS, TimeUnit.MILLISECONDS)
                ws.send(serialize("type@=loginreq/roomid@=$roomId/"))
                ws.send(serialize("type@=joingroup/rid@=$roomId/gid@=-9999/"))
                Log.i("PureLiveNative", "danmaku_connected site=douyu room=$roomId")
                onStatus?.invoke("斗鱼弹幕已连接")
                heartbeat?.cancel(false)
                heartbeat = scheduler.scheduleWithFixedDelay({
                    if (!stopped && gen == generation) ws.send(serialize("type@=mrkl/"))
                }, 45, 45, TimeUnit.SECONDS)
            }
            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (!stopped && gen == generation && connId == connectionId)
                    // Isolate decode like the other engines: one
                    // malformed frame must not kill the socket
                    // thread and the whole danmaku session.
                    runCatching { decode(bytes.toByteArray(), gen, connId) }
                        .onFailure {
                            Log.w("PureLiveNative",
                                "douyu danmaku decode failed: ${it.message}")
                        }
            }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                scheduleReconnect(gen, connId)
            }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                // Peer-initiated close: answering completes the
                // handshake so onClosed (and its reconnect) fires
                // instead of hanging until the socket times out.
                ws.close(1000, null) // peer code may be 1001/1011, which OkHttp rejects
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                scheduleReconnect(gen, connId)
            }
        })
    }

    // onFailure, onClosed and the inactivity watchdog can race
    // here from different threads; unsynchronized, both passed the
    // reconnectPending check and scheduled two reconnects/sockets.
    @Synchronized private fun scheduleReconnect(gen: Int, connId: Int) {
        if (!DanmakuReconnectPolicy.shouldSchedule(
                stopped, gen == generation && connId == connectionId, reconnectPending)
        ) return
        heartbeat?.cancel(false); heartbeat = null
        // A pending stable-reset from the connection that just died
        // must not fire during backoff and clear the attempt count.
        stableResetTask?.cancel(false); stableResetTask = null
        reconnectPending = true
        val delay = DanmakuReconnectPolicy.backoffMs(reconnectAttempt)
        reconnectAttempt++
        Log.i("PureLiveNative", "danmaku reconnect site=douyu attempt=$reconnectAttempt delayMs=$delay")
        onStatus?.invoke("斗鱼弹幕重连中…")
        reconnectTask = scheduler.schedule({
            val go = synchronized(this) {
                reconnectPending = false
                !stopped && gen == generation
            }
            if (go) connect(gen)
        }, delay, TimeUnit.MILLISECONDS)
    }

    @Synchronized fun stop() {
        stopped = true
        generation++
        reconnectPending = false
        reconnectTask?.cancel(false); reconnectTask = null
        stableResetTask?.cancel(false); stableResetTask = null
        heartbeat?.cancel(false); heartbeat = null
        socket?.close(1000, null); socket = null
    }

    private fun serialize(body: String): ByteString {
        val payload = body.toByteArray(Charsets.UTF_8)
        val len = payload.size + 9
        val buf = ByteBuffer.allocate(len + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(len); buf.putInt(len)
        buf.putShort(689); buf.put(0); buf.put(0)
        buf.put(payload); buf.put(0)
        return buf.array().toByteString()
    }

    private fun decode(data: ByteArray, gen: Int, connId: Int) {
        var offset = 0
        while (offset + 12 <= data.size) {
            // Per-packet session check: a batch decoding across a
            // room switch must not emit into the new room.
            if (stopped || gen != generation || connId != connectionId) return
            val len = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val bodyLen = DouyuDanmakuPolicy
                .packetBodyLength(len, offset, data.size) ?: break
            val body = String(data, offset + 12, bodyLen, Charsets.UTF_8)
            offset = DouyuDanmakuPolicy.nextPacketOffset(offset, len)
            val fields = parseStt(body)
            if (fields["type"] == "chatmsg") {
                val text = fields["txt"].orEmpty()
                if (text.isEmpty()) continue
                val col = fields["col"]?.toIntOrNull() ?: 0
                receivedCount++
                if (DanmakuReconnectPolicy.shouldLogReceived(receivedCount))
                    Log.i("PureLiveNative",
                        "danmaku_received site=douyu count=$receivedCount")
                onMessage?.invoke(DanmakuMessage(
                    id = ++nextId, user = fields["nn"].orEmpty(), text = text,
                    colorRgb = colorOf(col),
                ))
            }
        }
    }

    private fun parseStt(body: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (part in body.split('/')) {
            val idx = part.indexOf("@=")
            if (idx <= 0) continue
            out[part.substring(0, idx)] = part.substring(idx + 2)
                .replace("@S", "/").replace("@A", "@")
        }
        return out
    }

    private fun colorOf(col: Int): Int = when (col) {
        1 -> 0xFF0000; 2 -> 0x1E87F0; 3 -> 0x7AC84B; 4 -> 0xFF7F00
        5 -> 0x9B39F4; 6 -> 0xFF69B4; else -> 0xFFFFFF
    }
}
