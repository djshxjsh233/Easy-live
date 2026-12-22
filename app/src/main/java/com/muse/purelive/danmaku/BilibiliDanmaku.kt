package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.InflaterInputStream

data class DanmakuArgs(
    val roomId: Long,
    val token: String,
    val buvid: String,
    val serverUrls: List<String>,
    val cookie: String,
)

data class DanmakuMessage(
    val id: Long,
    val user: String,
    val text: String,
    val colorRgb: Int,
    val superChat: Boolean = false,
)

/**
 * Bilibili live danmaku over the public comet WebSocket, ported from
 * pure_live's Dart implementation. Credentials come from the unsigned
 * getConf endpoint (see Bilibili.fetchDanmaku); no WBI signing is replicated.
 * protover 2 (zlib) is used so no Brotli dependency is needed.
 */
class BilibiliDanmaku {
    var onMessage: ((DanmakuMessage) -> Unit)? = null
    var onStatus: ((String) -> Unit)? = null
    /**
     * Auth rejected: the current token will be rejected forever,
     * so the engine does NOT reconnect with it; the caller
     * re-fetches credentials and calls start() with fresh args
     * (bounded by DanmakuReconnectPolicy.MAX_AUTH_REFRESH). Null
     * keeps the old same-token reconnect as a fallback.
     */
    var onAuthRejected: (() -> Unit)? = null
    /** Connection stayed up past the stable window: the caller
     *  resets its credential-refresh counter. */
    var onAuthStable: (() -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // Protocol ping so a half-open socket (network switch, NAT
        // timeout) fails and reconnects instead of looking connected
        // while no danmaku ever arrives again.
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var heartbeat: ScheduledFuture<*>? = null
    private var socket: WebSocket? = null
    private var args: DanmakuArgs? = null
    @Volatile private var stopped = true
    private var hostIndex = 0
    private var nextId = 0L
    // Session/connection guards: callbacks from a previous room or a
    // replaced socket must never schedule a reconnect over the new one.
    @Volatile private var generation = 0
    @Volatile private var connectionId = 0
    private var stableResetTask: ScheduledFuture<*>? = null
    private var reconnectAttempt = 0
    private var reconnectPending = false
    private var reconnectTask: ScheduledFuture<*>? = null
    // Auth rejected and waiting for fresh credentials: the socket
    // close that follows must not schedule a same-token reconnect
    // racing the credential re-fetch.
    @Volatile private var authRefreshPending = false

    @Synchronized fun start(args: DanmakuArgs) {
        stop()
        this.args = args
        stopped = false
        authRefreshPending = false
        hostIndex = 0
        reconnectAttempt = 0
        connect(generation)
    }

    @Synchronized fun stop() {
        stopped = true
        generation++
        authRefreshPending = false
        reconnectPending = false
        reconnectTask?.cancel(false); reconnectTask = null
        stableResetTask?.cancel(false); stableResetTask = null
        heartbeat?.cancel(false); heartbeat = null
        socket?.close(1000, null); socket = null
    }

    private fun alive(gen: Int, connId: Int): Boolean =
        !stopped && gen == generation && connId == connectionId

    // Same lock as start/stop/scheduleReconnect: connect used to
    // check stopped/generation then assign socket outside the
    // lock, so a stop() landing between leaked a live socket
    // nobody closed (callbacks ignored it, the connection stayed).
    @Synchronized private fun connect(gen: Int) {
        // A malformed server URL throws in Request.Builder.url();
        // uncaught on first connect it crashed, on reconnect the
        // scheduler Future swallowed it and the chain died silently.
        runCatching { connectInternal(gen) }.onFailure {
            Log.w(TAG, "danmaku connect failed: ${it.message}")
            scheduleReconnect(gen, connectionId)
        }
    }

    private fun connectInternal(gen: Int) {
        val a = args ?: return
        if (stopped || gen != generation) return
        val connId = ++connectionId
        val url = a.serverUrls.getOrNull(hostIndex) ?: a.serverUrls.firstOrNull() ?: return
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Origin", "https://live.bilibili.com")
            .header("Referer", "https://live.bilibili.com/${a.roomId}")
            .apply { if (a.cookie.isNotEmpty()) header("Cookie", a.cookie) }
            .build()
        Log.i(TAG, "danmaku connecting host=$hostIndex")
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (stopped || gen != generation || connId != connectionId) return
                val payload = JSONObject()
                    .put("uid", 0)
                    .put("roomid", a.roomId)
                    // protover 2 (zlib): no brotli dependency; official
                    // web uses 3. support_ack/queue_uuid/scene per
                    // official auth payload (2026-12-21 audit).
                    .put("protover", 2)
                    .put("buvid", a.buvid)
                    .put("support_ack", true)
                    .put("queue_uuid", (1..8).map { "0123456789abcdef".random() }.joinToString(""))
                    .put("scene", "")
                    .put("platform", "web")
                    .put("type", 2)
                    .put("key", a.token)
                    .toString()
                ws.send(encode(payload.toByteArray(Charsets.UTF_8), OP_AUTH))
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (stopped || gen != generation || connId != connectionId) return
                runCatching { decodeStream(ws, bytes.toByteArray(), depth = 0, gen, connId) }
                    .onFailure { Log.w(TAG, "danmaku decode failed: ${it.message}") }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "danmaku failure: ${t.message}")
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
        // Waiting for fresh credentials after an auth rejection:
        // reconnecting now would reuse the rejected token.
        if (authRefreshPending) return
        if (!DanmakuReconnectPolicy.shouldSchedule(
                stopped, gen == generation && connId == connectionId, reconnectPending)
        ) return
        heartbeat?.cancel(false); heartbeat = null
        // A pending stable-reset from the connection that just died
        // must not fire during backoff and clear the attempt count.
        stableResetTask?.cancel(false); stableResetTask = null
        val a = args ?: return
        reconnectPending = true
        hostIndex = DanmakuReconnectPolicy.nextHostIndex(hostIndex, a.serverUrls.size)
        val delay = DanmakuReconnectPolicy.backoffMs(reconnectAttempt)
        reconnectAttempt++
        Log.i(TAG, "danmaku reconnect site=bilibili attempt=$reconnectAttempt delayMs=$delay host=$hostIndex")
        onStatus?.invoke("弹幕重连中…")
        reconnectTask = scheduler.schedule({
            val go = synchronized(this) {
                reconnectPending = false
                !stopped && gen == generation
            }
            if (go) connect(gen)
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun startHeartbeat(ws: WebSocket, gen: Int, connId: Int) {
        heartbeat?.cancel(false)
        heartbeat = scheduler.scheduleWithFixedDelay({
            // Capture ws + session: sending through the socket field
            // could heartbeat a new room's socket before its auth.
            if (alive(gen, connId)) ws.send(encode("{}".toByteArray(Charsets.UTF_8), OP_HEARTBEAT))
        }, 0, 30, TimeUnit.SECONDS)
    }

    private fun encode(body: ByteArray, op: Int): ByteString {
        val buf = ByteBuffer.allocate(16 + body.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(16 + body.size)
        buf.putShort(16)
        buf.putShort(1) // protocol version (official default 1)
        buf.putInt(op)
        buf.putInt(1)
        buf.put(body)
        return buf.array().toByteString()
    }

    private fun decodeStream(ws: WebSocket, data: ByteArray, depth: Int, gen: Int, connId: Int) {
        require(depth <= 2) { "nesting too deep" }
        require(data.size <= MAX_TRANSPORT) { "message too large" }
        var offset = 0
        var packets = 0
        while (offset + 16 <= data.size) {
            // Batch decode can outlive a room switch; re-check per
            // packet or the old room's remaining danmaku lands in
            // the new room (MainActivity captures its gen at emit).
            if (!alive(gen, connId)) return
            require(++packets <= 4096) { "too many packets" }
            val buf = ByteBuffer.wrap(data, offset, data.size - offset).order(ByteOrder.BIG_ENDIAN)
            val packetLength = buf.int
            val headerLength = buf.short.toInt() and 0xFFFF
            val proto = buf.short.toInt() and 0xFFFF
            val op = buf.int
            require(headerLength >= 16 && packetLength >= headerLength &&
                offset + packetLength <= data.size) { "invalid frame" }
            val body = data.copyOfRange(offset + headerLength, offset + packetLength)
            decodePacket(ws, proto, op, body, depth, gen, connId)
            offset += packetLength
        }
        require(offset == data.size) { "incomplete frame" }
    }

    private fun decodePacket(ws: WebSocket, proto: Int, op: Int, body: ByteArray, depth: Int, gen: Int, connId: Int) {
        when (op) {
            // Heartbeat reply carries only the online count, which
            // the UI does not show; nothing to do with it.
            OP_HEARTBEAT_REPLY -> Unit
            OP_NOTIFICATION -> {
                if (proto == 2) {
                    decodeStream(ws, inflate(body), depth + 1, gen, connId)
                } else if (proto == 0 || proto == 1) {
                    val text = body.toString(Charsets.UTF_8).trim()
                    if (text.isNotEmpty() && alive(gen, connId))
                        parseMessage(ws, text, gen, connId)
                }
                // proto 3 (Brotli) is not requested; we ask for protover 2.
            }
            OP_AUTH_REPLY -> {
                val code = runCatching {
                    val text = body.toString(Charsets.UTF_8).trim()
                    if (text.isEmpty()) 0 else JSONObject(text).optInt("code", -1)
                }.getOrDefault(-1)
                if (!alive(gen, connId)) return
                if (code == 0) {
                    // Backoff resets only after 30s stable, like
                    // douyu/huya: resetting at auth made an
                    // auth-then-close flap reconnect every 2s.
                    stableResetTask?.cancel(false)
                    stableResetTask = scheduler.schedule({
                        // Same lock as scheduleReconnect/stop:
                        // cancel(false) cannot stop a running
                        // lambda, which then cleared backoff and
                        // the auth-refresh budget of a dead conn.
                        synchronized(this@BilibiliDanmaku) {
                            if (alive(gen, connId)) {
                                reconnectAttempt = 0
                                onAuthStable?.invoke()
                            }
                        }
                    }, DanmakuReconnectPolicy.STABLE_RESET_MS,
                        TimeUnit.MILLISECONDS)
                    Log.i(TAG, "danmaku_connected room=${args?.roomId}")
                    onStatus?.invoke("弹幕已连接")
                    // Captured ws, not the socket field: a reconnect race
                    // could otherwise heartbeat/close the new socket.
                    startHeartbeat(ws, gen, connId)
                } else {
                    Log.w(TAG, "danmaku auth rejected code=$code")
                    val refresh = onAuthRejected
                    if (refresh != null) {
                        // Same token would be rejected forever:
                        // hand over to the caller to re-fetch
                        // credentials instead of reconnecting with
                        // it. authRefreshPending blocks the onClosed
                        // from this close scheduling a stale retry.
                        authRefreshPending = true
                        heartbeat?.cancel(false); heartbeat = null
                        stableResetTask?.cancel(false)
                        stableResetTask = null
                        onStatus?.invoke("弹幕鉴权失效，重新获取凭据中…")
                        ws.close(1000, null)
                        refresh.invoke()
                    } else {
                        onStatus?.invoke("弹幕鉴权失败 code=$code")
                        ws.close(1000, null)
                        // onClosed fires for this close too; the
                        // pending guard in scheduleReconnect keeps
                        // it to one retry.
                        scheduleReconnect(gen, connId)
                    }
                }
            }
        }
    }

    private fun inflate(body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        InflaterInputStream(body.inputStream()).use { input ->
            val chunk = ByteArray(8192)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                require(out.size() + n <= MAX_DECOMPRESSED) { "decompressed too large" }
                out.write(chunk, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun parseMessage(ws: WebSocket, text: String, gen: Int, connId: Int) {
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (!alive(gen, connId)) return
        acknowledgeIfRequired(ws, obj)
        val cmd = obj.optString("cmd")
        when {
            cmd == "DANMU_MSG" -> {
                val info = obj.optJSONArray("info") ?: return
                val message = info.optString(1)
                if (message.isEmpty()) return
                val meta = info.optJSONArray(0)
                val color = meta?.optInt(3, 0) ?: 0
                val user = info.optJSONArray(2)?.optString(1).orEmpty()
                emit(user, message, color, superChat = false)
            }
            cmd == "SUPER_CHAT_MESSAGE" -> {
                val data = obj.optJSONObject("data") ?: return
                val user = data.optJSONObject("user_info")?.optString("uname").orEmpty()
                val price = data.optInt("price", 0)
                emit(user, "¥$price ${data.optString("message")}", 0xFFD54F, superChat = true)
            }
        }
    }

    private fun emit(user: String, text: String, color: Int, superChat: Boolean) {
        val count = ++nextId
        if (DanmakuReconnectPolicy.shouldLogReceived(count))
            Log.i(TAG, "danmaku_received site=bilibili count=$count")
        onMessage?.invoke(
            DanmakuMessage(count, user, text, if (color == 0) 0xFFFFFF else color, superChat)
        )
    }

    private fun acknowledgeIfRequired(ws: WebSocket, obj: JSONObject) {
        if (!obj.optBoolean("p_is_ack", false)) return
        val msgId = obj.optString("msg_id").trim()
        val cmd = obj.optString("cmd").trim()
        if (msgId.isEmpty()) return
        val ack = JSONObject()
            .put("msg_id", msgId).put("cmd", cmd)
            .put("p_msg_type", obj.optInt("p_msg_type"))
            .toString()
        ws.send(encode(ack.toByteArray(Charsets.UTF_8), OP_ACK))
    }

    companion object {
        private const val TAG = "PureLiveNative"
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
        private const val OP_HEARTBEAT = 2
        private const val OP_HEARTBEAT_REPLY = 3
        private const val OP_NOTIFICATION = 5
        private const val OP_AUTH = 7
        private const val OP_AUTH_REPLY = 8
        private const val OP_ACK = 24
        private const val MAX_TRANSPORT = 8 * 1024 * 1024
        private const val MAX_DECOMPRESSED = 16 * 1024 * 1024
    }
}
