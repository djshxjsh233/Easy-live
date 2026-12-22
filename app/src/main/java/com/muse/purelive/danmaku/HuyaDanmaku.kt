package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Minimal TARS codec (head byte: tag<<4|type) for Huya danmaku. */
object Tars {
    fun head(out: ByteArrayOutputStream, tag: Int, type: Int) {
        if (tag < 15) out.write((tag shl 4) or type)
        else { out.write(0xF0 or type); out.write(tag) }
    }
    fun writeInt(out: ByteArrayOutputStream, tag: Int, value: Long) {
        when {
            value == 0L -> head(out, tag, 12)
            value in -128..127 -> { head(out, tag, 0); out.write(value.toInt()) }
            value in -32768..32767 -> { head(out, tag, 1); out.write((value.toInt() shr 8) and 0xFF); out.write(value.toInt() and 0xFF) }
            value in Int.MIN_VALUE..Int.MAX_VALUE -> { head(out, tag, 2); for (i in 3 downTo 0) out.write((value.toInt() shr (i * 8)) and 0xFF) }
            else -> { head(out, tag, 3); for (i in 7 downTo 0) out.write(((value shr (i * 8)) and 0xFF).toInt()) }
        }
    }
    fun writeBytes(out: ByteArrayOutputStream, tag: Int, bytes: ByteArray) {
        head(out, tag, 13); head(out, 0, 0); writeInt(out, 0, bytes.size.toLong()); out.write(bytes)
    }
    fun writeString(out: ByteArrayOutputStream, tag: Int, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        if (b.size <= 255) { head(out, tag, 6); out.write(b.size) }
        else { head(out, tag, 7); out.write((b.size shr 8) and 0xFF); out.write(b.size and 0xFF) }
        out.write(b)
    }
    fun writeStringList(out: ByteArrayOutputStream, tag: Int, list: List<String>) {
        head(out, tag, 9); writeInt(out, 0, list.size.toLong())
        list.forEach { writeString(out, 0, it) }
    }

    class Reader(val data: ByteArray) {
        var pos = 0
        fun readHead(): Pair<Int, Int>? {
            if (pos >= data.size) return null
            val b = data[pos++].toInt() and 0xFF
            val type = b and 0x0F
            var tag = (b shr 4) and 0x0F
            if (tag == 15) { if (pos >= data.size) return null; tag = data[pos++].toInt() and 0xFF }
            return tag to type
        }
        // Truncated/malformed packets must degrade to empty values,
        // never throw and lose the rest of the frame.
        private fun remaining() = (data.size - pos).coerceAtLeast(0)
        fun readInt(type: Int): Long {
            val need = when (type) { 0 -> 1; 1 -> 2; 2 -> 4; 3 -> 8; 12 -> 0; else -> -1 }
            if (need < 0) { skip(type); return 0L }
            if (remaining() < need) { pos = data.size; return 0L }
            return when (type) {
                12 -> 0L
                0 -> data[pos++].toLong()
                1 -> { val v = ((data[pos].toInt() shl 8) or (data[pos + 1].toInt() and 0xFF)).toShort().toLong(); pos += 2; v }
                2 -> { var v = 0; repeat(4) { v = (v shl 8) or (data[pos++].toInt() and 0xFF) }; v.toLong() }
                else -> { var v = 0L; repeat(8) { v = (v shl 8) or (data[pos++].toInt() and 0xFF).toLong() }; v }
            }
        }
        fun readString(type: Int): String {
            val len = when (type) {
                6 -> if (remaining() < 1) { pos = data.size; return "" }
                    else data[pos++].toInt() and 0xFF
                7 -> if (remaining() < 2) { pos = data.size; return "" }
                    else { val v = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF); pos += 2; v }
                else -> { skip(type); return "" }
            }
            val take = minOf(len, remaining())
            val s = String(data, pos, take, Charsets.UTF_8); pos += take; return s
        }
        fun readBytes(type: Int): ByteArray {
            if (type != 13) { skip(type); return ByteArray(0) }
            // TARS SimpleList: element head, then a size field (its own
            // head + int), then payload. Reading only the element head
            // truncated every huya push payload to 1 byte, so uri-1400
            // chat never decoded and danmaku never displayed.
            readHead() ?: return ByteArray(0)
            val sizeHead = readHead() ?: return ByteArray(0)
            val len = readInt(sizeHead.second).coerceIn(0L, remaining().toLong()).toInt()
            val out = data.copyOfRange(pos, pos + len); pos += len; return out
        }
        fun skip(type: Int, depth: Int = 0) {
            // Nested containers in a malformed packet must not
            // recurse until the stack blows: past the cap the
            // rest of the frame is dropped, like an unknown type.
            if (depth > 32) { pos = data.size; return }
            when (type) {
                0 -> pos += 1; 1 -> pos += 2; 2, 4 -> pos += 4; 3, 5 -> pos += 8; 12 -> {}
                6 -> pos += if (remaining() < 1) remaining() else 1 + (data[pos].toInt() and 0xFF)
                7 -> { if (remaining() < 2) pos = data.size
                    else { val len = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF); pos += 2 + len } }
                // Map: a size field (its own head + int), then
                // 2n fields (key, value, key, value...). Skipping
                // 1 byte desynced every field after a map.
                8 -> { val h = readHead() ?: return
                    val n = readInt(h.second)
                        .coerceIn(0L, 100_000L).toInt()
                    repeat(2 * n) {
                        if (pos >= data.size) return
                        val eh = readHead() ?: return
                        skip(eh.second, depth + 1) } }
                9 -> { val h = readHead() ?: return; val n = readInt(h.second).coerceIn(0L, 100_000L).toInt()
                    repeat(n) { val eh = readHead() ?: return; skip(eh.second, depth + 1) } }
                10 -> { while (true) { val h = readHead() ?: return; if (h.second == 11) break; skip(h.second, depth + 1) } }
                13 -> { readHead() ?: return; val sh = readHead() ?: return
                    pos += readInt(sh.second).coerceIn(0L, remaining().toLong()).toInt() }
                else -> pos = data.size
            }
            if (pos > data.size) pos = data.size
        }
        /** Read all fields into tag -> (type, value bytes slice start) via callbacks. */
        fun fields(handler: (tag: Int, type: Int, reader: Reader) -> Unit) {
            while (pos < data.size) {
                val h = readHead() ?: break
                if (h.second == 11) break
                handler(h.first, h.second, this)
            }
        }
    }
}

