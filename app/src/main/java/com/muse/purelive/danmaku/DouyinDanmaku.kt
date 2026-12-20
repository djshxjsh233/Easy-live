package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

data class DouyinDanmakuArgs(
    val webRid: String,
    val roomId: String,
    val userId: String,
    val cookie: String,
)

/**
 * Douyin live chat over the public webcast WebSocket. The transport uses a
 * small binary protobuf envelope; instead of pulling in the protobuf runtime
 * this reader decodes only the PushFrame / Response / Message / ChatMessage
 * fields the app displays.
 */
class DouyinDanmaku {
    var onMessage: ((DanmakuMessage) -> Unit)? = null
    var onStatus: ((String) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // Same half-open protection as the other four engines.
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var heartbeat: ScheduledFuture<*>? = null
    private var socket: WebSocket? = null
    private var args: DouyinDanmakuArgs? = null
    @Volatile private var stopped = true
    private var hostIndex = 0
    private var nextId = 0L
    private var receivedCount = 0
    @Volatile private var generation = 0
    @Volatile private var connectionId = 0
    private var reconnectAttempt = 0
    private var reconnectPending = false
    private var reconnectTask: ScheduledFuture<*>? = null
    private var stableResetTask: ScheduledFuture<*>? = null
    private var watchdogTask: ScheduledFuture<*>? = null
    @Volatile private var lastMessageAt = 0L
    private val observedMethods = mutableSetOf<String>()

    @Synchronized fun start(args: DouyinDanmakuArgs) {
        stop()
        if (!com.muse.purelive.site.DouyinDanmakuIdPolicy.isUsable(args.roomId)) {
            // No numeric room id: connecting to room 0/blank only
            // reconnect-loops. Say so, like kuaishou/huya do.
            Log.w(TAG, "danmaku missing numeric room id site=douyin")
            onStatus?.invoke("弹幕缺少直播ID")
            return
        }
        this.args = if (args.userId.isEmpty()) args.copy(userId = anonymousUserId()) else args
        stopped = false
        hostIndex = 0
        reconnectAttempt = 0
        receivedCount = 0
        connect(generation)
    }

    @Synchronized fun stop() {
        stopped = true
        generation++
        reconnectPending = false
        reconnectTask?.cancel(false); reconnectTask = null
        stableResetTask?.cancel(false); stableResetTask = null
        watchdogTask?.cancel(false); watchdogTask = null
        heartbeat?.cancel(false); heartbeat = null
        lastMessageAt = 0L
        observedMethods.clear()
        socket?.close(1000, null); socket = null
    }

    private fun anonymousUserId(): String {
        val random = SecureRandom()
        val first = '7' + (3 + random.nextInt(7)).toString()
        return first + (0 until 17).joinToString("") { random.nextInt(10).toString() }
    }

    private fun connect(gen: Int) {
        val a = args ?: return
        if (stopped || gen != generation) return
        val connId = ++connectionId
        val url = serverUrl(a, hostIndex)
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Origin", "https://live.douyin.com")
            .header("Referer", "https://live.douyin.com/${a.webRid}")
            .apply { if (a.cookie.isNotEmpty()) header("Cookie", a.cookie) }
            .build()
        Log.i(TAG, "danmaku connecting site=douyin host=$hostIndex " +
            "roomIdLen=${a.roomId.length} cookiePresent=${a.cookie.isNotEmpty()} " +
            "userIdLen=${a.userId.length}")
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (stopped || gen != generation || connId != connectionId) return
                // Without this the UI stayed on 连接中… forever, even
                // while messages were arriving.
                Log.i(TAG, "danmaku_connected site=douyin")
                onStatus?.invoke("抖音弹幕已连接")
                stableResetTask?.cancel(false)
                stableResetTask = scheduler.schedule({
                    if (!stopped && gen == generation && connId == connectionId)
                        reconnectAttempt = 0
                }, DanmakuReconnectPolicy.STABLE_RESET_MS, TimeUnit.MILLISECONDS)
                lastMessageAt = System.currentTimeMillis()
                watchdogTask?.cancel(false)
                watchdogTask = scheduler.scheduleWithFixedDelay({
                    if (stopped || gen != generation || connId != connectionId) return@scheduleWithFixedDelay
                    val last = lastMessageAt
                    if (last > 0L && System.currentTimeMillis() - last >= INACTIVITY_TIMEOUT_MS) {
                        Log.w(TAG, "douyin danmaku inactive timeout; reconnecting")
                        scheduleReconnect(gen, connId)
                    }
                }, HEARTBEAT_PERIOD_MS, HEARTBEAT_PERIOD_MS, TimeUnit.MILLISECONDS)
                startHeartbeat(ws)
                ws.send(heartbeatFrame())
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (stopped || gen != generation || connId != connectionId) return
                lastMessageAt = System.currentTimeMillis()
                runCatching { decode(bytes.toByteArray(), gen, connId) }
                    .onFailure { Log.w(TAG, "douyin danmaku decode failed: ${it.message}") }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (stopped || gen != generation || connId != connectionId) return
                lastMessageAt = System.currentTimeMillis()
                runCatching { decode(text.toByteArray(Charsets.UTF_8), gen, connId) }
                    .onFailure { Log.w(TAG, "douyin danmaku text decode failed: ${it.message}") }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                // The 200 body/headers are the only evidence that
                // distinguishes signature/cookie/parameter/risk
                // rejection; they used to be discarded entirely.
                val body = runCatching {
                    response?.body?.string()?.take(200)
                        ?.replace(Regex("[A-Za-z0-9_-]{24,}"), "<redacted>")
                }.getOrNull()
                Log.w(TAG, "douyin danmaku failure: ${t.message} " +
                    "http=${response?.code} headers=${response?.headers?.names()} body=$body")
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
        watchdogTask?.cancel(false); watchdogTask = null
        // Watchdog path: the old socket is still alive; leaving it
        // leaked a connection per inactivity cycle and the same
        // user_unique_id could double-session/kick itself.
        socket?.cancel(); socket = null
        // A pending stable-reset from the connection that just died
        // must not fire during backoff and clear the attempt count.
        stableResetTask?.cancel(false); stableResetTask = null
        val a = args ?: return
        reconnectPending = true
        hostIndex = DanmakuReconnectPolicy.nextHostIndex(hostIndex, HOSTS.size)
        val delay = DanmakuReconnectPolicy.backoffMs(reconnectAttempt)
        reconnectAttempt++
        Log.i(TAG, "douyin danmaku reconnect attempt=$reconnectAttempt delayMs=$delay host=$hostIndex")
        onStatus?.invoke("弹幕重连中…")
        reconnectTask = scheduler.schedule({
            val go = synchronized(this) {
                reconnectPending = false
                !stopped && gen == generation
            }
            if (go) connect(gen)
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeat?.cancel(false)
        heartbeat = scheduler.scheduleWithFixedDelay({
            ws.send(heartbeatFrame())
        }, HEARTBEAT_PERIOD_MS, HEARTBEAT_PERIOD_MS, TimeUnit.MILLISECONDS)
    }

    private fun serverUrl(a: DouyinDanmakuArgs, index: Int): String {
        val host = HOSTS[index.coerceIn(0, HOSTS.size - 1)]
        val signature = DouyinXbogus.signature(a.roomId, a.userId)
        val ts = System.currentTimeMillis()
        val params = linkedMapOf(
            "app_name" to "douyin_web",
            "version_code" to "180800",
            "webcast_sdk_version" to "1.0.15",
            "update_version_code" to "1.0.15",
            "compress" to "gzip",
            "cursor" to "h-1_t-${ts}_r-1_d-1_u-1",
            "host" to "https://live.douyin.com",
            "aid" to "6383",
            "live_id" to "1",
            "did_rule" to "3",
            "debug" to "false",
            "maxCacheMessageNumber" to "20",
            "endpoint" to "live_pc",
            "support_wrds" to "1",
            "im_path" to "/webcast/im/fetch/",
            "user_unique_id" to a.userId,
            "device_platform" to "web",
            "cookie_enabled" to "true",
            "screen_width" to "1920",
            "screen_height" to "1080",
            "browser_language" to "zh-CN",
            "browser_platform" to "Win32",
            // Match the UA header / enter-API params (Chrome 138);
            // the socket params used to claim Mozilla/Chrome 134
            // while the handshake UA said Chrome 138.
            "browser_name" to "Chrome",
            "browser_version" to "138.0.0.0",
            "browser_online" to "true",
            "tz_name" to "Asia/Shanghai",
            "identity" to "audience",
            "room_id" to a.roomId,
            "need_persist_msg_count" to "15",
            "heartbeatDuration" to "0",
            "signature" to signature,
        )
        val query = params.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "wss://$host/webcast/im/push/v2/?$query"
    }

    private fun decode(data: ByteArray, gen: Int, connId: Int) {
        val before = observedMethods.toSet()
        val messages = decodeFrame(data, args?.roomId.orEmpty())
        // Log here, not in decodeFrame: that path is unit-tested on
        // the JVM where android.util.Log is a throwing stub.
        for (m in observedMethods - before)
            Log.i(TAG, "douyin danmaku method=$m")
        for (message in messages) {
            if (stopped || gen != generation || connId != connectionId) return
            if (receivedCount == 1 || receivedCount % 50 == 0)
                Log.i(TAG, "danmaku_received site=douyin count=$receivedCount")
            onMessage?.invoke(message)
        }
    }

    internal fun decodeForTest(data: ByteArray, expectedRoomId: String): List<DanmakuMessage> =
        decodeFrame(data, expectedRoomId)

    private fun decodeFrame(data: ByteArray, expectedRoomId: String): List<DanmakuMessage> {
        val messages = mutableListOf<DanmakuMessage>()
        val frame = ProtoReader(data)
        var logId = 0L
        var encoding = ""
        var payload = ByteArray(0)
        while (frame.hasMore()) {
            val (field, wire) = frame.readTag() ?: break
            when (field) {
                2 -> logId = frame.readVarint()
                6 -> encoding = frame.readString()
                8 -> payload = frame.readBytes()
                else -> frame.skip(wire)
            }
        }

        val decompressed = if (isGzip(encoding, payload)) {
            GZIPInputStream(ByteArrayInputStream(payload)).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } else payload

        val response = ProtoReader(decompressed)
        var internalExt = ""
        var needAck = false
        val envelopes = mutableListOf<Envelope>()
        while (response.hasMore()) {
            val (field, wire) = response.readTag() ?: break
            when (field) {
                1 -> envelopes += parseMessage(ProtoReader(response.readBytes()))
                5 -> internalExt = response.readString()
                9 -> needAck = response.readVarint() != 0L
                else -> response.skip(wire)
            }
        }
        if (needAck) sendAck(logId, internalExt)

        for (envelope in envelopes) {
            observedMethods.add(envelope.method)
            when (envelope.method) {
                "WebcastChatMessage" -> parseChat(envelope.payload, envelope.msgId, expectedRoomId)
                    ?.let(messages::add)
                "WebcastRoomUserSeqMessage" -> Unit
            }
        }
        return messages
    }

    private fun parseMessage(reader: ProtoReader): Envelope {
        var method = ""
        var payload = ByteArray(0)
        var msgId = 0L
        while (reader.hasMore()) {
            val (field, wire) = reader.readTag() ?: break
            when (field) {
                1 -> method = reader.readString()
                2 -> payload = reader.readBytes()
                3 -> msgId = reader.readVarint()
                else -> reader.skip(wire)
            }
        }
        return Envelope(method, payload, msgId)
    }

    private fun parseChat(payload: ByteArray, envelopeMsgId: Long, expectedRoomId: String): DanmakuMessage? {
        val reader = ProtoReader(payload)
        var common: ProtoReader? = null
        var user: ProtoReader? = null
        var content = ""
        while (reader.hasMore()) {
            val (field, wire) = reader.readTag() ?: break
            when (field) {
                1 -> common = ProtoReader(reader.readBytes())
                2 -> user = ProtoReader(reader.readBytes())
                3 -> content = reader.readString()
                else -> reader.skip(wire)
            }
        }
        var msgId = 0L
        var roomId = 0L
        if (common != null) {
            while (common.hasMore()) {
                val (field, wire) = common.readTag() ?: break
                when (field) {
                    2 -> msgId = common.readVarint()
                    3 -> roomId = common.readVarint()
                    else -> common.skip(wire)
                }
            }
        }
        if (expectedRoomId.isNotEmpty() && roomId > 0 && roomId.toString() != expectedRoomId) return null

        var userId = 0L
        var nickName = ""
        if (user != null) {
            while (user.hasMore()) {
                val (field, wire) = user.readTag() ?: break
                when (field) {
                    1 -> userId = user.readVarint()
                    3 -> nickName = user.readString()
                    else -> user.skip(wire)
                }
            }
        }
        if (content.isEmpty()) return null
        val resolvedId = if (msgId != 0L) msgId else envelopeMsgId
        receivedCount++
        return DanmakuMessage(
            id = if (resolvedId != 0L) resolvedId else ++nextId,
            user = nickName.ifEmpty { userId.toString() },
            text = content,
            colorRgb = 0xFFFFFF,
        )
    }

    private fun sendAck(logId: Long, internalExt: String) {
        val payload = internalExt.toByteArray(Charsets.UTF_8)
        val frame = ByteArrayOutputStream()
        frame.write(tag(2, 0))
        frame.write(varint(logId))
        frame.write(tag(7, 2))
        frame.write(stringField("ack"))
        frame.write(tag(8, 2))
        frame.write(bytesField(payload))
        socket?.send(frame.toByteArray().toByteString())
    }

    private fun heartbeatFrame(): ByteString {
        val frame = ByteArrayOutputStream()
        frame.write(tag(7, 2))
        frame.write(stringField("hb"))
        return frame.toByteArray().toByteString()
    }

    private fun isGzip(encoding: String, payload: ByteArray): Boolean =
        encoding.equals("gzip", ignoreCase = true) ||
            payload.size >= 2 && payload[0] == 0x1F.toByte() && payload[1] == 0x8B.toByte()

    private data class Envelope(val method: String, val payload: ByteArray, val msgId: Long)

    private companion object {
        const val TAG = "PureLiveNative"
        const val INACTIVITY_TIMEOUT_MS = 45_000L
        const val HEARTBEAT_PERIOD_MS = 10_000L
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/138.0.0.0 Safari/537.36"
        val HOSTS = listOf(
            "webcast100-ws-web-lq.douyin.com",
            "webcast100-ws-web-hl.douyin.com",
        )

        fun tag(field: Int, wire: Int): ByteArray = varint(((field shl 3) or wire).toLong())
        fun varint(value: Long): ByteArray {
            var v = value
            val out = ByteArray(10)
            var i = 0
            do {
                var b = (v and 0x7F).toInt()
                v = v ushr 7
                if (v != 0L) b = b or 0x80
                out[i++] = b.toByte()
            } while (v != 0L)
            return out.copyOf(i)
        }
        fun stringField(value: String): ByteArray {
            val raw = value.toByteArray(Charsets.UTF_8)
            return bytesField(raw)
        }
        fun bytesField(raw: ByteArray): ByteArray {
            val length = varint(raw.size.toLong())
            return ByteArray(length.size + raw.size).also {
                System.arraycopy(length, 0, it, 0, length.size)
                System.arraycopy(raw, 0, it, length.size, raw.size)
            }
        }
    }
}

/** Minimal X-Bogus implementation ported from pure_live's Dart version. */
private object DouyinXbogus {
    private const val X_ALPHABET = "Dkdpgh4ZKsQB80/Mfvw36XI1R25+WUAlEi7NLboqYTOPuzmFjJnryx9HVGcaStCe"
    private const val STANDARD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val lookup = IntArray(128)

    init {
        for (i in 0 until 64) lookup[STANDARD[i].code] = X_ALPHABET[i].code
    }

    fun signature(roomId: String, userId: String): String {
        val params = linkedMapOf(
            "live_id" to "1",
            "aid" to "6383",
            "version_code" to "180800",
            "webcast_sdk_version" to "1.0.15",
            "room_id" to roomId,
            "sub_room_id" to "",
            "sub_channel_id" to "",
            "did_rule" to "3",
            "user_unique_id" to userId,
            "device_platform" to "web",
            "device_type" to "",
            "ac" to "",
            "identity" to "audience",
        )
        val joined = params.entries.joinToString(",") { "${it.key}=${it.value}" }
        val md5Stub = md5Hex(joined)
        return generate(md5Stub)
    }

    private fun generate(msStub: String): String {
        require(msStub.length == 32) { "msStub must be 32-char md5 hex string" }
        val random = SecureRandom()
        val random1 = random.nextInt(256)
        val random2 = random.nextInt(255)
        val header = 0x40 or (random1 and 0x1f)
        val md5Bytes = md5Last2(msStub)
        val payload = mutableListOf(
            1 and 0x3f, 0, 1, 0x0e, 0x45, 0x3f, md5Bytes[0].toInt(), md5Bytes[1].toInt(), random2, 0,
        )
        var checksum = 0
        for (i in 0 until 9) checksum = checksum xor payload[i]
        payload[9] = checksum
        rc4(random2, payload)

        val finalData = ByteArray(12)
        finalData[0] = header.toByte()
        finalData[1] = random2.toByte()
        for (i in 0 until 10) finalData[i + 2] = payload[i].toByte()
        return encodeBase64(finalData)
    }

    private fun md5Last2(hex: String): ByteArray {
        val bytes = ByteArray(16)
        for (i in 0 until 16) bytes[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        return byteArrayOf(digest[14], digest[15])
    }

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun rc4(key: Int, data: MutableList<Int>) {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + key) and 0xff
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
        }
        var ii = 0
        j = 0
        for (k in data.indices) {
            ii = (ii + 1) and 0xff
            j = (j + s[ii]) and 0xff
            val tmp = s[ii]; s[ii] = s[j]; s[j] = tmp
            data[k] = data[k] xor s[(s[ii] + s[j]) and 0xff]
        }
    }

    private fun encodeBase64(data: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xff
            val b1 = data.getOrNull(i + 1)?.toInt()?.and(0xff) ?: 0
            val b2 = data.getOrNull(i + 2)?.toInt()?.and(0xff) ?: 0
            out.append(lookup[STANDARD[(b0 shr 2) and 0x3f].code].toChar())
            out.append(lookup[STANDARD[((b0 shl 4) or (b1 shr 4)) and 0x3f].code].toChar())
            out.append(lookup[STANDARD[((b1 shl 2) or (b2 shr 6)) and 0x3f].code].toChar())
            out.append(lookup[STANDARD[b2 and 0x3f].code].toChar())
            i += 3
        }
        return out.toString()
    }
}

internal class ProtoReader(private val data: ByteArray, private var pos: Int = 0) {
    fun hasMore(): Boolean = pos < data.size

    fun readTag(): Pair<Int, Int>? {
        if (!hasMore()) return null
        val tag = readVarint().toInt()
        return tag shr 3 to (tag and 0x07)
    }

    fun readVarint(): Long {
        var value = 0L
        var shift = 0
        while (hasMore()) {
            val b = data[pos++].toInt() and 0xff
            value = value or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return value
            shift += 7
        }
        throw IllegalStateException("truncated varint")
    }

    fun readBytes(): ByteArray {
        val length = readVarint().toInt()
        require(length >= 0 && pos + length <= data.size) { "invalid protobuf length" }
        val out = data.copyOfRange(pos, pos + length)
        pos += length
        return out
    }

    fun readString(): String = readBytes().toString(Charsets.UTF_8)

    fun skip(wire: Int) {
        when (wire) {
            0 -> readVarint()
            1 -> pos += 8
            2 -> readBytes()
            5 -> pos += 4
            else -> throw IllegalStateException("unsupported wire type $wire")
        }
    }
}
