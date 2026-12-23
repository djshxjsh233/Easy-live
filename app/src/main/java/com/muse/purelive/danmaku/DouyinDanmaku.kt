package com.muse.purelive.danmaku

import android.util.Log
import okhttp3.Call
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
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
 * Douyin live chat via the official web polling endpoint
 * (/webcast/im/fetch/), the same first stage the official page
 * uses before any socket upgrade. Source review 2026-12-20: the
 * page JS contains no hardcoded webcast100 push host; the socket
 * push_server/route_params are server-issued in the fetch
 * response. Guessing a push host directly (the old approach)
 * got HTTP 200 instead of a 101 upgrade and never received.
 * Unsigned polling with the anonymous ttwid cookie was verified
 * live 2026-12-20: HTTP 200 protobuf, WebcastChatMessage
 * 21/33/25 across three cursor polls, fetch_interval 2000ms.
 * No login and no request signing are involved.
 *
 * User-agent is load-bearing (proven 2026-12-21 by A/B probe on
 * a live hot room, ttwid-only cookie, fake user_unique_id):
 * the truncated UA "...AppleWebKit/537.36 Chrome/138..." (no
 * "(KHTML, like Gecko)") gets the 27-byte empty JSON on every
 * poll, so danmaku never connects; the full browser UA gets
 * protobuf with WebcastChatMessage 13/17/18 and 7/8/3 across
 * two 3-poll rounds. The official page JS (douyin_live bundle,
 * im SDK polling driver) also sends fetch_rule (1=Socket first,
 * then 2), last_rtt, insert_task_id/live_reason and common
 * params browser_name=navigator.appCodeName ("Mozilla"),
 * browser_version=navigator.appVersion; aligned below and
 * probe-verified (chat 6/4/2 over 3 polls). Cookie ttwid alone
 * is sufficient; UIFID_TEMP and a real user_unique_id are not
 * required (ablation-verified same day).
 */