/**
 * Huya danmaku over wss://wsapi.huya.com (TARS), ported from pure_live.
 * Join group live:<uid>/chat:<uid>; push uri 1400 is chat. No signing.
 */
class HuyaDanmaku {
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
    private var uid = 0L
    @Volatile private var generation = 0
    @Volatile private var connectionId = 0
    private var reconnectAttempt = 0
    private var reconnectPending = false
    private var reconnectTask: ScheduledFuture<*>? = null
    private var stableResetTask: ScheduledFuture<*>? = null
    private var received = 0

    @Synchronized fun start(uid: Long) {
        stop()
        if (uid <= 0) { onStatus?.invoke("虎牙弹幕缺少主播UID"); return }
        stopped = false
        received = 0
        this.uid = uid
        reconnectAttempt = 0
        onStatus?.invoke("虎牙弹幕连接中…")
        connect(generation)
    }

    // Same lock as start/stop/scheduleReconnect: connect used to
    // check stopped/generation then assign socket outside the
    // lock, so a stop() landing between leaked a live socket
    // nobody closed (callbacks ignored it, the connection stayed).
    @Synchronized private fun connect(gen: Int) {
        if (stopped || gen != generation) return
        val connId = ++connectionId
        val uid = this.uid
        val req = Request.Builder().url("wss://wsapi.huya.com").build()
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
                    synchronized(this@HuyaDanmaku) {
                        if (!stopped && gen == generation && connId == connectionId)
                            reconnectAttempt = 0
                    }
                }, DanmakuReconnectPolicy.STABLE_RESET_MS, TimeUnit.MILLISECONDS)
                ws.send(joinData(uid))
                ws.send(heartbeatData())
                Log.i("PureLiveNative", "danmaku_connected site=huya uid=$uid")
                onStatus?.invoke("虎牙弹幕已连接")
                heartbeat?.cancel(false)
                heartbeat = scheduler.scheduleWithFixedDelay({
                    if (!stopped && gen == generation) ws.send(heartbeatData())
                }, 60, 60, TimeUnit.SECONDS)
            }
            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (!stopped && gen == generation && connId == connectionId)
                    runCatching { decode(bytes.toByteArray(), gen, connId) }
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
        Log.i("PureLiveNative", "danmaku reconnect site=huya attempt=$reconnectAttempt delayMs=$delay")
        onStatus?.invoke("虎牙弹幕重连中…")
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

    private fun joinData(uid: Long): ByteString {
        val group = ByteArrayOutputStream()
        Tars.writeStringList(group, 0, listOf("live:$uid", "chat:$uid"))
        Tars.writeString(group, 1, "")
        val cmd = ByteArrayOutputStream()
        Tars.writeInt(cmd, 0, 16)
        Tars.writeBytes(cmd, 1, group.toByteArray())
        return cmd.toByteArray().toByteString()
    }

    private fun heartbeatData(): ByteString {
        val cmd = ByteArrayOutputStream()
        Tars.writeInt(cmd, 0, 20)
        Tars.writeBytes(cmd, 1, ByteArray(0))
        return cmd.toByteArray().toByteString()
    }

    private fun alive(gen: Int, connId: Int): Boolean =
        !stopped && gen == generation && connId == connectionId

    private fun decode(data: ByteArray, gen: Int, connId: Int) {
        var type = -1; var payload = ByteArray(0)
        Tars.Reader(data).fields { tag, t, r ->
            when (tag) {
                0 -> type = r.readInt(t).toInt()
                1 -> payload = r.readBytes(t)
                else -> r.skip(t)
            }
        }
        if (type == 7) {
            var uri = -1; var msg = ByteArray(0)
            Tars.Reader(payload).fields { tag, t, r ->
                when (tag) {
                    1 -> uri = r.readInt(t).toInt()
                    2 -> msg = r.readBytes(t)
                    else -> r.skip(t)
                }
            }
            if (uri == 1400 && alive(gen, connId)) decodeChat(msg)
        } else if (type == 22) {
            // V2 (verified against official wsapi 2026-12-21): payload
            // tag0 = group name, tag1 = list; each item tag0 = uri,
            // tag1 = msg bytes, tag2 = int64 id. (Was off by one:
            // uri/msg read from tags 1/2, so V2 items never decoded.)
            Tars.Reader(payload).fields { tag, t, r ->
                if (t == 9) {
                    val h = r.readHead(); val n = if (h != null) r.readInt(h.second).coerceIn(0L, 100_000L).toInt() else 0
                    repeat(n) {
                        // V2 batch across a room switch: stop
                        // emitting the old room's remaining items.
                        if (!alive(gen, connId)) return@repeat
                        val eh = r.readHead()
                        if (eh != null && eh.second == 10) {
                            var uri = -1; var msg = ByteArray(0)
                            r.fields { itag, it, ir ->
                                when (itag) {
                                    0 -> uri = ir.readInt(it).toInt()
                                    1 -> msg = ir.readBytes(it)
                                    else -> ir.skip(it)
                                }
                            }
                            if (uri == 1400 && alive(gen, connId)) decodeChat(msg)
                        } else if (eh != null) r.skip(eh.second)
                    }
                } else r.skip(t)
            }
        }
    }

    private fun decodeChat(msg: ByteArray) {
        var nick = ""; var content = ""; var color = 0
        Tars.Reader(msg).fields { tag, t, r ->
            when (tag) {
                0 -> { // sender struct
                    if (t == 10) r.fields { stag, st, sr ->
                        if (stag == 2) nick = sr.readString(st) else sr.skip(st)
                    } else r.skip(t)
                }
                3 -> content = r.readString(t)
                6 -> {
                    if (t == 10) r.fields { ftag, ft, fr ->
                        if (ftag == 0) color = fr.readInt(ft).toInt() else fr.skip(ft)
                    } else r.skip(t)
                }
                else -> r.skip(t)
            }
        }
        if (content.isNotEmpty()) {
            received++
            if (received == 1 || received % 50 == 0)
                Log.i("PureLiveNative", "danmaku_received site=huya count=$received")
            onMessage?.invoke(DanmakuMessage(
                id = ++nextId, user = nick, text = content,
                colorRgb = if (color <= 0) 0xFFFFFF else color and 0xFFFFFF,
            ))
        }
    }
}