class DouyinDanmaku {
    var onMessage: ((DanmakuMessage) -> Unit)? = null
    var onStatus: ((String) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        // Total cap: a slow-drip poll otherwise held the single
        // scheduler thread (and the old room's session) for as
        // long as the server kept trickling bytes.
        .callTimeout(15, TimeUnit.SECONDS)
        .build()
    // In-flight poll/bootstrap call, cancelled by stop(): the
    // generation guard dropped its result, but the request itself
    // kept running against the old room after a switch.
    @Volatile private var activeCall: Call? = null

    /** Register the call for stop() cancellation for the whole
     *  body read, not just until headers arrive. */
    private inline fun <T> withCancellableCall(
        req: Request, gen: Int = -1, block: (Response) -> T,
    ): T {
        val call = client.newCall(req)
        // Only the current generation registers for stop()
        // cancellation: a stale poll overwriting activeCall made
        // the new room's in-flight call uncancellable.
        if (gen < 0 || gen == generation) activeCall = call
        try {
            return call.execute().use(block)
        } finally {
            if (activeCall === call) activeCall = null
        }
    }
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null
    private var args: DouyinDanmakuArgs? = null
    @Volatile private var stopped = true
    @Volatile private var generation = 0
    private var cursor = ""
    private var internalExt = ""
    private var fetchRule = 1
    private var lastRttMs = 0L
    private var nextId = 0L
    private var receivedCount = 0
    private var pollCount = 0
    private var failStreak = 0
    private var connected = false
    private val observedMethods = mutableSetOf<String>()

    @Synchronized fun start(args: DouyinDanmakuArgs) {
        stop()
        if (!com.muse.purelive.site.DouyinDanmakuIdPolicy.isUsable(args.roomId)) {
            Log.w(TAG, "danmaku missing numeric room id site=douyin")
            onStatus?.invoke("弹幕缺少直播ID")
            return
        }
        this.args = if (args.userId.isEmpty()) args.copy(userId = anonymousUserId()) else args
        stopped = false
        val gen = generation
        val ts = System.currentTimeMillis()
        cursor = "h-1_t-${ts}_r-1_d-1_u-1"
        internalExt = ""
        fetchRule = 1
        lastRttMs = 0L
        receivedCount = 0
        pollCount = 0
        failStreak = 0
        connected = false
        // Snapshot callbacks for this session: emit used to read
        // the CURRENT onMessage/onStatus properties, which a room
        // switch rebinds to the new room's closures -- an old poll
        // slipping past its gen check landed with new-room identity.
        val sessionOnMessage = onMessage
        val sessionOnStatus = onStatus
        Log.i(TAG, "danmaku connecting site=douyin transport=im-fetch " +
            "roomIdLen=${args.roomId.length} cookiePresent=${args.cookie.isNotEmpty()} " +
            "userIdLen=${this.args!!.userId.length}")
        scheduleNext(gen, 0L, sessionOnMessage, sessionOnStatus)
    }

    @Synchronized fun stop() {
        stopped = true
        generation++
        task?.cancel(false); task = null
        activeCall?.cancel(); activeCall = null
        observedMethods.clear()
    }

    private fun anonymousUserId(): String {
        val random = SecureRandom()
        val first = '7' + (3 + random.nextInt(7)).toString()
        return first + (0 until 17).joinToString("") { random.nextInt(10).toString() }
    }

    private fun scheduleNext(
        gen: Int, delayMs: Long,
        sessionOnMessage: ((DanmakuMessage) -> Unit)?,
        sessionOnStatus: ((String) -> Unit)?,
    ) {
        if (stopped || gen != generation) return
        task = scheduler.schedule({
            if (!stopped && gen == generation) {
                val nextDelay = runCatching {
                    poll(gen, sessionOnMessage, sessionOnStatus) }
                    .onFailure {
                        // Old room's cancelled poll must not inflate
                        // the new room's backoff streak.
                        if (gen == generation) failStreak++
                        lastRttMs = -1
                        Log.w(TAG, "douyin danmaku poll failed streak=$failStreak err=${it.message}")
                        if (!stopped && gen == generation) sessionOnStatus?.invoke("弹幕重连中…")
                    }.getOrElse { DanmakuReconnectPolicy.backoffMs(failStreak - 1) }
                scheduleNext(gen, nextDelay, sessionOnMessage, sessionOnStatus)
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun poll(
        gen: Int,
        sessionOnMessage: ((DanmakuMessage) -> Unit)?,
        sessionOnStatus: ((String) -> Unit)?,
    ): Long {
        val a = args ?: return DEFAULT_INTERVAL_MS
        val req = Request.Builder().url(fetchUrl(a))
            .header("User-Agent", UA)
            .header("Referer", "https://live.douyin.com/${a.webRid}")
            .header("Accept", "*/*")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .apply { if (a.cookie.isNotEmpty()) header("Cookie", a.cookie) }
            .build()
        val startedAt = System.currentTimeMillis()
        withCancellableCall(req, gen) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val bytes = resp.body.bytes()
            val setCookies = resp.headers("set-cookie")
                .map { it.substringBefore(';') }
                .filter { it.startsWith("ttwid=") || it.startsWith("UIFID_TEMP=") || it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
            if (setCookies.isNotEmpty() && !stopped && gen == generation) {
                // Merge into the CURRENT args: writing a.copy back
                // after a room switch resurrected the old room's
                // roomId/webRid under the new generation.
                args = args?.let { it.copy(cookie = CookieMergePolicy.merge(it.cookie, setCookies)) }
                Log.i(TAG, "douyin danmaku cookie updated from im/fetch " +
                    "names=" + setCookies.map { it.substringBefore('=') })
            }
            if (bytes.isNotEmpty() && bytes[0] == '{'.code.toByte()) {
                // Empty JSON ({"data":[],"status_code":0}) is the
                // no-ttwid answer, verified live 2026-12-20:
                // bootstrap an anonymous ttwid and retry at once
                // instead of decode-failing forever.
                val fresh = bootstrapCookie(a.webRid, gen)
                Log.w(TAG, "douyin danmaku empty json, cookie bootstrap " +
                    "present=${fresh.contains("ttwid=")}")
                // Only a bootstrap that actually carries ttwid may
                // merge; a nonce-only answer used to wipe the old
                // cookie and keep the empty-JSON loop going.
                if (CookieMergePolicy.hasTtwid(fresh) && !stopped && gen == generation)
                    args = args?.let { it.copy(cookie = CookieMergePolicy.merge(it.cookie, fresh.split(';'))) }
                throw IllegalStateException("empty json, cookie refreshed")
            }
            if (stopped || gen != generation) return DEFAULT_INTERVAL_MS
            val result = runCatching { decodeResponse(bytes, a.roomId) }
                .onFailure {
                    Log.w(TAG, "douyin danmaku decode failed bytes=${bytes.size} " +
                        "head=" + bytes.take(16).joinToString("") { b -> "%02x".format(b) } +
                        " err=${it.message}")
                }.getOrThrow()
            // Decode took time: a room switch during it must not
            // let this poll commit cursor/fetchRule/streaks into
            // the new room's session state.
            if (stopped || gen != generation) return DEFAULT_INTERVAL_MS
            lastRttMs = System.currentTimeMillis() - startedAt
            // Official: fetch_rule stays 1 (Socket) until a
            // response fetch_type=Socket, then 2
            // (PollingWhenSocketConnecting) while upgrading.
            if (result.fetchType == 1L) fetchRule = 2
            if (result.cursor.isNotEmpty()) cursor = result.cursor
            if (result.internalExt.isNotEmpty()) internalExt = result.internalExt
            // A success after failures re-announces connected:
            // connected was never cleared on failure, so the
            // status stayed "弹幕重连中…" for the whole room
            // after a single failed poll.
            val recovered = DanmakuReconnectPolicy
                .pollRecoveredStatus(connected, failStreak)
            failStreak = 0
            pollCount++
            if (recovered) {
                connected = true
                Log.i(TAG, "danmaku_connected site=douyin transport=im-fetch")
                sessionOnStatus?.invoke("抖音弹幕已连接")
            }
            // receivedCount already includes this whole batch
            // (incremented in decode): check threshold crossing,
            // not equality, or a busy first batch skips count=1.
            val batchBefore = receivedCount - result.messages.size
            if (DanmakuReconnectPolicy.crossedReceivedThreshold(
                    batchBefore.toLong(), receivedCount.toLong()))
                Log.i(TAG, "danmaku_received site=douyin count=$receivedCount")
            for (message in result.messages) {
                if (stopped || gen != generation) break
                sessionOnMessage?.invoke(message)
            }
            for (m in lastNewMethods) Log.i(TAG, "douyin danmaku method=$m")
            if (pollCount == 1 || pollCount % 20 == 0 || result.messages.isNotEmpty())
                Log.i(TAG, "douyin danmaku poll messages=${result.messages.size} " +
                    "bytes=${bytes.size} interval=${result.intervalMs}")
            return result.intervalMs
        }
    }

    private fun bootstrapCookie(webRid: String, gen: Int): String {
        fun collect(head: Boolean): String {
            val builder = Request.Builder().url("https://live.douyin.com/$webRid")
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
            if (head) builder.head()
            return runCatching {
                withCancellableCall(builder.build(), gen) { resp ->
                    resp.headers("set-cookie")
                        .map { it.substringBefore(';') }
                        .filter { it.startsWith("ttwid=") || it.startsWith("UIFID_TEMP=") || it.startsWith("__ac_nonce=") || it.startsWith("msToken=") }
                        .joinToString("; ")
                }
            }.getOrDefault("")
        }
        val fromHead = collect(head = true)
        return if (fromHead.contains("ttwid=")) fromHead else collect(head = false)
    }

    internal fun fetchUrlForTest(a: DouyinDanmakuArgs): String = fetchUrl(a)

    private fun fetchUrl(a: DouyinDanmakuArgs): String {
        // Parameter set mirrors the official im SDK polling
        // driver (douyin_live bundle): startProps + props +
        // common browser params + getQuery fields. Extras the
        // socket form uses (compress/host/debug/heartbeat...)
        // are not sent by official polling.
        val params = linkedMapOf(
            "resp_content_type" to "protobuf",
            "did_rule" to "3",
            "aid" to "6383",
            "live_id" to "1",
            "app_name" to "douyin_web",
            "endpoint" to "live_pc",
            "support_wrds" to "1",
            "user_unique_id" to a.userId,
            "device_platform" to "web",
            "cookie_enabled" to "true",
            "screen_width" to "1920",
            "screen_height" to "1080",
            "browser_language" to "zh-CN",
            "browser_platform" to "Win32",
            "browser_name" to "Mozilla",
            "browser_version" to
                "5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36",
            "browser_online" to "true",
            "tz_name" to "Asia/Shanghai",
            "identity" to "audience",
            "room_id" to a.roomId,
            "need_persist_msg_count" to "15",
            "insert_task_id" to "",
            "live_reason" to "",
            "version_code" to "180800",
            "fetch_rule" to fetchRule.toString(),
            "last_rtt" to lastRttMs.toString(),
            "cursor" to cursor,
            "internal_ext" to internalExt,
        )
        val query = params.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "https://live.douyin.com/webcast/im/fetch/?$query"
    }

    internal data class FetchResult(
        val messages: List<DanmakuMessage>,
        val cursor: String,
        val internalExt: String,
        val intervalMs: Long,
        val fetchType: Long = 0,
    )

    internal fun decodeResponseForTest(data: ByteArray, expectedRoomId: String): FetchResult =
        decodeResponse(data, expectedRoomId)

    internal fun decodeForTest(data: ByteArray, expectedRoomId: String): List<DanmakuMessage> =
        decodeFrame(data, expectedRoomId)

    /** PushFrame wrapper (socket form), kept for the frame test. */
    private fun decodeFrame(data: ByteArray, expectedRoomId: String): List<DanmakuMessage> {
        val frame = ProtoReader(data)
        var encoding = ""
        var payload = ByteArray(0)
        while (frame.hasMore()) {
            val (field, wire) = frame.readTag() ?: break
            when (field) {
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
        return decodeResponse(decompressed, expectedRoomId).messages
    }

    /**
     * Response protobuf: 1=messages, 2=cursor, 3=fetch_interval,
     * 5=internal_ext (field numbers verified against the live
     * unsigned im/fetch response 2026-12-20).
     */
    private fun decodeResponse(data: ByteArray, expectedRoomId: String): FetchResult {
        val messages = mutableListOf<DanmakuMessage>()
        val envelopes = mutableListOf<Envelope>()
        var newCursor = ""
        var newInternalExt = ""
        var intervalMs = DEFAULT_INTERVAL_MS
        var fetchType = 0L
        val response = ProtoReader(data)
        while (response.hasMore()) {
            val (field, wire) = response.readTag() ?: break
            when (field) {
                1 -> runCatching {
                    parseMessage(ProtoReader(response.readBytes()))
                }.getOrNull()?.let(envelopes::add)
                // One malformed envelope must not poison the batch:
                // decode failing before cursor update re-polled the
                // same cursor forever and showed nothing.
                2 -> newCursor = response.readString()
                3 -> intervalMs = response.readVarint().coerceIn(1_000L, 10_000L)
                5 -> newInternalExt = response.readString()
                7 -> fetchType = response.readVarint()
                else -> response.skip(wire)
            }
        }
        val before = observedMethods.toSet()
        for (envelope in envelopes) {
            observedMethods.add(envelope.method)
            if (envelope.method == "WebcastChatMessage") {
                // One malformed chat must not kill the whole
                // batch (emulator smoke hit unsupported wire
                // type 3 inside a message and lost every poll).
                runCatching {
                    parseChat(envelope.payload, envelope.msgId, expectedRoomId)
                }.getOrNull()?.let(messages::add)
            }
        }
        // Log here, not in decode: unit tests run on the JVM where
        // android.util.Log is a throwing stub. decodeResponse is
        // called from poll (device) and tests; guard by only
        // logging when methods actually changed is not enough, so
        // keep the log in poll path via observedMethods diff.
        lastNewMethods = observedMethods - before
        return FetchResult(messages, newCursor, newInternalExt, intervalMs, fetchType)
    }

    @Volatile private var lastNewMethods: Set<String> = emptySet()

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

    private fun isGzip(encoding: String, payload: ByteArray): Boolean =
        encoding.equals("gzip", ignoreCase = true) ||
            payload.size >= 2 && payload[0] == 0x1F.toByte() && payload[1] == 0x8B.toByte()

    private data class Envelope(val method: String, val payload: ByteArray, val msgId: Long)

    internal companion object {
        const val TAG = "PureLiveNative"
        const val DEFAULT_INTERVAL_MS = 2_000L
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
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
            // Start-group: skip fields until the matching
            // end-group tag; live payloads carry group fields
            // in some rooms and throwing lost the whole batch.
            3 -> {
                while (hasMore()) {
                    val (_, innerWire) = readTag() ?: break
                    if (innerWire == 4) break
                    skip(innerWire)
                }
            }
            4 -> Unit
            else -> throw IllegalStateException("unsupported wire type $wire")
        }
    }
}
