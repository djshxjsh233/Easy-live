package com.muse.purelive

import android.app.PictureInPictureParams
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.muse.purelive.danmaku.BilibiliDanmaku
import com.muse.purelive.danmaku.DouyuDanmaku
import com.muse.purelive.danmaku.HuyaDanmaku
import com.muse.purelive.danmaku.KuaishouDanmaku
import com.muse.purelive.danmaku.DouyinDanmaku
import com.muse.purelive.danmaku.DouyinDanmakuArgs
import com.muse.purelive.danmaku.DanmakuMessage
import com.muse.purelive.danmaku.DanmakuQueuePolicy
import com.muse.purelive.danmaku.DanmakuReconnectPolicy
import com.muse.purelive.player.CodecKernelPolicy
import com.muse.purelive.player.LineLeasePolicy
import com.muse.purelive.player.LinePolicy
import com.muse.purelive.player.LongPlayPolicy
import com.muse.purelive.player.LivePlayer
import com.muse.purelive.site.Bilibili
import com.muse.purelive.site.Douyin
import com.muse.purelive.site.DouyinQualityLadder
import com.muse.purelive.site.Douyu
import com.muse.purelive.site.Huya
import com.muse.purelive.site.Kuaishou
import com.muse.purelive.site.QualityOption
import com.muse.purelive.player.PlaybackService
import com.muse.purelive.site.LiveRoom
import com.muse.purelive.data.AppSettings
import com.muse.purelive.ui.SettingsNavPolicy
import com.muse.purelive.ui.SettingsSection
import com.muse.purelive.data.DanmakuSettings
import com.muse.purelive.data.DanmakuSettingsPolicy
import com.muse.purelive.data.DanmakuShieldPolicy
import com.muse.purelive.data.SearchHistoryEntry
import com.muse.purelive.data.SearchHistoryPolicy
import com.muse.purelive.data.ThemeMode
import com.muse.purelive.data.ThemeModePolicy
import com.muse.purelive.data.PlayerKernel
import com.muse.purelive.data.PlayerKernelPolicy
import com.muse.purelive.data.PlaybackEngine
import com.muse.purelive.data.PreferResolutionPolicy
import com.muse.purelive.data.QualityKeepPolicy
import com.muse.purelive.data.Favorites
import com.muse.purelive.data.SavedRoom
import com.muse.purelive.data.SavedRoomPolicy
import com.muse.purelive.player.MpvEngine
import com.muse.purelive.player.MpvIdlePolicy
import com.muse.purelive.player.MpvStallPolicy
import com.muse.purelive.player.MpvResumePolicy
import com.muse.purelive.player.RefreshIntentPolicy
import com.muse.purelive.player.ReconnectPolicy
import com.muse.purelive.player.MpvAudioFocus
import com.muse.purelive.player.MpvAudioFocusPolicy
import com.muse.purelive.player.MpvSessionPlayer
import com.muse.purelive.player.MpvSessionPolicy
import com.muse.purelive.player.MpvSurface
import com.muse.purelive.player.VideoFitMode
import com.muse.purelive.player.VideoFitPolicy
import com.muse.purelive.player.StartBudgetPolicy
import com.muse.purelive.site.RoomList
import com.muse.purelive.site.RoomSummary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.muse.purelive.ui.ListPagingPolicy
import com.muse.purelive.ui.NotificationPermissionPolicy
import com.muse.purelive.ui.SearchSessionPolicy
import com.muse.purelive.ui.BannerPolicy
import com.muse.purelive.ui.PlaybackBannerPolicy
import com.muse.purelive.ui.StatusBannerPolicy
import com.muse.purelive.ui.SmokeHookPolicy
import com.muse.purelive.ui.AvatarInitialPolicy
import com.muse.purelive.ui.ViewersPolicy
import com.muse.purelive.ui.ErrorMessagePolicy
import com.muse.purelive.ui.PlayerControlsPolicy
import com.muse.purelive.ui.DanmakuFollowPolicy
import com.muse.purelive.ui.ImageUrlPolicy
import com.muse.purelive.site.RoomSearch
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.muse.purelive.site.Categories
import com.muse.purelive.site.LiveCategory
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MainActivity : ComponentActivity() {
    var pipPlayer: LivePlayer? = null
    var pipVideoWidth = 16
    var pipVideoHeight = 9
    private var stoppedAtMs = 0L
    // Compose reads this to show only the video surface in PiP instead
    // of shrinking the whole app (lists, bottom nav) into the window.
    val inPip = mutableStateOf(false)
    // libmpv has no LivePlayer to ask; Compose mirrors its playing
    // state here so leaving the app in libmpv mode enters PiP too.
    var mpvPlaying = false
    // Compose injects the mpv engine so onStop can tell it the
    // activity stopped: a first-ever background switch to libmpv
    // has no surface and no detach, and must load audio-only
    // instead of parking silent in pending (MpvLoadPolicy).
    var mpvEngineRef: MpvEngine? = null
    // Compose injects the one play/pause toggle (same routing as
    // the icon bar / notification) for the PiP RemoteAction, and
    // mirrors the playing state so the PiP button icon and the
    // aspect ratio stay current instead of freezing at entry.
    var pipTogglePlay: (() -> Unit)? = null
    // Compose injects the libmpv foreground focus re-request (the
    // focus controller lives in composition): onResume asks again
    // after a permanent loss, like Media3's noteForeground.
    var mpvForegroundFocus: (() -> Unit)? = null
    var pipIsPlaying = false
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PIP_TOGGLE_ACTION) {
                android.util.Log.i("PureLiveNative", "pipRemoteAction toggle")
                pipTogglePlay?.invoke()
            }
        }
    }
    private var pipReceiverRegistered = false

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            display?.rotation else @Suppress("DEPRECATION") windowManager.defaultDisplay.rotation
        android.util.Log.i("PureLiveNative",
            "configChanged orientation=${newConfig.orientation} rotation=$rotation " +
                "requestedOrientation=$requestedOrientation")
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        android.util.Log.i("PureLiveNative", "pip mode=$isInPictureInPictureMode")
    }

    override fun onStop() {
        super.onStop()
        // Monotonic clock: wall-clock jumps (NTP/timezone) must not
        // fake or erase a long background stay.
        stoppedAtMs = SystemClock.elapsedRealtime()
        pipPlayer?.foreground = false
        mpvEngineRef?.noteActivityStopped()
    }

    override fun onResume() {
        super.onResume()
        mpvEngineRef?.noteActivityStarted()
        mpvForegroundFocus?.invoke()
        pipPlayer?.noteForeground()
        if (stoppedAtMs > 0L) {
            pipPlayer?.resumeFromBackground(SystemClock.elapsedRealtime() - stoppedAtMs)
            stoppedAtMs = 0L
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            val filter = IntentFilter(PIP_TOGGLE_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                registerReceiver(pipReceiver, filter, RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(pipReceiver, filter)
            pipReceiverRegistered = true
        }.onFailure {
            android.util.Log.w("PureLiveNative", "pip receiver register failed", it)
        }
        // Smoke extras only in debuggable builds: in release any
        // other app could persist settings / force-play a URL.
        val smoke = SmokeHookPolicy.enabled(
            (applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        val src = if (smoke) intent else null
        val autoPlayUrl = src?.getStringExtra("auto_play_url")
        val site = src?.getStringExtra("site")
        val autoFirst = src?.getBooleanExtra("auto_first_room", false) ?: false
        val autoIndex = src?.getIntExtra("auto_room_index", 0) ?: 0
        val autoRoomId = src?.getStringExtra("auto_room_id")
        val initialTab = src?.getIntExtra("tab", 1) ?: 1
        val autoSearchTest = src?.getBooleanExtra("auto_search_test", false) ?: false
        val showDanmakuSettings = src?.getBooleanExtra("show_danmaku_settings", false) ?: false
        val themeModeExtra = src?.getStringExtra("theme_mode")
        val playerKernelExtra = src?.getStringExtra("player_kernel")
        val openSearch = src?.getBooleanExtra("open_search", false) ?: false
        val recordSearchExtra = src?.getStringExtra("record_keyword")?.let {
            (src?.getStringExtra("record_site") ?: "哔哩哔哩") + "|" + it }
        val shieldAddExtra = src?.getStringExtra("shield_add")
        val shieldProbeExtra = src?.getStringExtra("shield_probe")
        val shieldProbePassExtra = src?.getStringExtra("shield_probe_pass")
        val preferResolutionExtra = src?.getStringExtra("prefer_resolution")
        val preferResolutionCellularExtra =
            src?.getStringExtra("prefer_resolution_cellular")
        val videoFitExtra = src?.getStringExtra("video_fit")
        val autoFullscreen = src?.getBooleanExtra("auto_fullscreen", false) ?: false
        val openHistory = src?.getBooleanExtra("open_history", false) ?: false
        setContent { App(autoPlayUrl, site, autoFirst, initialTab, autoIndex, inPip.value,
            autoSearchTest, showDanmakuSettings, themeModeExtra, openSearch, recordSearchExtra,
            playerKernelExtra,
            shieldAddExtra, shieldProbeExtra, shieldProbePassExtra, autoFullscreen, openHistory,
            preferResolutionExtra, preferResolutionCellularExtra, autoRoomId,
            videoFitExtra) }
    }

    override fun onDestroy() {
        if (pipReceiverRegistered) {
            pipReceiverRegistered = false
            runCatching { unregisterReceiver(pipReceiver) }
        }
        super.onDestroy()
    }

    /** Aspect + play/pause RemoteAction (+ auto-enter on API 31+
     *  while playback is wanted, matching onUserLeaveHint). */
    fun buildPipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val (w, h) = com.muse.purelive.player.PipPolicy
            .aspect(pipVideoWidth, pipVideoHeight)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
        val pending = PendingIntent.getBroadcast(
            this, 0, Intent(PIP_TOGGLE_ACTION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val action = RemoteAction(
            Icon.createWithResource(this,
                if (pipIsPlaying) R.drawable.ic_pip_pause
                else R.drawable.ic_pip_play),
            if (pipIsPlaying) "暂停" else "播放",
            if (pipIsPlaying) "暂停" else "播放", pending)
        builder.setActions(listOf(action))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(
                pipPlayer?.wantsPlayback == true || mpvPlaying)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    /** Refresh PiP params after size/playing changes: entering
     *  while buffering used to freeze the 16:9 default ratio and
     *  a stale play/pause icon for the whole PiP session. */
    fun updatePipParams() {
        val params = buildPipParams() ?: return
        runCatching { setPictureInPictureParams(params) }
            .onFailure {
                android.util.Log.w("PureLiveNative", "updatePipParams failed", it)
            }
    }

    fun enterPip() {
        val params = buildPipParams() ?: return
        runCatching { enterPictureInPictureMode(params) }
            .onFailure {
                android.util.Log.w("PureLiveNative", "enterPip failed", it)
            }
    }

    companion object {
        const val PIP_TOGGLE_ACTION = "com.muse.purelive.PIP_TOGGLE"
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (com.muse.purelive.player.PipPolicy.shouldEnterOnLeave(
                pipPlayer?.wantsPlayback == true, mpvPlaying)) enterPip()
    }
}

@Composable
fun App(autoPlayUrl: String? = null, initialSite: String? = null, autoFirstRoom: Boolean = false, initialTab: Int = 1, autoRoomIndex: Int = 0, inPip: Boolean = false, autoSearchTest: Boolean = false, initialDanmakuSettings: Boolean = false, themeModeExtra: String? = null, openSearch: Boolean = false, recordSearchExtra: String? = null, playerKernelExtra: String? = null, shieldAddExtra: String? = null, shieldProbeExtra: String? = null, shieldProbePassExtra: String? = null, autoFullscreen: Boolean = false, openHistory: Boolean = false, preferResolutionExtra: String? = null, preferResolutionCellularExtra: String? = null, autoRoomId: String? = null, videoFitExtra: String? = null) {
    val context = LocalContext.current
    val player = remember { LivePlayer(context) }
    val mpv = remember { MpvEngine(context) }
    val favoritesStore = remember { Favorites(context) }
    val appSettings = remember { AppSettings(context) }
    var danmakuSettings by remember { mutableStateOf(appSettings.danmaku()) }
    // Bridges the enabled toggle to the engine stop/restart logic
    // defined further down (same ref-holder pattern as
    // requestRefreshRef): updateDanmakuSettings is the single
    // entry for the player chip and the settings switch alike.
    val danmakuEnabledRef =
        remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    fun updateDanmakuSettings(next: DanmakuSettings) {
        val wasEnabled = danmakuSettings.enabled
        danmakuSettings = DanmakuSettingsPolicy.normalize(next)
        appSettings.saveDanmaku(danmakuSettings)
        android.util.Log.i("PureLiveNative", "danmakuSettings $danmakuSettings")
        if (danmakuSettings.enabled != wasEnabled)
            danmakuEnabledRef.value?.invoke(danmakuSettings.enabled)
    }
    var showDanmakuSettings by remember { mutableStateOf(initialDanmakuSettings) }
    // Theme (pure_live: System/Light/Dark) + keyword search history.
    var themeMode by remember { mutableStateOf(appSettings.themeMode()) }
    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode; appSettings.saveThemeMode(mode)
        android.util.Log.i("PureLiveNative", "themeMode $mode")
    }
    // Player kernel (pure_live kernel settings): AUTO / Media3 / libmpv.
    // Holder state so one-time player callbacks always read the
    // current kernel, not the value at first composition.
    // Intent extra wins as the initial value too, so an auto-opened
    // room can never start on the previously persisted kernel
    // before the smoke-hook effect below persists the new one.
    val playerKernelState = remember { mutableStateOf(
        playerKernelExtra?.let { PlayerKernelPolicy.parse(it) }
            ?: appSettings.playerKernel()) }
    var playerKernel by playerKernelState
    fun updatePlayerKernel(kernel: PlayerKernel) {
        playerKernel = kernel; appSettings.savePlayerKernel(kernel)
        android.util.Log.i("PureLiveNative",
            "kernel=${PlayerKernelPolicy.logName(kernel)} playerKernel=$kernel")
    }
    // Picture ratio mode (original videoFit): player-panel cycle
    // button + settings sub-page, persisted, applied immediately
    // to the playing surface. Extra wins as initial value like the
    // kernel extra, so smoke rooms open in the requested mode.
    var videoFit by remember { mutableStateOf(
        videoFitExtra?.let { VideoFitPolicy.parse(it) }
            ?: appSettings.videoFit()) }
    fun updateVideoFit(mode: VideoFitMode) {
        videoFit = mode; appSettings.saveVideoFit(mode)
        android.util.Log.i("PureLiveNative",
            "videoFit mode=$mode label=${VideoFitPolicy.label(mode)}")
    }
    // Preferred resolution on entering a room (original
    // preferResolution Wi-Fi / preferResolutionCellular), default
    // 原画 = previous always-highest behaviour. Holder state so
    // room-open callbacks read the current value.
    val preferResolutionState = remember { mutableStateOf(
        preferResolutionExtra?.let { PreferResolutionPolicy.normalize(it) }
            ?: appSettings.preferResolution(cellular = false)) }
    var preferResolution by preferResolutionState
    val preferResolutionCellularState = remember { mutableStateOf(
        preferResolutionCellularExtra?.let { PreferResolutionPolicy.normalize(it) }
            ?: appSettings.preferResolution(cellular = true)) }
    var preferResolutionCellular by preferResolutionCellularState
    fun updatePreferResolution(cellular: Boolean, value: String) {
        val v = PreferResolutionPolicy.normalize(value)
        if (cellular) preferResolutionCellular = v else preferResolution = v
        appSettings.savePreferResolution(cellular, v)
        android.util.Log.i("PureLiveNative",
            "preferResolution cellular=$cellular value=$v")
    }
    /** Preference for the network actually in use right now. */
    fun currentPreferResolution(): Pair<Boolean, String> {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val cellular = PreferResolutionPolicy.useCellular(
            hasCellular = caps?.hasTransport(
                android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true,
            hasWifi = caps?.hasTransport(
                android.net.NetworkCapabilities.TRANSPORT_WIFI) == true)
        return cellular to if (cellular) preferResolutionCellularState.value
            else preferResolutionState.value
    }
    /** Quality a freshly opened room starts on, per preference. */
    fun preferredQuality(
        qualities: List<QualityOption>, site: String? = null,
    ): QualityOption? {
        // A quality with no usable urls must never be picked: it
        // started nothing and left a silent black screen instead of
        // falling back to the room's stream list.
        val usable = qualities.filter {
            LinePolicy.cleanUrls(it.urls).isNotEmpty() }
        if (usable.isEmpty()) return null
        val (cellular, prefer) = currentPreferResolution()
        var idx = PreferResolutionPolicy.pickIndex(usable.map { it.label }, prefer)
        // Douyin entry cap (measured 2026-12-27): FULL_HD1 is
        // 1080p60 ~8Mbps and a stored 原画 preference started
        // every room on it; cap the entry pick at HD1/超清.
        // The stored preference itself is untouched (other sites
        // keep it, manual in-room selection still reaches 蓝光,
        // refresh keeps a manual pick).
        if (site == "斗鱼") {
            // Douyu entry cap (measured 2026-12-28): origin is
            // 8-12Mbps in big rooms; cap entry at the ~4M tier
            // when a real mid tier exists. Stored preference
            // untouched, manual selection reaches origin.
            val capIdx = com.muse.purelive.site.DouyuQualityPolicy
                .cappedDefaultIndex(usable)
            if (capIdx >= 0 && idx < capIdx) {
                android.util.Log.i("PureLiveNative",
                    "douyuDefaultCap prefer=$prefer " +
                        "from=${usable[idx].label} to=${usable[capIdx].label}")
                idx = capIdx
            }
        }
        if (site == "抖音") {
            val capIdx = DouyinQualityLadder.cappedDefaultIndex(usable)
            if (capIdx >= 0 && idx < capIdx) {
                android.util.Log.i("PureLiveNative",
                    "douyinDefaultCap prefer=$prefer " +
                        "from=${usable[idx].label} to=${usable[capIdx].label}")
                idx = capIdx
            }
        }
        val picked = usable[idx]
        android.util.Log.i("PureLiveNative",
            "preferQuality network=${if (cellular) "cellular" else "wifi"} " +
                "prefer=$prefer picked=${picked.label} index=$idx " +
                "available=${usable.map { it.label }}")
        return picked
    }
    var searchHistory by remember { mutableStateOf(appSettings.searchHistory()) }
    fun recordSearch(site: String, keyword: String) {
        searchHistory = SearchHistoryPolicy.record(searchHistory, site, keyword)
        appSettings.saveSearchHistory(searchHistory)
        android.util.Log.i("PureLiveNative", "searchHistory size=${searchHistory.size}")
    }
    // Danmaku shield keywords (pure_live shieldList). Holder state so
    // the danmaku callback always reads the current list.
    val shieldWordsState = remember { mutableStateOf(appSettings.shieldWords()) }
    var shieldWords by shieldWordsState
    // Atomic: the shield check runs on engine threads before
    // enqueue (see submitDanmaku), not only on main.
    val shieldFilteredCount = remember { AtomicInteger(0) }
    fun updateShieldWords(next: List<String>) {
        shieldWords = DanmakuShieldPolicy.normalize(next)
        appSettings.saveShieldWords(shieldWords)
        android.util.Log.i("PureLiveNative",
            "shieldWords size=${shieldWords.size} words=$shieldWords")
    }
    // Room shown in the player info bar (pure_live player header).
    var currentRoomInfo by remember { mutableStateOf<SavedRoom?>(null) }
    var currentAvatar by remember { mutableStateOf<String?>(null) }
    val useMpvState = remember { mutableStateOf(false) }
    var useMpv by useMpvState
    // libmpv user play intent, separate from mpv.paused: an audio
    // focus transient pause flips mpv.paused but must not rewrite
    // intent (refresh/recovery/icon read intent, gain resumes).
    val mpvUserWantsPlay = remember { mutableStateOf(false) }
    val mpvAudioFocus = remember { MpvAudioFocus(context) }
    val mpvSessionPlayer = remember { MpvSessionPlayer() }
    // Bumped on every libmpv (re)start. The idle-poll effect keys
    // on it: keying only on (useMpv, currentLines) never restarted
    // the poll after an idle recovery whose refreshed lines equal
    // the old list (or a fallback retrying the retained lines),
    // so a second all-lines-dead sat black with no recovery.
    var mpvSession by remember { mutableIntStateOf(0) }
    var engineNote by remember { mutableStateOf<String?>(null) }
    // True only while libmpv runs because the start line was
    // FLV+HEVC (CodecKernelPolicy override), not user kernel or
    // all-lines-failed fallback: only then does mpv auto-advancing
    // to an ordinary line restore the user's kernel.
    var mpvForcedByCodec by remember { mutableStateOf(false) }
    var codecRestores by remember { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(favoritesStore.favorites()) }
    var history by remember { mutableStateOf(favoritesStore.history()) }
    // Clearing history must win over a room open already in
    // flight: its completion otherwise wrote the room straight
    // back into the just-cleared history.
    val historyEpoch = remember { mutableIntStateOf(0) }
    // Same guard per room: deleting one history entry while its
    // open is in flight must win over the completion writing it
    // back (clear-all already had the global epoch above).
    val historyRemovalEpochs = remember {
        mutableStateOf<Map<Pair<String, String>, Int>>(emptyMap()) }
    val danmaku = remember { BilibiliDanmaku() }
    val douyuDanmaku = remember { DouyuDanmaku() }
    val huyaDanmaku = remember { HuyaDanmaku() }
    val kuaishouDanmaku = remember { KuaishouDanmaku() }
    val douyinDanmaku = remember { DouyinDanmaku() }
    var error by remember { mutableStateOf<String?>(null) }
    var showPlayer by remember { mutableStateOf(!autoPlayUrl.isNullOrBlank()) }
    // POST_NOTIFICATIONS was declared but never requested: on
    // Android 13+ the media notification silently never showed, and
    // after swiping the task away (playback keeps going) there was
    // no notification left to stop it from. Ask once, on first room
    // open; denial is respected, Settings links to the system page.
    // Smoke/auto runs never get the dialog over their screenshots.
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        android.util.Log.i("PureLiveNative", "notificationPermission granted=$granted")
    }
    LaunchedEffect(showPlayer) {
        if (!showPlayer) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val autoTest = !autoPlayUrl.isNullOrBlank() || autoFirstRoom ||
            !autoRoomId.isNullOrBlank() || autoSearchTest
        if (NotificationPermissionPolicy.shouldRequest(
                Build.VERSION.SDK_INT, granted,
                appSettings.notificationAsked(), autoTest)) {
            appSettings.saveNotificationAsked()
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Decoded video size drives portrait/landscape fullscreen and the
    // player box aspect; reset per room so a vertical douyin room
    // never inherits the previous room's landscape shape.
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    // Server-declared size of the selected tier (douyin resolution /
    // kuaishou landscape flag): frames the box before the first
    // frame so a portrait room never opens 16:9 then jumps tall.
    // A plausible decoder size replaces it (StreamGeometryPolicy).
    var hintWidth by remember { mutableIntStateOf(0) }
    var hintHeight by remember { mutableIntStateOf(0) }
    fun setGeometryHint(q: QualityOption?, where: String) {
        hintWidth = q?.width ?: 0; hintHeight = q?.height ?: 0
        android.util.Log.i("PureLiveNative",
            "geometryHint where=$where hint=${hintWidth}x$hintHeight " +
                "quality=${q?.label}")
    }
    var isPlayingUi by remember { mutableStateOf(false) }
    /** Icon state writes all go through here so a field log proves
     *  which path flipped the icon to ▶ (tag per write site). */
    fun setPlayingUi(value: Boolean, tag: String) {
        if (!value || isPlayingUi != value) android.util.Log.i(
            "PureLiveNative", "isPlayingUi=$value tag=$tag useMpv=$useMpv")
        isPlayingUi = value
    }

    var danmakuMessages by remember { mutableStateOf<List<DanmakuMessage>>(emptyList()) }
    // Single entry point for every danmaku message: shield filtering
    // happens here, before the message can reach the flying overlay
    // or the scrolling list below the player.
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    // One monotonic id sequence for every site's danmaku. Each
    // engine counts from 0 on its own, so after watching a bilibili
    // room (ids in the hundreds) a huya/kuaishou room's ids restart
    // near 1 and FlyingDanmaku's "id > lastSeen" fresh check drops
    // every flying message until the counter catches up. Reassign
    // ids here, at the single entry point, serialized on main.
    val danmakuSeq = remember { mutableLongStateOf(0L) }
    // Per-session displayed count + site, so smoke evidence can be
    // attributed to douyin/kuaishou instead of process-first only.
    val danmakuDisplayed = remember { mutableLongStateOf(0L) }
    val danmakuSite = remember { mutableStateOf("") }
    // Session guard for danmaku: stopAllDanmaku bumps this, so a
    // message/status already queued on the main thread for the
    // previous room is dropped instead of landing in the new room,
    // and a slow Bilibili credential fetch cannot start its danmaku
    // over the room the user switched to.
    val danmakuGen = remember { mutableStateOf(0) }
    // Terminal danmaku failure (auth/credential budget exhausted):
    // no engine is reconnecting, so a manual refresh must restart
    // danmaku instead of preserving the dead session forever.
    val danmakuDead = remember { mutableStateOf(false) }
    // Retained danmaku session for the open room (exactly one of
    // the two): toggling danmaku off stops the engine, toggling
    // back on restarts it for this room instead of only dropping
    // messages at the queue while polling/WS kept running.
    // Cleared when leaving the player so a settings toggle cannot
    // resurrect a previous room's engine.
    val danmakuSessionSite =
        remember { mutableStateOf<Pair<String, LiveRoom>?>(null) }
    val danmakuSessionSummary =
        remember { mutableStateOf<RoomSummary?>(null) }
    // libmpv terminal (all lines ended, no room to re-fetch): the
    // media session must report ENDED, not READY+playing forever.
    val mpvTerminal = remember { mutableStateOf(false) }
    // Bounded pending queue drained in batches on the main thread:
    // a busy room / reconnect burst used to post unboundedly, each
    // post copying the 100-message list and delaying input behind
    // stale danmaku. When full the OLDEST pending message is
    // evicted so the newest always lands (dropping new arrivals
    // froze the list on stale messages for the whole burst).
    val danmakuQueue = remember {
        ArrayDeque<Pair<DanmakuMessage, Int>>() }
    val danmakuDrainScheduled = remember { AtomicInteger(0) }
    val danmakuDropped = remember { AtomicInteger(0) }
    fun submitDanmaku(msg: DanmakuMessage, gen: Int = danmakuGen.value) {
        // Danmaku switched off: drop at the door instead of
        // queueing/rendering work nobody sees. The engine itself
        // is stopped by the toggle handler; this guard covers
        // messages already in flight when it stopped.
        if (!danmakuSettings.enabled) return
        // Shield + session checks before enqueue, on the caller's
        // thread: shielded/stale messages must not occupy queue
        // slots that real messages then get evicted for.
        if (!DanmakuReconnectPolicy.acceptsSession(gen, danmakuGen.value))
            return
        val hit = DanmakuShieldPolicy.matchedKeyword(
            msg.text, shieldWordsState.value)
        if (hit != null) {
            val count = shieldFilteredCount.incrementAndGet()
            android.util.Log.i("PureLiveNative",
                "shieldFiltered count=$count keyword=$hit")
            return
        }
        val evicted = synchronized(danmakuQueue) {
            DanmakuQueuePolicy.offer(danmakuQueue, msg to gen)
        }
        if (evicted > 0) {
            val dropped = danmakuDropped.addAndGet(evicted)
            if (dropped - evicted < 1 || dropped / 100 >
                (dropped - evicted) / 100)
                android.util.Log.i("PureLiveNative",
                    "danmakuQueueFull evictedOldest=$dropped")
        }
        if (danmakuDrainScheduled.compareAndSet(0, 1)) {
            mainHandler.post {
                danmakuDrainScheduled.set(0)
                val batch = synchronized(danmakuQueue) {
                    val out = danmakuQueue.toList()
                    danmakuQueue.clear()
                    out
                }
                val accepted = batch.filter { (_, g) ->
                    DanmakuReconnectPolicy.acceptsSession(
                        g, danmakuGen.value) }
                if (accepted.isEmpty()) return@post
                val withIds = accepted.map { (m, _) ->
                    danmakuSeq.longValue++
                    danmakuDisplayed.longValue++
                    if (danmakuDisplayed.longValue == 1L ||
                        danmakuDisplayed.longValue % 50L == 0L)
                        android.util.Log.i("PureLiveNative",
                            "danmaku_displayed site=${danmakuSite.value} " +
                                "count=${danmakuDisplayed.longValue}")
                    m.copy(id = danmakuSeq.longValue)
                }
                danmakuMessages =
                    (danmakuMessages + withIds).takeLast(100)
            }
        }
    }
    var danmakuStatus by remember { mutableStateOf<String?>(null) }
    var qualities by remember { mutableStateOf<List<QualityOption>>(emptyList()) }
    var qualityHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Selected quality tier id (QualityOption.effectiveId), not
    // label: same-label tiers must stay distinguishable.
    var selectedQuality by remember { mutableStateOf<String?>(null) }
    // Lines of the current quality (or the room's stream list when the
    // site has no quality ladder) and the line actually playing.
    // LivePlayer.onLineChanged is the source of truth for the index:
    // manual switch, automatic failover and re-fetch all report the
    // real line, so the selector never shows a fake one.
    var currentLines by remember { mutableStateOf<List<String>>(listOfNotNull(autoPlayUrl?.takeIf { it.isNotBlank() })) }
    // Server codec/format per current line, parallel to currentLines
    // (QualityOption.codecs/formats); empty = unknown, user kernel.
    var currentLineCodecs by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentLineFormats by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentLineIndex by remember { mutableIntStateOf(0) }
    val currentSite = remember { mutableStateOf<String?>(null) }
    val currentRoomId = remember { mutableStateOf<String?>(null) }
    val lastRefreshAt = remember { mutableStateOf(0L) }
    // Auto-refresh single-flight + failure backoff (LineLeasePolicy):
    // triggers used to bump an Int that a LaunchedEffect consumed
    // later -- in the background recomposition stalls, so the
    // refresh waited for foreground, coalesced with later bumps,
    // and re-read currentSite/currentRoomId at execution time
    // (wrong room / discarding the room the user just opened).
    // Triggers now call requestRefresh directly with the captured
    // site/room; the ref holder bridges callbacks registered
    // before playSiteRoom is defined (no forward references).
    val refreshInFlight = remember { mutableStateOf(false) }
    val refreshInFlightSince = remember { mutableStateOf(0L) }
    val refreshSeq = remember { mutableIntStateOf(0) }
    // Successful-refresh counter: a skipped one-shot retry
    // scheduled before another refresh succeeded is dropped
    // instead of restarting an already-recovered stream.
    val refreshSuccessSeq = remember { mutableIntStateOf(0) }
    // Manual line/quality switch (or room change) epoch: a
    // skipped one-shot retry scheduled before it is moot.
    val manualSwitchEpoch = remember { mutableIntStateOf(0) }
    val refreshFailures = remember { mutableIntStateOf(0) }
    val refreshNextAllowedAt = remember { mutableStateOf(0L) }
    val requestRefreshRef =
        remember { mutableStateOf<((String, String, String) -> Boolean)?>(null) }
    /** True when the refresh was admitted (started); false when
     *  backoff/single-flight skipped it. One-shot recoveries
     *  rely on the retry scheduled inside requestRefreshImpl. */
    fun requestRefresh(site: String, roomId: String, reason: String): Boolean {
        val fn = requestRefreshRef.value
        if (fn == null) {
            android.util.Log.w("PureLiveNative",
                "requestRefresh dropped (not wired) reason=$reason")
            return false
        }
        return fn(site, roomId, reason)
    }
    // True while a user-opened room fetch is in flight: shown as a
    // status note and cancellable with Back, so a slow fetch cannot
    // hijack the screen after the user has moved on.
    var openingRoom by remember { mutableStateOf(false) }
    // Lines retained while a fresh-line refresh runs: if the refresh
    // fetch itself fails, libmpv still gets these instead of the
    // player dying on a bare error with lines in hand.
    val pendingFallback = remember { mutableStateOf<Pair<List<String>, Map<String, String>>?>(null) }
    // Pause intent captured when a recovery path starts (lines died,
    // lease refresh, manual refresh): the re-fetch/mpv fallback that
    // follows must not un-pause a room the user paused.
    val recoveryAutoPlay = remember { mutableStateOf(true) }
    // Explicit play/pause toggle counter + the value at capture
    // time: a toggle after capture (pause then play during a
    // refresh fetch) makes the latest intent win (RefreshIntentPolicy).
    val toggleEpoch = remember { mutableIntStateOf(0) }
    val recoveryEpoch = remember { mutableIntStateOf(0) }
    // Consecutive mpv idle recoveries this room + last one: repeat
    // recoveries back off instead of spinning a re-fetch loop on
    // lines that die instantly (MpvIdlePolicy.recoverDelayMs).
    val mpvRecoveries = remember { mutableIntStateOf(0) }
    val mpvLeaseUrl = remember { mutableStateOf<String?>(null) }
    val mpvLeaseAt = remember { mutableStateOf(0L) }
    // Consecutive refresh recoveries without sustained playback;
    // caps the refresh loop so AUTO reaches libmpv (and MEDIA3
    // reaches its explicit error) instead of refreshing forever.
    val refreshRecoveries = remember { mutableIntStateOf(0) }
    val lastRefreshRecoveryAt = remember { mutableStateOf(0L) }
    // Last automatic quality downgrade (rebuffer storm), for the
    // LongPlayPolicy cooldown: smooth long play beats top tier,
    // but never flap tiers.
    val lastAutoDowngradeAt = remember { mutableStateOf(0L) }
    // Room that already used its one FLV-drop API re-fetch.
    val flvRefetchRoom = remember { mutableStateOf<String?>(null) }
    val mpvLastRecoverAt = remember { mutableStateOf(0L) }
    // Only the latest room request may apply; a slow earlier fetch must
    // not overwrite the room the user switched to afterwards.
    val playRequestGen = remember { mutableStateOf(0) }
    val activity = context as? MainActivity
    LaunchedEffect(player) {
        activity?.pipPlayer = player
        PlaybackService.activePlayerRef = player.exoPlayer
        runCatching {
            context.startService(Intent(context, PlaybackService::class.java))
        }
    }
    /** Room title/anchor both engines put on the media session. */
    fun currentMetadata(): Pair<String, String> {
        val info = currentRoomInfo
        return MpvSessionPolicy.metadata(info?.title, info?.nickname, info?.site)
    }
    /**
     * Point the media session at the engine actually sounding and
     * push room metadata + real pause state into it. During libmpv
     * playback the session used to stay on the stopped Media3
     * player: blank title, dead play/pause button.
     */
    fun syncPlaybackSession() {
        val (title, artist) = currentMetadata()
        player.setRoomMetadata(title, artist)
        mpvSessionPlayer.update(
            title, artist,
            hasMedia = MpvSessionPolicy.hasMedia(useMpv, currentLines.size),
            playWhenReady = MpvSessionPolicy.sessionPlayWhenReady(
                mpvUserWantsPlay.value, mpv.paused) &&
                !mpvTerminal.value,
            sessionState = MpvSessionPolicy.sessionState(
                useMpv, currentLines.size,
                terminal = mpvTerminal.value,
                recovering = refreshInFlight.value))
        PlaybackService.activePlayerRef =
            if (useMpv) mpvSessionPlayer else player.exoPlayer
        runCatching {
            context.startService(Intent(context, PlaybackService::class.java))
        }.onFailure {
            // Background engine switch: startService can throw;
            // log it instead of silently leaving the session bound
            // to the stopped engine with dead notification buttons.
            android.util.Log.w("PureLiveNative",
                "syncPlaybackSession startService failed useMpv=$useMpv", it)
        }
    }
    /** Leave libmpv: release its audio focus and restore volume so
     *  Media3's own focus handling starts clean. */
    fun deactivateMpvFocus() {
        mpvAudioFocus.deactivate()
        mpv.setVolumePercent(MpvAudioFocusPolicy.FULL_VOLUME_PERCENT)
        mpvUserWantsPlay.value = false
    }
    /** Explicit user play/pause on libmpv (icon or notification). */
    fun setMpvUserIntent(wants: Boolean) {
        // Explicit toggle supersedes the focus note: pause reset
        // the focus state and the next grant returns NONE, so the
        // note otherwise hung over healthy playback forever.
        if (engineNote?.startsWith("音频焦点") == true) engineNote = null
        toggleEpoch.intValue++
        mpvUserWantsPlay.value = wants
        setPlayingUi(wants, "mpvUserIntent")
        activity?.mpvPlaying = wants
        if (wants) {
            // Request first: delayed/failed focus pauses via the
            // focus callback and must not be unpaused right after.
            mpvAudioFocus.request()
            if (!mpvAudioFocus.playbackBlocked) mpv.setPaused(false)
        } else {
            mpvAudioFocus.userPaused()
            mpv.setPaused(true)
            mpv.setVolumePercent(MpvAudioFocusPolicy.FULL_VOLUME_PERCENT)
        }
        syncPlaybackSession()
    }
    /**
     * Single start path for every room/quality/line/url: the chosen
     * kernel decides the actual engine, and the log proves it
     * (kernel=auto|media3|mpv actualEngine=media3|mpv), except the
     * one auto-judged override: an FLV+HEVC start line forces
     * libmpv (CodecKernelPolicy, kernel_auto log line) because
     * Media3 black-screens on it; the stored kernel setting is
     * untouched, so the next ordinary line/room restores it. MPV starts
     * libmpv directly on the line list and stops Media3 so its
     * watchdogs/audio never run behind the mpv surface; AUTO and
     * MEDIA3 start Media3 exactly as before (AUTO may still fall
     * back later, MEDIA3 never does).
     */
    fun startPlayback(
        lines: List<String>, headers: Map<String, String>,
        startLine: Int, reason: String,
        autoPlay: Boolean = true,
        codecs: List<String> = emptyList(),
        formats: List<String> = emptyList(),
    ) {
        player.noteRoom("${currentSite.value}/${currentRoomId.value}")
        var lines = LinePolicy.cleanUrls(lines)
        var codecs = codecs; var formats = formats
        var startLine = startLine
        if (player.isStickyHls && lines.size > 1) {
            // Keep line/codec/format metadata aligned when this
            // viewing is stuck to HLS (player reorders too).
            val order = lines.indices.sortedBy {
                if (CodecKernelPolicy.containerOf(lines[it]) ==
                    CodecKernelPolicy.Container.HLS) 0 else 1 }
            lines = order.map { lines[it] }
            codecs = order.map { codecs.getOrElse(it) { "" } }
            formats = order.map { formats.getOrElse(it) { "" } }
            startLine = 0
            currentLines = lines; currentLineCodecs = codecs
            currentLineFormats = formats
        }
        if (lines.isEmpty()) {
            // No usable line: stop both engines and say so instead
            // of silently leaving the old/black picture up.
            deactivateMpvFocus()
            player.stop(); mpv.stop(); useMpv = false; mpvForcedByCodec = false
            engineNote = null; setPlayingUi(false, "startEmptyLines")
            error = "未取到播放线路"
            syncPlaybackSession()
            android.util.Log.i("PureLiveNative",
                "startPlayback emptyLines reason=$reason")
            return
        }
        // Metadata before the media item is built, or the session
        // notification keeps the previous room's title.
        val (metaTitle, metaArtist) = currentMetadata()
        player.setRoomMetadata(metaTitle, metaArtist)
        // Icon/keep-screen follow the new start's intent at once:
        // Media3 may not fire a playWhenReady change when the value
        // is unchanged from the previous room, leaving a stale icon.
        setPlayingUi(autoPlay, "startPlayback")
        // A fresh start (room/quality/line switch) supersedes the
        // previous failure banner instead of leaving it over video.
        error = null
        // Manual/fresh starts earn a fresh idle-recovery budget;
        // an automatic refresh keeps the backoff counting.
        if (StartBudgetPolicy.resetRecoveries(reason)) {
            mpvRecoveries.intValue = 0; refreshRecoveries.intValue = 0
        }
        if (StartBudgetPolicy.resetCodecRestores(reason)) codecRestores = 0
        val kernel = playerKernelState.value
        val line = LinePolicy.keepIndex(startLine, lines.size)
        // Auto-judge from the start line's server codec/container.
        val decision = CodecKernelPolicy.decideLine(
            kernel, lines[line],
            codecs.getOrElse(line) { "" }, formats.getOrElse(line) { "" })
        val engine = decision.engine
        currentLineIndex = line
        android.util.Log.i("PureLiveNative",
            CodecKernelPolicy.logLine(currentSite.value, decision))
        android.util.Log.i("PureLiveNative",
            "kernel=${PlayerKernelPolicy.logName(kernel)} " +
                "actualEngine=${if (engine == PlaybackEngine.MPV) "mpv" else "media3"} " +
                "reason=$reason lines=${lines.size} startLine=$line")
        if (engine == PlaybackEngine.MPV) {
            if (!mpv.available) {
                // Stop both engines like the empty-lines branch:
                // leaving the old line sounding under a paused icon
                // and the new quality/line label inverted the play
                // key (first tap paused the still-audible stream).
                deactivateMpvFocus()
                player.stop(); mpv.stop()
                useMpv = false; mpvForcedByCodec = false
                engineNote = null; setPlayingUi(false, "mpvUnavailable")
                syncPlaybackSession()
                error = if (decision.forcedMpv)
                    "该线路为 FLV+HEVC，Media3 无法解码且 libmpv 内核不可用"
                else "libmpv 内核不可用，请在设置里把播放器内核改成「自动」或「Media3」"
                android.util.Log.i("PureLiveNative", "kernel=mpv actualEngine=none mpvUnavailable")
                return
            }
            useMpv = true; mpvSession++; mpvForcedByCodec = decision.forcedMpv
            player.stop()
            engineNote = if (decision.forcedMpv)
                "FLV+HEVC 已自动切 libmpv 内核" else "libmpv 内核播放中"
            mpvUserWantsPlay.value = autoPlay
            if (autoPlay) mpvAudioFocus.request()
            else mpvAudioFocus.userPaused()
            // Delayed/failed focus loads paused; gain resumes via
            // the focus callback without touching user intent.
            val effectiveAutoPlay = autoPlay && !mpvAudioFocus.playbackBlocked
            mpvTerminal.value = false
            mpv.playUrls(lines, headers, line, effectiveAutoPlay)
            setPlayingUi(mpvUserWantsPlay.value, "startMpv")
            activity?.mpvPlaying = mpvUserWantsPlay.value
            syncPlaybackSession()
        } else {
            deactivateMpvFocus()
            useMpv = false; mpvForcedByCodec = false; mpv.stop(); engineNote = null
            player.playUrls(lines, headers, line, autoPlay)
            syncPlaybackSession()
        }
    }
    /** Current user play intent on whichever engine is on screen.
     *  Every restart path must pass this through: defaulting to
     *  autoPlay=true made a paused room sound again on quality/line
     *  switches and refreshes. */
    fun currentAutoPlay(): Boolean =
        // userIntent, not exo.playWhenReady: focus suppression and a
        // stopped engine both read false there and ANDed intent away.
        if (useMpv) mpvUserWantsPlay.value else player.userIntent
    /** Capture recovery intent + toggle epoch together. */
    fun captureRecoveryIntent() {
        recoveryAutoPlay.value = currentAutoPlay()
        recoveryEpoch.value = toggleEpoch.intValue
    }
    /** Standing banner is a terminal failure, not an info note:
     *  only then does re-picking the current quality/line reload. */
    fun terminalPlaybackError(): Boolean = error?.let {
        StatusBannerPolicy.classify(it) ==
            StatusBannerPolicy.Kind.TERMINAL } == true
    /** Engine terminal/idle state for reselect-reload decisions. */
    fun engineIdleOrEnded(): Boolean = if (useMpv)
        mpv.playlistPos() == -1
    else player.exoPlayer.playbackState == Player.STATE_IDLE ||
        player.exoPlayer.playbackState == Player.STATE_ENDED
    /**
     * Adopt a room's qualities/lines and start playback. A fresh room
     * starts at the preferred-resolution quality (original
     * preferResolution, default 原画 = highest), first line; a
     * re-fetch (refresh) keeps the selected quality (manual switch
     * included) and line index when the fresh list
     * still has them (original pure_live keep-line logic), so the UI
     * line stays the line actually playing after re-fetch.
     */
    fun playRoomLines(room: LiveRoom, isRefresh: Boolean, manualRefresh: Boolean = false) {
        // Position of the selected tier in the OLD ladder, for
        // the nearest-rung fallback if it vanishes on refresh.
        val previousQualityIndex = qualities.indexOfFirst {
            it.effectiveId == selectedQuality }
        qualities = room.qualities.filter {
            LinePolicy.cleanUrls(it.urls).isNotEmpty() }
        qualityHeaders = room.headers
        // Migrate a previously selected English sdk_key label
        // (ld/hd/origin…) to its Chinese tier after the ladder
        // canonicalisation, instead of losing the selection.
        val keptQuality = if (isRefresh)
            qualities.firstOrNull { it.effectiveId == selectedQuality }
                ?: qualities.firstOrNull {
                    // Legacy selection stored a label (or English
                    // sdk_key): migrate it once.
                    it.label == DouyinQualityLadder.migrateLabel(selectedQuality)
                } else null
        // Refresh with the selected tier gone: nearest surviving
        // rung, not the entry preference (default 原画 jumped a
        // 流畅 pick to the top on every such refresh).
        val nearestQuality = if (isRefresh && keptQuality == null &&
            previousQualityIndex >= 0)
            qualities.getOrNull(QualityKeepPolicy.nearestIndex(
                previousQualityIndex, qualities.size)) else null
        val quality = (keptQuality ?: nearestQuality
            ?: preferredQuality(qualities, room.site))?.cleaned()
        selectedQuality = quality?.effectiveId
        setGeometryHint(quality, if (isRefresh) "refresh" else "room")
        // Empty quality urls fall back to the room stream list
        // (no per-line codec metadata there: unknown, user kernel).
        val lines = quality?.urls.orEmpty()
            .ifEmpty { LinePolicy.cleanUrls(room.streamUrls) }
        // Bare streamUrls pool: no per-line codec metadata
        // (unknown, user kernel); container from URL suffix.
        val (lineCodecs, lineFormats) = if (quality?.urls.isNullOrEmpty())
            CodecKernelPolicy.barePoolMetadata(room.site, lines)
            else quality!!.codecs to quality!!.formats
        val startLine = if (isRefresh)
            LinePolicy.keepIndex(currentLineIndex, lines.size) else 0
        currentLines = lines
        currentLineCodecs = lineCodecs
        currentLineFormats = lineFormats
        currentLineIndex = startLine
        android.util.Log.i("PureLiveNative",
            "lineState site=${room.site} quality=${quality?.label} lines=${lines.size} " +
                "startLine=$startLine refresh=$isRefresh")
        startPlayback(lines, room.headers, startLine,
            if (manualRefresh) "manualRefresh" else if (isRefresh) "refresh" else "room",
            codecs = lineCodecs, formats = lineFormats,
            // Pause pressed during the fetch wins over the
            // intent captured when the refresh started.
            autoPlay = if (isRefresh) RefreshIntentPolicy.effective(
                recoveryAutoPlay.value, recoveryEpoch.value,
                currentAutoPlay(), toggleEpoch.intValue) else true)
    }
    /** Quality switch keeps the current line index (fallback first). */
    fun selectQuality(q: QualityOption) {
        // Same quality already on the decided engine: no-op. The
        // decision is per target line, so re-picking an FLV+HEVC
        // quality already auto-switched to libmpv stays put, while
        // re-picking an ordinary quality on fallback returns to
        // the user's kernel.
        val cleaned = q.cleaned()
        val keepLine0 = LinePolicy.keepIndex(currentLineIndex, cleaned.urls.size)
        val wantMpv = cleaned.urls.getOrNull(keepLine0)?.let { url ->
            CodecKernelPolicy.decideLine(playerKernelState.value, url,
                cleaned.codecAt(keepLine0), cleaned.formatAt(keepLine0))
                .engine == PlaybackEngine.MPV
        } ?: false
        // Re-picking the current quality after a terminal error /
        // idle engine reloads instead of being a dead button.
        if (q.effectiveId == selectedQuality && useMpv == wantMpv &&
            !LinePolicy.shouldReloadOnReselect(
                terminalPlaybackError(), engineIdleOrEnded())) {
            // Distinguishable from a missed tap in smoke logs:
            // re-picking the current tier is a correct no-op.
            android.util.Log.i("PureLiveNative",
                "selectQualityNoop label=${q.label} reason=alreadyCurrent")
            return
        }
        val lines = cleaned.urls
        if (lines.isEmpty()) {
            error = "该清晰度暂无播放线路"
            return
        }
        playRequestGen.value++ // manual switch wins over in-flight refresh
        manualSwitchEpoch.intValue++
        // Orphan the in-flight refresh too: its result is
        // gen-discarded, but the single-flight guard stayed up
        // and swallowed the user's next manual refresh.
        refreshSeq.intValue++; refreshInFlight.value = false
        val keepLine = keepLine0
        selectedQuality = q.effectiveId
        setGeometryHint(cleaned, "qualitySwitch")
        // New tier may carry a different shape (dual-screen rooms):
        // drop the old decoder size so the new tier's hint frames
        // the box until its own first frame, instead of the stale
        // size winning over the hint (pure beginSourceTransition).
        if (cleaned.width > 0 && cleaned.height > 0) {
            videoWidth = 0; videoHeight = 0
        }
        currentLines = lines
        currentLineCodecs = cleaned.codecs
        currentLineFormats = cleaned.formats
        currentLineIndex = keepLine
        pendingFallback.value = null
        lastRefreshAt.value = 0L
        android.util.Log.i("PureLiveNative",
            "qualitySwitch label=${q.label} lines=${lines.size} keepLine=$keepLine")
        startPlayback(lines, qualityHeaders, keepLine, "quality",
            autoPlay = currentAutoPlay(),
            codecs = cleaned.codecs, formats = cleaned.formats)
    }
    /**
     * Manual line switch: same quality, same room, danmaku untouched.
     * Kernel MPV stays on libmpv at the chosen line; in AUTO, from
     * libmpv fallback it returns to Media3 on the chosen line and
     * automatic failover then continues from that line.
     */
    fun selectLine(index: Int) {
        if (!LinePolicy.isValid(index, currentLines.size)) return
        // Per target line: an FLV+HEVC line wants libmpv even under
        // AUTO/MEDIA3; an ordinary line wants the user's kernel
        // back (restore after an auto-switch).
        val wantMpv = CodecKernelPolicy.decideLine(
            playerKernelState.value, currentLines[index],
            currentLineCodecs.getOrElse(index) { "" },
            currentLineFormats.getOrElse(index) { "" })
            .engine == PlaybackEngine.MPV
        if (index == currentLineIndex && useMpv == wantMpv &&
            !LinePolicy.shouldReloadOnReselect(
                terminalPlaybackError(), engineIdleOrEnded())) {
            android.util.Log.i("PureLiveNative",
                "selectLineNoop index=$index reason=alreadyCurrent")
            return
        }
        playRequestGen.value++ // manual switch wins over in-flight refresh
        manualSwitchEpoch.intValue++
        // Orphan the in-flight refresh too: its result is
        // gen-discarded, but the single-flight guard stayed up
        // and swallowed the user's next manual refresh.
        refreshSeq.intValue++; refreshInFlight.value = false
        pendingFallback.value = null
        lastRefreshAt.value = 0L
        currentLineIndex = index
        android.util.Log.i("PureLiveNative",
            "selectLine index=$index count=${currentLines.size} quality=$selectedQuality")
        if (!wantMpv && !useMpv && player.lineUrls == currentLines) {
            engineNote = null
            // Manual switch actually starting supersedes the
            // standing failure banner (startPlayback does the
            // same on the other branch).
            if (PlaybackBannerPolicy.shouldClearError(
                    PlaybackBannerPolicy.Event.MANUAL_SWITCH_STARTED,
                    useMpv, playing = false)) error = null
            // Manual switch earns a fresh recovery budget like
            // startPlayback does on the other branch.
            mpvRecoveries.intValue = 0; refreshRecoveries.intValue = 0
            codecRestores = 0
            android.util.Log.i("PureLiveNative",
                "kernel=${PlayerKernelPolicy.logName(playerKernelState.value)} " +
                    "actualEngine=media3 reason=lineSwitch lines=${currentLines.size} startLine=$index")
            player.switchLine(index)
        } else startPlayback(currentLines, qualityHeaders, index, "lineSwitch",
            autoPlay = currentAutoPlay(),
            codecs = currentLineCodecs, formats = currentLineFormats)
    }
    /** Play pressed on libmpv: reload an exhausted playlist
     *  (pasted stream terminal state) instead of unpausing it. */
    fun mpvPlayPressed() {
        toggleEpoch.intValue++
        if (MpvResumePolicy.shouldReload(
                mpv.playlistPos(), currentLines.isNotEmpty())) {
            android.util.Log.i("PureLiveNative",
                "mpvResumeReload lines=${currentLines.size}")
            startPlayback(currentLines, qualityHeaders,
                currentLineIndex, "mpvResumeReload", autoPlay = true,
                codecs = currentLineCodecs, formats = currentLineFormats)
        } else setMpvUserIntent(true)
    }
    val scope = rememberCoroutineScope()
    // Consecutive bilibili credential refreshes after auth
    // rejection; reset on a stable connection and on room entry.
    val bilibiliAuthRefreshes = remember { AtomicInteger(0) }
    fun startBilibiliDanmaku(
        room: LiveRoom, gen: Int, clearMessages: Boolean = true,
    ) {
        if (clearMessages) {
            danmakuMessages = emptyList()
            bilibiliAuthRefreshes.set(0)
        }
        danmakuStatus = "弹幕连接中…"
        // Auth rejected: the token is dead, reconnecting with it
        // loops forever. Re-fetch credentials (bounded); a stable
        // connection clears the counter. Callbacks check the
        // session gen on main before touching UI/state.
        danmaku.onAuthStable = {
            mainHandler.post {
                if (gen == danmakuGen.value)
                    bilibiliAuthRefreshes.set(0)
            }
        }
        danmaku.onAuthRejected = {
            mainHandler.post {
                if (gen != danmakuGen.value) return@post
                when (DanmakuReconnectPolicy.authRefreshAction(
                        bilibiliAuthRefreshes.get())) {
                    DanmakuReconnectPolicy.AuthRefreshAction
                        .REFRESH_CREDENTIALS -> {
                        val n = bilibiliAuthRefreshes.incrementAndGet()
                        android.util.Log.i("PureLiveNative",
                            "bilibiliDanmaku authRefresh=$n room=${room.roomId}")
                        startBilibiliDanmaku(room, gen, clearMessages = false)
                    }
                    DanmakuReconnectPolicy.AuthRefreshAction.GIVE_UP -> {
                        android.util.Log.w("PureLiveNative",
                            "bilibiliDanmaku authRefreshExhausted room=${room.roomId}")
                        danmaku.stop()
                        danmakuDead.value = true
                        danmakuStatus = "弹幕鉴权失败，已停止重连"
                    }
                }
            }
        }
        scope.launch {
            // Credential fetch used to fail once and stay dead
            // until re-entering the room; retry with the same
            // backoff as socket reconnects, gen-guarded.
            var attempt = 0
            while (true) {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        Bilibili.fetchDanmaku(room.roomId) } }
                if (gen != danmakuGen.value) return@launch
                val args = result.getOrNull()
                if (args != null) { danmaku.start(args); return@launch }
                val err = result.exceptionOrNull()
                if (err is CancellationException) return@launch
                if (!DanmakuReconnectPolicy.shouldRetryFetch(attempt)) {
                    android.util.Log.e("PureLiveNative",
                        "danmaku credential failed", err)
                    danmakuDead.value = true
                    danmakuStatus = ErrorMessagePolicy.userMessage(
                        err, "弹幕连接失败")
                    return@launch
                }
                danmakuStatus = "弹幕连接失败，重连中…"
                kotlinx.coroutines.delay(
                    DanmakuReconnectPolicy.backoffMs(attempt))
                attempt++
                if (gen != danmakuGen.value) return@launch
            }
        }
    }
    fun stopAllDanmaku() {
        danmakuGen.value++ // invalidate any pending danmaku credential fetch
        // Drop auth callbacks with the session: a late rejection
        // from the previous room must not re-fetch credentials
        // over the new room.
        danmaku.onAuthRejected = null; danmaku.onAuthStable = null
        danmaku.stop(); douyuDanmaku.stop(); huyaDanmaku.stop(); kuaishouDanmaku.stop(); douyinDanmaku.stop()
        // Old room's queued messages must not occupy the new
        // room's queue slots (they would be gen-dropped at drain
        // after evicting fresh messages).
        synchronized(danmakuQueue) { danmakuQueue.clear() }
    }
    /**
     * Bind every engine's callbacks to one room session. The
     * generation is captured here, at bind time, and only the active
     * site's engine may emit: capturing at emit time read the new
     * room's generation, so an engine that lost the race with a
     * room switch could still land a message/status in the new room.
     */
    fun bindDanmakuCallbacks(activeSite: String?, gen: Int) {
        fun msg(site: String): (DanmakuMessage) -> Unit = { m ->
            if (activeSite == site &&
                DanmakuReconnectPolicy.acceptsSession(gen, danmakuGen.value))
                submitDanmaku(m, gen)
        }
        fun status(site: String): (String) -> Unit = { text ->
            if (activeSite == site &&
                DanmakuReconnectPolicy.acceptsSession(gen, danmakuGen.value))
                mainHandler.post {
                    if (DanmakuReconnectPolicy.acceptsSession(gen, danmakuGen.value))
                        danmakuStatus = text
                }
        }
        danmaku.onMessage = msg("哔哩哔哩"); danmaku.onStatus = status("哔哩哔哩")
        douyuDanmaku.onMessage = msg("斗鱼"); douyuDanmaku.onStatus = status("斗鱼")
        huyaDanmaku.onMessage = msg("虎牙"); huyaDanmaku.onStatus = status("虎牙")
        kuaishouDanmaku.onMessage = msg("快手"); kuaishouDanmaku.onStatus = status("快手")
        douyinDanmaku.onMessage = msg("抖音"); douyinDanmaku.onStatus = status("抖音")
    }
    fun startSiteDanmaku(site: String, room: LiveRoom) {
        danmakuDead.value = false
        danmakuSessionSite.value = site to room
        danmakuSessionSummary.value = null
        if (!danmakuSettings.enabled) {
            stopAllDanmaku()
            danmakuSite.value = site
            danmakuMessages = emptyList()
            danmakuStatus = "弹幕已关闭"
            android.util.Log.i("PureLiveNative",
                "danmakuEngineStopped site=$site reason=disabledAtStart")
            return
        }
        stopAllDanmaku()
        danmakuDisplayed.longValue = 0L
        danmakuSite.value = site
        val gen = danmakuGen.value
        bindDanmakuCallbacks(site, gen)
        danmakuMessages = emptyList()
        // Same initial status for all five sites, set synchronously:
        // douyu/huya/kuaishou relied on the engine's async post, so
        // the previous room's status lingered over the new room.
        danmakuStatus = DanmakuReconnectPolicy.initialStatus(site)
        when (site) {
            "哔哩哔哩" -> startBilibiliDanmaku(room, gen)
            "斗鱼" -> douyuDanmaku.start(room.roomId)
            "虎牙" -> huyaDanmaku.start(room.danmakuId.toLongOrNull() ?: 0L)
            "快手" -> kuaishouDanmaku.start(room.danmakuId)
            "抖音" -> {
                douyinDanmaku.start(DouyinDanmakuArgs(
                    webRid = room.extra["webRid"] ?: room.roomId,
                    roomId = room.danmakuId,
                    userId = room.extra["userId"].orEmpty(),
                    cookie = room.extra["cookie"].orEmpty()))
            }
            else -> Unit // initialStatus already null for unknown sites
        }
    }
    /**
     * Summary-direct danmaku (douyin/kuaishou list rooms carry
     * their own lines, no room fetch). Extracted from playSummary
     * so the danmaku toggle can restart the same session after
     * stopping the engine; playSummary and the toggle share this
     * one path.
     */
    fun startSummaryDanmaku(summary: RoomSummary) {
        danmakuDead.value = false
        danmakuSessionSummary.value = summary
        danmakuSessionSite.value = null
        if (!danmakuSettings.enabled) {
            stopAllDanmaku()
            danmakuSite.value = summary.site
            danmakuMessages = emptyList()
            danmakuStatus = "弹幕已关闭"
            android.util.Log.i("PureLiveNative",
                "danmakuEngineStopped site=${summary.site} reason=disabledAtStart")
            return
        }
        // Never let the previous room's danmaku run over this room.
        stopAllDanmaku(); danmakuSite.value = summary.site
        // Per-room displayed count, like startSiteDanmaku: the
        // list-direct path kept counting across rooms, so a
        // second douyin/kuaishou room never logged count=1
        // and its received evidence was unattributable.
        danmakuDisplayed.longValue = 0L
        bindDanmakuCallbacks(summary.site, danmakuGen.value)
        danmakuMessages = emptyList()
        danmakuStatus =
            DanmakuReconnectPolicy.initialStatus(summary.site)
        if (summary.site == "抖音") {
            // Official web viewing needs no login, but the
            // browser always carries the anonymous ttwid cookie
            // and a user_unique_id into the danmaku socket.
            // List-direct rooms used to start with both empty
            // (random id, no cookie) and the handshake came
            // back HTTP 200 instead of 101. Fetch the room
            // args first (gen-guarded, backoff retry); only if
            // that ultimately fails fall back to the summary
            // numeric id anonymously rather than no danmaku.
            val gen = danmakuGen.value
            val fallbackId = summary.danmakuId
            scope.launch {
                var attempt = 0
                while (true) {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            Douyin.fetchRoom(summary.roomId) } }
                    if (gen != danmakuGen.value) return@launch
                    val room = result.getOrNull()
                    if (room != null && room.danmakuId.isNotBlank()) {
                        douyinDanmaku.start(DouyinDanmakuArgs(
                            webRid = room.extra["webRid"] ?: room.roomId,
                            roomId = room.danmakuId,
                            userId = room.extra["userId"].orEmpty(),
                            cookie = room.extra["cookie"].orEmpty()))
                        return@launch
                    }
                    val err = result.exceptionOrNull()
                    if (err is CancellationException) return@launch
                    if (!DanmakuReconnectPolicy.shouldRetryFetch(attempt)) {
                        android.util.Log.w("PureLiveNative",
                            "douyin danmaku args fetch failed attempts=${attempt + 1}: ${err?.message}")
                        if (fallbackId.isNotEmpty()) {
                            douyinDanmaku.start(DouyinDanmakuArgs(
                                webRid = summary.roomId,
                                roomId = fallbackId,
                                userId = "", cookie = ""))
                        } else {
                            danmakuStatus = if (room != null)
                                "弹幕缺少直播ID" else "弹幕连接失败"
                        }
                        return@launch
                    }
                    danmakuStatus = "弹幕连接失败，重连中…"
                    kotlinx.coroutines.delay(
                        DanmakuReconnectPolicy.backoffMs(attempt))
                    attempt++
                    if (gen != danmakuGen.value) return@launch
                }
            }
        }
        // Kuaishou danmaku polls by liveStreamId, not author id;
        // passing roomId here silently fetched nothing.
        if (summary.site == "快手") kuaishouDanmaku.start(
            summary.danmakuId)
    }
    fun clearDanmakuSession() {
        danmakuSessionSite.value = null
        danmakuSessionSummary.value = null
    }
    // Wire the enabled toggle (declared with the settings state
    // above) to the engine stop/restart now that both start
    // paths exist.
    danmakuEnabledRef.value = { enabled ->
        val hasSession = danmakuSessionSite.value != null ||
            danmakuSessionSummary.value != null
        when (DanmakuReconnectPolicy.toggleAction(enabled, hasSession)) {
            DanmakuReconnectPolicy.ToggleAction.STOP_ENGINE -> {
                stopAllDanmaku()
                danmakuStatus = "弹幕已关闭"
                android.util.Log.i("PureLiveNative",
                    "danmakuEngineStopped site=${danmakuSite.value} reason=toggleOff")
            }
            DanmakuReconnectPolicy.ToggleAction.RESTART_ENGINE -> {
                android.util.Log.i("PureLiveNative",
                    "danmakuEngineRestart site=${danmakuSite.value} reason=toggleOn")
                danmakuSessionSite.value?.let { (site, room) ->
                    startSiteDanmaku(site, room) }
                    ?: danmakuSessionSummary.value?.let {
                        startSummaryDanmaku(it) }
            }
            DanmakuReconnectPolicy.ToggleAction.NONE -> Unit
        }
    }
    fun fallbackToMpv(urls: List<String>, headers: Map<String, String>, note: String, autoPlay: Boolean = true, capturedEpoch: Int = -1) {
        pendingFallback.value = null; mpvForcedByCodec = false
        val kernel = playerKernelState.value
        if (!PlayerKernelPolicy.allowsMpvFallback(kernel)) {
            // MEDIA3-only mode: never switch kernel behind the user.
            // Nothing is playing now: a stale intent kept the pause
            // icon and keep-screen-on over the error screen.
            deactivateMpvFocus()
            player.clearFallback()
            useMpv = false; mpv.stop()
            player.setUserIntent(false,
                com.muse.purelive.player.PlaybackIntentPolicy.REASON_INTERNAL,
                "fallbackMedia3Only")
            engineNote = null; setPlayingUi(false, "fallbackMedia3Only")
            syncPlaybackSession()
            error = PlayerKernelPolicy.media3OnlyFailureMessage()
            android.util.Log.i("PureLiveNative",
                "kernel=${PlayerKernelPolicy.logName(kernel)} actualEngine=none " +
                    "mpvFallbackBlocked lines=${urls.size}")
            return
        }
        if (mpv.available && urls.isNotEmpty()) {
            // Read current intent BEFORE flipping useMpv: after the
            // flip currentAutoPlay() reads the stale mpv intent
            // (false since Media3 start) and ANDed the captured
            // intent away -- fallback started paused.
            val intent = com.muse.purelive.player.PlaybackIntentPolicy
                .fallbackIntent(
                    autoPlay,
                    if (capturedEpoch >= 0) capturedEpoch
                        else toggleEpoch.intValue,
                    currentAutoPlay(), toggleEpoch.intValue)
            useMpv = true; mpvSession++
            engineNote = note
            // Fallback actually starting supersedes the Media3
            // failure banner instead of leaving it over mpv video.
            if (PlaybackBannerPolicy.shouldClearError(
                    PlaybackBannerPolicy.Event.MPV_FALLBACK_STARTED,
                    useMpv, playing = false)) error = null
            // Start mpv at the line Media3 was actually on, not back
            // at line 1, and keep the UI index on that same line.
            val startLine = if (urls == currentLines) player.currentLineIndex else 0
            currentLineIndex = LinePolicy.keepIndex(startLine, urls.size)
            android.util.Log.i("PureLiveNative",
                "kernel=${PlayerKernelPolicy.logName(kernel)} actualEngine=mpv " +
                    "mpv fallback lines=${urls.size} startLine=$currentLineIndex")
            // All lines, not just the first: mpv queues them as a
            // playlist and advances itself when a line dies.
            mpvUserWantsPlay.value = intent
            // Hand over BEFORE requesting mpv focus: Media3 may
            // still be playing the retained lines (double audio)
            // and its focus request fighting mpv's read as a
            // permanent loss for the loser.
            player.handOverToFallback()
            if (intent) mpvAudioFocus.request()
            else mpvAudioFocus.userPaused()
            val effectiveAutoPlay = intent && !mpvAudioFocus.playbackBlocked
            mpvTerminal.value = false
            mpv.playUrls(urls, headers, currentLineIndex, effectiveAutoPlay)
            setPlayingUi(mpvUserWantsPlay.value, "fallbackMpv")
            activity?.mpvPlaying = mpvUserWantsPlay.value
            syncPlaybackSession()
        } else {
            deactivateMpvFocus()
            player.clearFallback()
            useMpv = false
            player.setUserIntent(false,
                com.muse.purelive.player.PlaybackIntentPolicy.REASON_INTERNAL,
                "fallbackUnavailable")
            engineNote = null; setPlayingUi(false, "fallbackUnavailable")
            syncPlaybackSession()
            error = "播放失败（libmpv 不可用）"
        }
    }
    LaunchedEffect(Unit) {
        // Smoke hooks: theme_mode=DARK|LIGHT|SYSTEM applies+persist,
        // record_search="site|keyword" records one history entry.
        if (themeModeExtra != null) updateThemeMode(ThemeModePolicy.parse(themeModeExtra))
        // Smoke hook: player_kernel=auto|media3|mpv applies+persist,
        // through the same policy as the settings UI.
        if (playerKernelExtra != null)
            updatePlayerKernel(PlayerKernelPolicy.parse(playerKernelExtra))
        // Smoke hooks: prefer_resolution / prefer_resolution_cellular
        // apply+persist through the same path as the settings UI.
        if (preferResolutionExtra != null)
            updatePreferResolution(cellular = false, preferResolutionExtra)
        if (preferResolutionCellularExtra != null)
            updatePreferResolution(cellular = true, preferResolutionCellularExtra)
        android.util.Log.i("PureLiveNative",
            "preferState wifi=${preferResolutionState.value} " +
                "cellular=${preferResolutionCellularState.value}")
        android.util.Log.i("PureLiveNative",
            "kernelState kernel=${PlayerKernelPolicy.logName(playerKernelState.value)}")
        android.util.Log.i("PureLiveNative",
            "themeState mode=${themeModeExtra?.let { ThemeModePolicy.parse(it) } ?: themeMode}")
        // Smoke hook: video_fit=CONTAIN|COVER|FILL|FIT_HEIGHT|
        // FIT_WIDTH|SCALE_DOWN applies+persist like the panel button.
        if (videoFitExtra != null)
            updateVideoFit(VideoFitPolicy.parse(videoFitExtra))
        android.util.Log.i("PureLiveNative", "videoFitState mode=$videoFit")
        recordSearchExtra?.split("|", limit = 2)?.takeIf { it.size == 2 }
            ?.let { recordSearch(it[0], it[1]) }
        if (openSearch) android.util.Log.i("PureLiveNative",
            "searchDialog history=${searchHistory.size}")
        // Smoke hooks: shield_add adds one keyword through the same
        // policy+persistence as the settings UI; shield_probe /
        // shield_probe_pass push one message through submitDanmaku
        // (the real danmaku entry point) to prove filtering.
        if (shieldAddExtra != null)
            updateShieldWords(DanmakuShieldPolicy.add(shieldWords, shieldAddExtra))
        android.util.Log.i("PureLiveNative",
            "shieldState size=${shieldWords.size} words=$shieldWords")
        shieldProbeExtra?.let {
            submitDanmaku(DanmakuMessage(-1L, "shieldProbe", it, 0xFFFFFF)) }
        shieldProbePassExtra?.let {
            submitDanmaku(DanmakuMessage(-2L, "shieldProbe", it, 0xFFFFFF))
            android.util.Log.i("PureLiveNative", "shieldProbePass submitted") }
    }
    LaunchedEffect(autoPlayUrl) {
        if (!autoPlayUrl.isNullOrBlank()) {
            currentLineCodecs = emptyList(); currentLineFormats = emptyList()
            startPlayback(listOf(autoPlayUrl), emptyMap(), 0, "autoPlayUrl")
        }
    }
    // Smoke self-test: take a room that is live right now from the hot
    // list and search it back by anchor name and by title keyword, so
    // search is verified against real live rooms, not fixtures.
    LaunchedEffect(autoSearchTest) {
        if (!autoSearchTest) return@LaunchedEffect
        val site = initialSite ?: "哔哩哔哩"
        withContext(Dispatchers.IO) {
            runCatching {
                val first = RoomList.fetch(site, 1).firstOrNull()
                    ?: error("hot list empty")
                val byNick = RoomList.search(site, first.nickname)
                android.util.Log.i("PureLiveNative",
                    "searchTest site=$site mode=nickname hits=${byNick.size} " +
                        "topExact=${byNick.firstOrNull()?.nickname == first.nickname} " +
                        "covers=${byNick.count { !it.cover.isNullOrBlank() }}/${byNick.size}")
                val titleKeyword = first.title.trim().take(6)
                if (titleKeyword.isNotEmpty()) {
                    val byTitle = RoomList.search(site, titleKeyword)
                    android.util.Log.i("PureLiveNative",
                        "searchTest site=$site mode=title hits=${byTitle.size} " +
                            "containsRoom=${byTitle.any { it.roomId == first.roomId }}")
                }
            }.onFailure {
                android.util.Log.i("PureLiveNative",
                    "searchTest site=$site failed=${it.message}")
            }
        }
    }
    DisposableEffect(Unit) {
        player.onError = { if (!useMpvState.value) error = it }
        player.onReconnecting = { if (!useMpvState.value) engineNote = it }
        player.onLineChanged = { index, urls ->
            android.util.Log.i("PureLiveNative",
                "lineState site=${currentSite.value} index=$index " +
                    "count=${urls.size} " +
                    "format=${currentLineFormats.getOrElse(index) { "" }} " +
                    "codec=${currentLineCodecs.getOrElse(index) { "" }} " +
                    "host=${urls.getOrNull(index)?.let {
                        runCatching { java.net.URI(it).host }.getOrNull() }}")
            // Only adopt reports for the line list currently shown;
            // comparing only the count let a stale report from a
            // previous room with the same line count move the index.
            if (urls == currentLines && LinePolicy.isValid(index, urls.size)) {
                currentLineIndex = index
                // Automatic failover landing on an FLV+HEVC line
                // would black-screen in Media3 until the watchdog
                // exhausts every line; auto-switch to libmpv on
                // that line instead. Manual switches never reach
                // here on a forced line (selectLine routes them
                // through startPlayback), and once on libmpv this
                // stays silent.
                if (!useMpvState.value && CodecKernelPolicy.decideLine(
                        playerKernelState.value, urls[index],
                        currentLineCodecs.getOrElse(index) { "" },
                        currentLineFormats.getOrElse(index) { "" })
                        .forcedMpv) {
                    startPlayback(currentLines, qualityHeaders, index,
                        "codecAuto", autoPlay = currentAutoPlay(),
                        codecs = currentLineCodecs,
                        formats = currentLineFormats)
                }
            }
        }
        player.onSustainedPlay = {
            // 30s of continuous play (SUSTAINED_PLAY_MS) earns back
            // the refresh and codec-restore budgets, not just LivePlayer's
            // internal retries: a room that recovered and played
            // fine for an hour still hit the spent caps on its
            // next transient failure.
            if (refreshRecoveries.intValue > 0 || codecRestores > 0)
                android.util.Log.i("PureLiveNative",
                    "sustainedPlay budgetReset refresh=${refreshRecoveries.intValue} codec=$codecRestores")
            refreshRecoveries.intValue = 0
            codecRestores = 0
        }
        player.onPlayingChanged = { playing ->
            if (!useMpvState.value && playing &&
                com.muse.purelive.ui.StatusBannerPolicy
                    .shouldClearOnPlaying(engineNote)) engineNote = null
            // Playing again supersedes the standing failure banner.
            if (PlaybackBannerPolicy.shouldClearError(
                    PlaybackBannerPolicy.Event.MEDIA3_PLAYING,
                    useMpvState.value, playing)) error = null
        }
        // Icon = play intent, not isPlaying: while buffering isPlaying
        // is false, so the icon read "tap to play" but the tap paused.
        // Intent also keeps the screen on through long buffering.
        player.onPlayIntentChanged = { intent, reason, source ->
            // Only explicit user/remote toggles count for
            // refresh-intent purposes; focus loss never reaches
            // here, and noisy/internal restarts must not make a
            // captured intent look user-toggled.
            if (com.muse.purelive.player.PlaybackIntentPolicy
                    .shouldBumpToggleEpoch(reason)) toggleEpoch.intValue++
            android.util.Log.i("PureLiveNative",
                "intentChanged intent=$intent reason=$reason source=$source " +
                    "epoch=${toggleEpoch.intValue}")
            if (!useMpvState.value) setPlayingUi(intent, "media3Intent:$source")
        }
        player.onFocusSuppressedChanged = { suppressed ->
            if (!useMpvState.value) {
                if (suppressed) engineNote =
                    "音频焦点被其他应用占用，恢复后自动继续播放"
                else if (engineNote?.startsWith("音频焦点") == true)
                    engineNote = null
            }
        }
        player.onVideoSizeChanged = { w, h ->
            // Behind the mpv surface (or a bogus 0 size) a stale
            // Media3 size must not reframe fullscreen/PiP.
            if (!useMpvState.value && w > 0 && h > 0) {
                videoWidth = w; videoHeight = h
                activity?.pipVideoWidth = w; activity?.pipVideoHeight = h
            }
        }
        // Huya signed lines are cut ~125s after issue; re-fetch + re-sign
        // at ~100s so the old connection is replaced before the cut.
        player.onLineExpiring = {
            val site = currentSite.value; val roomId = currentRoomId.value
            val now = System.currentTimeMillis()
            // Never yank a room that libmpv is playing fine back to a
            // Media3 re-fetch just because the lease timer fired.
            if (site == "虎牙" && roomId != null && !useMpvState.value &&
                now - lastRefreshAt.value > 5_000) {
                lastRefreshAt.value = now
                captureRecoveryIntent()
                android.util.Log.i("PureLiveNative",
                    "huya line lease nearing expiry, refreshing stream urls room=$roomId")
                requestRefresh(site, roomId, "huyaLease")
            }
        }
        player.onFlvDropRefetch = {
            val site = currentSite.value; val roomId = currentRoomId.value
            val key = "$site/$roomId"
            if (site != null && roomId != null &&
                flvRefetchRoom.value != key && !useMpvState.value) {
                flvRefetchRoom.value = key
                captureRecoveryIntent()
                android.util.Log.i("PureLiveNative",
                    "flvDrop refetch api site=$site room=$roomId")
                requestRefresh(site, roomId, "flvDrop")
            } else false
        }
        player.onRebufferStorm = { count ->
            // Long-play smoothness first: 3+ rebuffers in 120s at
            // this tier -> drop one tier (cooldown-bounded, no
            // automatic bounce-back; manual re-pick still works).
            val now = System.currentTimeMillis()
            val idx = qualities.indexOfFirst {
                it.effectiveId == selectedQuality }
            val lower = qualities.getOrNull(idx + 1)
            if (!useMpvState.value && lower != null &&
                LongPlayPolicy.shouldDowngrade(
                    listOf(now, now, now), now,
                    lastAutoDowngradeAt.value, hasLowerTier = true)) {
                lastAutoDowngradeAt.value = now
                android.util.Log.i("PureLiveNative",
                    "autoDowngrade rebuffers=$count " +
                        "from=${qualities[idx].label} to=${lower.label} " +
                        "site=${currentSite.value} room=${currentRoomId.value}")
                engineNote = "网络波动，已自动降一档保流畅（${lower.label}）"
                selectQuality(lower)
            } else {
                android.util.Log.i("PureLiveNative",
                    "rebufferStorm noDowngrade count=$count idx=$idx " +
                        "tiers=${qualities.size} useMpv=${useMpvState.value}")
            }
        }
        player.onAllLinesFailed = { urls, headers, capturedIntent ->
            // Stale exhaustion for a line list no longer shown (or
            // already handed to mpv) must not yank the current
            // room into a refresh/fallback.
            if (useMpvState.value || urls != currentLines) {
                android.util.Log.i("PureLiveNative",
                    "allLinesFailed stale ignored useMpv=${useMpvState.value} " +
                        "urls=${urls.size} current=${currentLines.size}")
            } else {
            // Intent captured in LivePlayer before Media3 stopped;
            // re-reading it here from the stopped engine lost it.
            recoveryAutoPlay.value = capturedIntent
            recoveryEpoch.value = toggleEpoch.intValue
            // Huya FLV connections are closed by the server after a
            // few seconds of media (measured 2026-12-16: ~5s GOP
            // burst then close, probing does not consume the token).
            // Sustained playback therefore re-fetches fresh lines on
            // exhaustion (5s floor against fetch loops) instead of
            // cycling ageing URLs; libmpv only if refresh is throttled.
            val site = currentSite.value; val roomId = currentRoomId.value
            val now = System.currentTimeMillis()
            val kernel = playerKernelState.value
            val refreshAvailable =
                site != null && roomId != null && now - lastRefreshAt.value > 5_000
            // No wall-clock budget reset: a slow line-exhaustion
            // batch (>60s of black/frozen/stall cycles) cleared the
            // counter before it could reach the cap, so AUTO never
            // fell back to libmpv. Manual refresh / new room resets.
            when (PlayerKernelPolicy.onAllMedia3LinesFailed(
                    kernel, refreshAvailable, refreshRecoveries.intValue)) {
                PlayerKernelPolicy.AllLinesFailedAction.REFRESH_LINES -> {
                    refreshRecoveries.intValue++
                    lastRefreshRecoveryAt.value = now
                    lastRefreshAt.value = now
                    pendingFallback.value = urls to headers
                    engineNote = "线路失效，重新取流中…"
                    android.util.Log.i("PureLiveNative",
                        "kernel=${PlayerKernelPolicy.logName(kernel)} " +
                            "refreshing stream urls site=$site room=$roomId")
                    if (site != null && roomId != null)
                        requestRefresh(site, roomId, "allLinesFailed")
                }
                PlayerKernelPolicy.AllLinesFailedAction.MPV_FALLBACK ->
                    fallbackToMpv(urls, headers, "Media3 线路全失败，已切 libmpv 兜底内核", recoveryAutoPlay.value, recoveryEpoch.value)
                PlayerKernelPolicy.AllLinesFailedAction.FAIL_MEDIA3_ONLY ->
                    fallbackToMpv(urls, headers, "", recoveryAutoPlay.value, recoveryEpoch.value) // guarded: explicit error, no mpv
            }
            }
        }
        // No room yet: bind with no active site so a late emit from
        // a previous composition cannot land anywhere. Each room
        // rebinds its own session in startSiteDanmaku/playSummary;
        // submitDanmaku serializes updates on the main thread.
        bindDanmakuCallbacks(null, danmakuGen.value)
        // libmpv audio focus: transient loss pauses without touching
        // user intent and gain resumes; permanent loss / unplugged
        // headphones end intent like Media3; duck lowers mpv volume.
        mpvAudioFocus.userWantsPlay = { mpvUserWantsPlay.value }
        mpvAudioFocus.onAction = { action ->
            if (useMpvState.value) {
                when (action) {
                    MpvAudioFocusPolicy.Action.PAUSE_TRANSIENT,
                    MpvAudioFocusPolicy.Action.PAUSE_PERMANENT -> {
                        // Suppress only: intent/icon stay ❚❚, gain
                        // or a granted re-request resumes.
                        mpv.setPaused(true)
                        engineNote = "音频焦点被其他应用占用，恢复后自动继续播放"
                    }
                    MpvAudioFocusPolicy.Action.PAUSE_NOISY -> {
                        if (engineNote?.startsWith("音频焦点") == true)
                            engineNote = null
                        // Unplugged headphones end intent; no epoch
                        // bump (only user/remote toggles count) --
                        // refresh intent reads current=false instead.
                        mpvUserWantsPlay.value = false
                        setPlayingUi(false, "mpvNoisy")
                        activity?.mpvPlaying = false
                        mpv.setPaused(true)
                        mpv.setVolumePercent(
                            MpvAudioFocusPolicy.FULL_VOLUME_PERCENT)
                    }
                    MpvAudioFocusPolicy.Action.DUCK -> mpv.setVolumePercent(
                        MpvAudioFocusPolicy.DUCK_VOLUME_PERCENT)
                    MpvAudioFocusPolicy.Action.RESUME -> {
                        if (engineNote?.startsWith("音频焦点") == true)
                            engineNote = null
                        if (mpvUserWantsPlay.value) mpv.setPaused(false)
                    }
                    MpvAudioFocusPolicy.Action.UNDUCK -> mpv.setVolumePercent(
                        MpvAudioFocusPolicy.FULL_VOLUME_PERCENT)
                    MpvAudioFocusPolicy.Action.RESUME_AND_UNDUCK -> {
                        // Same banner clear as RESUME: duck+pause
                        // recovery left the focus note up forever.
                        if (engineNote?.startsWith("音频焦点") == true)
                            engineNote = null
                        mpv.setVolumePercent(
                            MpvAudioFocusPolicy.FULL_VOLUME_PERCENT)
                        if (mpvUserWantsPlay.value) mpv.setPaused(false)
                    }
                    MpvAudioFocusPolicy.Action.NONE -> Unit
                }
                syncPlaybackSession()
            }
        }
        // Notification buttons drive libmpv through the same user
        // intent path as the on-screen icon (focus included).
        mpvSessionPlayer.onSetPlayWhenReady = { wants ->
            if (useMpvState.value) {
                if (wants) mpvPlayPressed() else setMpvUserIntent(false)
            }
        }
        mpvSessionPlayer.onStop = {
            if (useMpvState.value) setMpvUserIntent(false)
        }
        onDispose {
            stopAllDanmaku(); deactivateMpvFocus(); mpv.destroy(); player.release()
            // The service must not keep a session on the released
            // player after the activity that owned it is gone.
            if (PlaybackService.activePlayerRef === player.exoPlayer ||
                PlaybackService.activePlayerRef === mpvSessionPlayer)
                PlaybackService.activePlayerRef = null
            // Started on composition; stop it with the activity or
            // the session/notification outlives the released player.
            runCatching {
                context.stopService(Intent(context, PlaybackService::class.java))
            }
        }
    }
    // Navigating away must cancel an in-flight room open: the slow
    // fetch otherwise completed later and the player hijacked
    // whatever page the user had moved to. The gen guard is what
    // stops it (blocking IO cannot be un-sent).
    fun cancelOpenRoom() {
        if (openingRoom) {
            playRequestGen.value++
            openingRoom = false; pendingFallback.value = null
            engineNote = null
        }
    }
    fun playSiteRoom(site: String, roomId: String, isRefresh: Boolean = false, known: SavedRoom? = null, manualRefresh: Boolean = false, onRefreshDone: ((Boolean?) -> Unit)? = null) {
        error = null
        if (!isRefresh) {
            // A new room must not inherit the old room's refresh
            // backoff/single-flight: its first recovery was
            // skipped for up to 48s by failures it never had.
            // Bumping the seq orphans the old fetch's completion
            // so it cannot clear the new room's guard.
            refreshSeq.intValue++
            refreshInFlight.value = false
            refreshFailures.intValue = 0
            refreshNextAllowedAt.value = 0L
            manualSwitchEpoch.intValue++
            openingRoom = true
            engineNote = "正在打开直播间…（返回键取消）"
            pendingFallback.value = null
        }
        val gen = ++playRequestGen.value
        val histEpoch = historyEpoch.intValue
        val removalEpochAtStart = historyRemovalEpochs.value
        scope.launch {
            val fetch: (String) -> LiveRoom = when (site) {
                "哔哩哔哩" -> Bilibili::fetchRoom
                "虎牙" -> Huya::fetchRoom
                "斗鱼" -> Douyu::fetchRoom
                "抖音" -> Douyin::fetchRoom
                "快手" -> Kuaishou::fetchRoom
                else -> Bilibili::fetchRoom
            }
            runCatching { withContext(Dispatchers.IO) { fetch(roomId) } }
                .onSuccess { room ->
                    if (gen != playRequestGen.value) {
                        onRefreshDone?.invoke(null); return@onSuccess
                    }
                    openingRoom = false
                    // Alias/short-id open resolved to the canonical
                    // room id: migrate stored favorite/history
                    // entries off the alias identity. This used to
                    // run only inside the has-lines branch, so
                    // opening an offline alias room never merged
                    // the identities and the numeric-id card's
                    // star stayed dark (second favorite on tap).
                    if (roomId != room.roomId) {
                        favoritesStore.migrateIdentity(
                            room.site, roomId, room.roomId)
                        favorites = favoritesStore.favorites()
                        history = favoritesStore.history()
                    }
                    if (room.streamUrls.isNotEmpty()) {
                        pendingFallback.value = null
                        // List/favorites entry knows title+cover the
                        // room fetch does not; keep them on the card.
                        // Auto-refresh passes no known entry, so fall
                        // back to the room already on screen instead of
                        // stripping its title/cover/avatar every lease
                        // refresh (huya, ~100s).
                        val effectiveKnown = known ?: currentRoomInfo
                            ?.takeIf { it.site == room.site && it.roomId == room.roomId }
                        val info = SavedRoomPolicy.merge(effectiveKnown,
                            SavedRoom(room.site, room.roomId, room.nickname,
                                room.title, 0, room.cover, room.avatar))
                        // Refresh (huya lease ~100s, line recovery,
                        // manual) must not rewrite history: it churned
                        // SharedPreferences and reordered by refresh
                        // time instead of watch time.
                        // Both identities: deleting the alias
                        // entry mid-open must not resurrect under
                        // the canonical id (see SavedRoomPolicy).
                        val removedDuringOpen =
                            SavedRoomPolicy.removedDuringOpen(
                                removalEpochAtStart,
                                historyRemovalEpochs.value,
                                room.site, roomId, room.roomId)
                        if (!isRefresh && histEpoch == historyEpoch.intValue &&
                            !removedDuringOpen) {
                            favoritesStore.recordHistory(info)
                            history = favoritesStore.history()
                            favorites = favoritesStore.favorites()
                        }
                        // Refresh throttle is per room: a user-opened room
                        // gets its own fresh-line refresh even if the
                        // previous room refreshed seconds ago. The refresh
                        // itself must not reset it, or dead lines would
                        // re-fetch in a loop instead of reaching mpv.
                        if (!isRefresh) lastRefreshAt.value = 0L
                        currentSite.value = site; currentRoomId.value = room.roomId
                        currentRoomInfo = info; currentAvatar = info.avatar
                        showPlayer = true
                        if (!isRefresh) {
                            videoWidth = 0; videoHeight = 0; hintWidth = 0; hintHeight = 0
                            // PiP aspect must not inherit the last room.
                            activity?.pipVideoWidth = 16
                            activity?.pipVideoHeight = 9
                        }
                        playRoomLines(room, isRefresh, manualRefresh)
                        // Re-fetch must not restart danmaku over itself.
                        if (!isRefresh) startSiteDanmaku(site, room)
                        else if (DanmakuReconnectPolicy
                                .shouldRestartOnManualRefresh(
                                    manualRefresh, isRefresh,
                                    danmakuDead.value ||
                                        danmakuStatus?.contains("缺少") == true ||
                                        danmakuStatus?.contains("无法连接弹幕") == true)) {
                            android.util.Log.i("PureLiveNative",
                                "danmaku revive on manual refresh site=$site")
                            startSiteDanmaku(site, room)
                        }
                        onRefreshDone?.invoke(true)
                    } else if (isRefresh && room.isLive && pendingFallback.value != null) {
                        // Refresh found no fresh lines (room ended or
                        // fetch degraded): mpv with the retained lines
                        // is still better than a dead error screen.
                        val (urls, headers) = pendingFallback.value!!
                        onRefreshDone?.invoke(false)
                        fallbackToMpv(urls, headers, "重新取流无新线路，已切 libmpv 兜底内核", recoveryAutoPlay.value, recoveryEpoch.value)
                    } else {
                        engineNote = null
                        pendingFallback.value = null
                        if (isRefresh && !room.isLive) {
                            // Streamer ended: retained dead lines
                            // must not loop through mpv forever.
                            player.stop(); mpv.stop(); useMpv = false
                            deactivateMpvFocus()
                            setPlayingUi(false, "refreshEnded")
                            syncPlaybackSession()
                        }
                        if (!showPlayer) {
                            setPlayingUi(false, "refreshNoLinesHidden")
                            // Smoke/field diagnosis: ended room vs
                            // live-but-no-lines (fetch bug) read the
                            // same from the static list page alone.
                            android.util.Log.i("PureLiveNative",
                                "openRoomNoLines site=$site room=$roomId " +
                                    "isLive=${room.isLive} isRefresh=$isRefresh")
                        }
                        error = when {
                            // Manual/auto refresh with no fresh lines:
                            // the current lines keep playing, say so
                            // instead of looking like playback died.
                            isRefresh && showPlayer ->
                                if (room.isLive) "刷新未取到新线路，继续播放当前线路"
                                else "主播已下播，当前画面即将结束"
                            room.isLive -> "直播中，但暂未取到播放地址"
                            else -> "未开播"
                        }
                        onRefreshDone?.invoke(false)
                    }
                }
                .onFailure {
                    if (it is CancellationException) {
                        onRefreshDone?.invoke(null); return@onFailure
                    }
                    if (gen != playRequestGen.value) {
                        onRefreshDone?.invoke(null); return@onFailure
                    }
                    onRefreshDone?.invoke(false)
                    openingRoom = false
                    if (isRefresh && pendingFallback.value != null) {
                        val (urls, headers) = pendingFallback.value!!
                        android.util.Log.i("PureLiveNative", "refresh fetch failed, mpv fallback")
                        fallbackToMpv(urls, headers, "重新取流失败，已切 libmpv 兜底内核", recoveryAutoPlay.value, recoveryEpoch.value)
                    } else {
                        engineNote = null
                        if (!showPlayer) setPlayingUi(false, "refreshFailedHidden")
                        android.util.Log.e("PureLiveNative",
                            "openRoom site=$site room=$roomId failed", it)
                        error = if (isRefresh && showPlayer)
                            "刷新失败，继续播放当前线路：" +
                                ErrorMessagePolicy.userMessage(it, "网络错误")
                        else ErrorMessagePolicy.userMessage(it, "解析失败")
                    }
                }
        }
    }

    /**
     * Single entry for every auto/manual line refresh: direct
     * call with the captured site/room (no effect delay, no
     * wrong-room re-read), single-flight while a fetch runs, and
     * 6s->48s backoff after consecutive failures (manual bypasses
     * backoff, not the in-flight guard). Completion is token-
     * guarded so a superseded fetch cannot clear a newer one.
     */
    fun requestRefreshImpl(
        site: String, roomId: String, reason: String,
        manual: Boolean = false, known: SavedRoom? = null,
        retryAttempt: Int = 0,
    ): Boolean {
        val now = System.currentTimeMillis()
        if (!LineLeasePolicy.shouldStartRefresh(
                refreshInFlight.value,
                now - refreshInFlightSince.value,
                now, refreshNextAllowedAt.value, manual,
                LineLeasePolicy.staleMsForSite(site))) {
            android.util.Log.i("PureLiveNative",
                "requestRefresh skipped reason=$reason " +
                    "inFlight=${refreshInFlight.value} " +
                    "failures=${refreshFailures.intValue} " +
                    "nextAllowedInMs=${refreshNextAllowedAt.value - now}")
            // One-shot recovery (all lines failed / mpv ended)
            // has no re-notify: schedule the retry past the
            // backoff/single-flight window instead of stranding
            // the room on dead lines. Bounded; on exhaustion the
            // retained lines go to libmpv, or the failure is
            // said out loud -- never a silent stuck picture.
            if (LineLeasePolicy.isOneShotRecovery(reason)) {
                if (retryAttempt < LineLeasePolicy.MAX_SKIPPED_RETRIES) {
                    val delayMs = LineLeasePolicy.skippedRetryDelayMs(
                        refreshInFlight.value,
                        now - refreshInFlightSince.value,
                        now, refreshNextAllowedAt.value, manual,
                        LineLeasePolicy.staleMsForSite(site))
                        ?: 250L
                    android.util.Log.i("PureLiveNative",
                        "requestRefresh retryScheduled reason=$reason " +
                            "attempt=${retryAttempt + 1} delayMs=$delayMs")
                    val successSeqAtSchedule = refreshSuccessSeq.intValue
                    val manualEpochAtSchedule = manualSwitchEpoch.intValue
                    scope.launch {
                        kotlinx.coroutines.delay(delayMs)
                        // Room switched/left meanwhile: the retry
                        // belongs to the old room, drop it.
                        if (!showPlayer ||
                            currentSite.value != site ||
                            currentRoomId.value != roomId)
                            return@launch
                        if (LineLeasePolicy.shouldDropSkippedRetry(
                                successSeqAtSchedule,
                                refreshSuccessSeq.intValue,
                                manualEpochAtSchedule,
                                manualSwitchEpoch.intValue)) {
                            android.util.Log.i("PureLiveNative",
                                "requestRefresh retryDropped reason=$reason " +
                                    "recoveredByOtherRefresh")
                            return@launch
                        }
                        requestRefreshImpl(site, roomId, reason,
                            manual = manual, known = known,
                            retryAttempt = retryAttempt + 1)
                    }
                } else {
                    android.util.Log.w("PureLiveNative",
                        "requestRefresh retryExhausted reason=$reason")
                    val retained = pendingFallback.value
                    if (retained != null) {
                        pendingFallback.value = null
                        fallbackToMpv(retained.first, retained.second,
                            "重新取流被限流，已切 libmpv 兜底内核",
                            recoveryAutoPlay.value, recoveryEpoch.value)
                    } else {
                        engineNote = null
                        error = "线路失效且重新取流被限流，请手动刷新"
                    }
                }
            } else if (manual) {
                engineNote = "刷新进行中，请稍候…"
            }
            return false
        }
        val token = ++refreshSeq.intValue
        refreshInFlight.value = true
        refreshInFlightSince.value = now
        android.util.Log.i("PureLiveNative",
            "requestRefresh start reason=$reason site=$site room=$roomId manual=$manual")
        playSiteRoom(site, roomId, isRefresh = true, known = known,
            manualRefresh = manual,
            onRefreshDone = { ok ->
                if (token == refreshSeq.intValue) {
                    refreshInFlight.value = false
                    when (ok) {
                        true -> {
                            refreshFailures.intValue = 0
                            refreshNextAllowedAt.value = 0L
                            refreshSuccessSeq.intValue++
                        }
                        false -> {
                            val gap = LineLeasePolicy.renotifyMs(
                                refreshFailures.intValue)
                            refreshFailures.intValue++
                            refreshNextAllowedAt.value =
                                System.currentTimeMillis() + gap
                            android.util.Log.i("PureLiveNative",
                                "requestRefresh failed reason=$reason " +
                                    "failures=${refreshFailures.intValue} backoffMs=$gap")
                        }
                        null -> Unit // superseded: no backoff change
                    }
                }
            })
        return true
    }
    // Wire the early-callback bridge to the real implementation.
    requestRefreshRef.value = { site, roomId, reason ->
        requestRefreshImpl(site, roomId, reason)
    }
    fun playSummary(summary: RoomSummary) {
        // Stream URLs are signed and expire: never play a cached
        // list/search summary URL for Douyin. Every entry (list,
        // search, category, back into the same room) re-fetches
        // fresh lines through the enter API (user hard rule
        // 2026-12-27; ttwid session cookie reuse is fine, stream
        // URL zero-cache).
        if (summary.site == "抖音") {
            flvRefetchRoom.value = null
            android.util.Log.i("PureLiveNative",
                "douyinFreshFetch room=${summary.roomId} via=enterApi")
            playSiteRoom(summary.site, summary.roomId,
                known = SavedRoom(summary.site, summary.roomId,
                    summary.nickname, summary.title, 0,
                    summary.cover, summary.avatar))
            return
        }
        playRequestGen.value++ // invalidate any pending room fetch
        // Same per-room reset as playSiteRoom: no inherited
        // refresh backoff/single-flight from the previous room.
        refreshSeq.intValue++
        refreshInFlight.value = false
        refreshFailures.intValue = 0
        refreshNextAllowedAt.value = 0L
        openingRoom = false; pendingFallback.value = null
        // Qualities-only summaries (kuaishou all-hidden reps:
        // streamUrls empty, qualities carry lines) are playable
        // direct; gating on streamUrls alone discarded the lines
        // and sent the room through the 45s board scan.
        if (summary.streamUrls.isNotEmpty() ||
            summary.qualities.any {
                LinePolicy.cleanUrls(it.urls).isNotEmpty() }) {
            lastRefreshAt.value = 0L // per-room refresh throttle, see playSiteRoom
            currentSite.value = summary.site; currentRoomId.value = summary.roomId
            currentRoomInfo = SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar)
            currentAvatar = summary.avatar
            error = null; showPlayer = true
            videoWidth = 0; videoHeight = 0; hintWidth = 0; hintHeight = 0
            activity?.pipVideoWidth = 16; activity?.pipVideoHeight = 9
            // List-direct play (douyin/kuaishou) carries its own quality
            // ladder; without wiring it here the quality chips never
            // appear for the main entry path.
            qualities = summary.qualities.filter {
                LinePolicy.cleanUrls(it.urls).isNotEmpty() }
            val startQuality = preferredQuality(qualities, summary.site)?.cleaned()
            selectedQuality = startQuality?.effectiveId
            setGeometryHint(startQuality, "summary")
            // Current quality's lines are the failover/selector pool,
            // like the original; no usable ladder -> stream list
            // (no per-line codec metadata: unknown, user kernel).
            currentLines = startQuality?.urls.orEmpty()
                .ifEmpty { LinePolicy.cleanUrls(summary.streamUrls) }
            // Bare pool here too, same metadata rule as
            // playRoomLines (codec unknown, container by suffix).
            val (summaryCodecs, summaryFormats) =
                if (startQuality?.urls.isNullOrEmpty())
                    CodecKernelPolicy.barePoolMetadata(summary.site, currentLines)
                    else startQuality!!.codecs to startQuality!!.formats
            currentLineCodecs = summaryCodecs
            currentLineFormats = summaryFormats
            currentLineIndex = 0
            val referer = when (summary.site) {
                "抖音" -> "https://live.douyin.com/"
                "快手" -> "https://live.kuaishou.com/"
                else -> "https://live.bilibili.com/"
            }
            qualityHeaders = mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36",
                "Referer" to referer)
            android.util.Log.i("PureLiveNative",
                "summaryPlay site=${summary.site} room=${summary.roomId} qualities=${summary.qualities.size} " +
                    "lines=${currentLines.size} " +
                    "danmakuId=${if (summary.danmakuId.isNotEmpty()) "present" else "absent"}")
            startPlayback(currentLines, qualityHeaders, 0, "summary",
                codecs = currentLineCodecs, formats = currentLineFormats)
            favoritesStore.recordHistory(SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar))
            history = favoritesStore.history()
            favorites = favoritesStore.favorites()
            startSummaryDanmaku(summary)
        } else playSiteRoom(summary.site, summary.roomId, known = SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar))
    }
    // Smoke hook: open a room by id through the site fetch path
    // (douyin API-first / bilibili quality ladder proof in logs).
    LaunchedEffect(autoRoomId) {
        if (!autoRoomId.isNullOrEmpty()) {
            android.util.Log.i("PureLiveNative", "autoRoomId site=$initialSite room=$autoRoomId")
            playSiteRoom(initialSite ?: "抖音", autoRoomId)
        }
    }
    // (requestRefreshImpl/wiring is defined right after
    // playSiteRoom below; the old LaunchedEffect(refreshRequest)
    // consumer is gone -- triggers call directly.)
    // While libmpv plays (fallback or MPV kernel), it advances its
    // playlist itself; poll its real position so the line label
    // stays truthful, its decoded size so fullscreen orientation /
    // PiP aspect match the picture, and its pause state for the
    // play/pause icon and PiP entry.
    LaunchedEffect(useMpv, currentLines, mpvSession) {
        if (!useMpv) { activity?.mpvPlaying = false; return@LaunchedEffect }
        var sawLine = false
        var idleStreak = 0
        var mpvPlayingSinceMs = 0L
        var stallState = MpvStallPolicy.State()
        var lastSyncedSession: List<Any?>? = null
        while (true) {
            val idx = mpv.currentLineIndex(currentLines.size)
            if (idx != null) sawLine = true
            idleStreak = MpvIdlePolicy.nextStreak(sawLine, mpv.playlistPos(), idleStreak)
            // Stall: playlist-pos >= 0 but time-pos frozen >=12s
            // (hung connection / dead surface) -- idle never fires.
            val (nextStall, stalled) = MpvStallPolicy.next(
                    stallState, mpv.timePosSec(),
                    mpvUserWantsPlay.value, mpv.paused,
                    System.currentTimeMillis())
            stallState = nextStall
            if (stalled) android.util.Log.i("PureLiveNative",
                "mpvStall timePosFrozen recover")
            // Sustained mpv play (30s continuous, not stalled)
            // clears the refresh/codec budgets like Media3's
            // sustained-play reset does.
            val mpvNowMs = System.currentTimeMillis()
            if (idx != null && mpvUserWantsPlay.value &&
                !mpv.paused && !stalled) {
                if (mpvPlayingSinceMs == 0L)
                    mpvPlayingSinceMs = mpvNowMs
                else if (ReconnectPolicy.shouldResetBudget(
                        mpvPlayingSinceMs, mpvNowMs, true)) {
                    if (refreshRecoveries.intValue > 0 ||
                        codecRestores > 0)
                        android.util.Log.i("PureLiveNative",
                            "sustainedPlay budgetReset engine=mpv refresh=${refreshRecoveries.intValue} codec=$codecRestores")
                    refreshRecoveries.intValue = 0
                    codecRestores = 0
                    mpvPlayingSinceMs = mpvNowMs
                }
            } else mpvPlayingSinceMs = 0L
            if (MpvIdlePolicy.shouldResetRecoveries(
                    mpvRecoveries.intValue,
                    System.currentTimeMillis(), mpvLastRecoverAt.value) &&
                idx != null && !stalled) mpvRecoveries.intValue = 0
            if ((stalled && MpvIdlePolicy.shouldRecoverStall(
                    System.currentTimeMillis(), mpvLastRecoverAt.value,
                    mpvRecoveries.intValue)) ||
                MpvIdlePolicy.shouldRecover(
                    sawLine, idleStreak, mpvUserWantsPlay.value,
                    System.currentTimeMillis(), mpvLastRecoverAt.value,
                    mpvRecoveries.intValue)) {
                mpvLastRecoverAt.value = System.currentTimeMillis()
                mpvRecoveries.intValue++
                // Every mpv line ended/failed: without this the room
                // sat black forever, icon pretending to play, screen
                // kept on, dead picture entering PiP. Re-fetch like
                // the Media3 all-lines-failed path, pause intent kept.
                android.util.Log.i("PureLiveNative",
                    "mpvIdle allLinesEnded recover refresh=${currentRoomInfo != null}")
                captureRecoveryIntent()
                setPlayingUi(recoveryAutoPlay.value, "mpvIdleRecovery")
                activity?.mpvPlaying = false
                val idleInfo = currentRoomInfo
                if (idleInfo != null) {
                    // Retain the ended lines like the Media3 path:
                    // if the re-fetch itself fails, libmpv retries
                    // them instead of a bare "继续播放当前线路"
                    // error over a picture that already ended.
                    if (currentLines.isNotEmpty())
                        pendingFallback.value = currentLines to qualityHeaders
                    engineNote = "线路已结束，正在重新取流…"
                    // Direct call with captured room: the old
                    // effect bump never ran in the background,
                    // and this loop had already broken (no
                    // monitoring left) while waiting for it.
                    requestRefreshImpl(idleInfo.site, idleInfo.roomId, "mpvIdle")
                    syncPlaybackSession()
                } else {
                    mpvTerminal.value = true
                    deactivateMpvFocus()
                    setPlayingUi(false, "mpvIdleTerminal")
                    syncPlaybackSession()
                    error = "播放已结束或线路全部失效"
                }
                break
            }
            // Huya lease pre-refresh in mpv too: Media3's checker
            // returns early under fallback, so mpv huya lines were
            // cut at ~125s with only expired playlist mates left.
            if (currentSite.value == "虎牙" && mpvUserWantsPlay.value &&
                currentRoomInfo != null) {
                val url = currentLines.getOrNull(idx ?: currentLineIndex)
                val issued = url?.let {
                    com.muse.purelive.site.HuyaStreamUrls.signedAtMs(it) }
                val nowMs = System.currentTimeMillis()
                if (issued != null && url != null &&
                    LineLeasePolicy.shouldNotify(
                        nowMs - issued, url == mpvLeaseUrl.value,
                        nowMs - mpvLeaseAt.value,
                        refreshFailures.intValue) &&
                    nowMs - lastRefreshAt.value > 5_000) {
                    mpvLeaseUrl.value = url; mpvLeaseAt.value = nowMs
                    lastRefreshAt.value = nowMs
                    captureRecoveryIntent()
                    if (currentLines.isNotEmpty())
                        pendingFallback.value = currentLines to qualityHeaders
                    android.util.Log.i("PureLiveNative",
                        "huya mpv line lease nearing expiry, refreshing")
                    // No break: breaking killed stall/idle/lease
                    // monitoring for the whole fetch (and forever
                    // if the refresh was superseded); the
                    // single-flight guard prevents duplicates.
                    currentRoomInfo?.let { info ->
                        requestRefreshImpl(info.site, info.roomId, "mpvLease")
                    }
                    syncPlaybackSession()
                }
            }
            if (idx != null && idx != currentLineIndex) {
                currentLineIndex = idx
                android.util.Log.i("PureLiveNative", "mpv lineChanged index=$idx")
                // Forced FLV+HEVC start, mpv auto-advanced to an
                // ordinary line: restore the user's kernel on that
                // line (budgeted so a failing ordinary line cannot
                // ping-pong Media3<->libmpv forever).
                if (mpvForcedByCodec && codecRestores < 3 &&
                    currentLines.getOrNull(idx)?.let { url ->
                        !CodecKernelPolicy.decideLine(
                            playerKernelState.value, url,
                            currentLineCodecs.getOrElse(idx) { "" },
                            currentLineFormats.getOrElse(idx) { "" })
                            .forcedMpv &&
                        playerKernelState.value != PlayerKernel.MPV
                    } == true) {
                    codecRestores++
                    android.util.Log.i("PureLiveNative",
                        "kernel_auto restore index=$idx restores=$codecRestores")
                    startPlayback(currentLines, qualityHeaders, idx,
                        "codecRestore", autoPlay = mpvUserWantsPlay.value,
                        codecs = currentLineCodecs,
                        formats = currentLineFormats)
                    break
                }
            }
            mpv.videoSize()?.let { (w, h) ->
                if (w != videoWidth || h != videoHeight) {
                    videoWidth = w; videoHeight = h
                    activity?.pipVideoWidth = w; activity?.pipVideoHeight = h
                    android.util.Log.i("PureLiveNative",
                        "kernel=${PlayerKernelPolicy.logName(playerKernelState.value)} " +
                            "actualEngine=mpv mpvVideoSize ${w}x$h")
                }
            }
            // Icon/PiP follow user intent: a focus transient pause
            // flips mpv.paused but is not a user pause.
            setPlayingUi(mpvUserWantsPlay.value, "mpvPollIntent")
            activity?.mpvPlaying = mpvUserWantsPlay.value
            // Session tail sync, change-detected: mpv-internal
            // pause/end diverging from intent left the
            // notification reporting "playing" until the next
            // explicit operation. Sync only on change so this
            // does not startService every 2s poll.
            val (syncTitle, syncArtist) = currentMetadata()
            val sessionTuple = listOf<Any?>(
                syncTitle, syncArtist, mpv.paused,
                MpvSessionPolicy.hasMedia(useMpv, currentLines.size),
                mpvUserWantsPlay.value)
            if (sessionTuple != lastSyncedSession) {
                lastSyncedSession = sessionTuple
                syncPlaybackSession()
            }
            kotlinx.coroutines.delay(2_000)
        }
    }
    var tab by remember { mutableStateOf(initialTab) } // 0关注 1热门 2分区 3设置
    // Where settings was entered from, so leaving settings returns
    // there instead of always landing on 热门.
    var tabBeforeSettings by remember { mutableStateOf(1) }
    var historyBeforeSettings by remember { mutableStateOf(false) }
    var siteTab by remember { mutableStateOf(initialSite ?: "哔哩哔哩") }
    val hotStates = remember { mutableMapOf<String, HotPageState>() }
    val categoryStates = remember { mutableMapOf<String, CategoryPageState>() }
    var showSearch by remember { mutableStateOf(openSearch) }
    var showHistory by remember { mutableStateOf(openHistory) }
    var showMainMenu by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    // Smoke hook only: enter fullscreen after the auto room actually
    // opens. Starting fullscreen=true hid HotPage, so auto_first_room
    // never loaded and the rotation screenshots were blank white.
    LaunchedEffect(autoFullscreen, showPlayer) {
        if (autoFullscreen && showPlayer && !fullscreen) {
            fullscreen = true
            android.util.Log.i("PureLiveNative", "autoFullscreen entered after room open")
        }
    }
    // Back key: fullscreen -> exit fullscreen; playing -> stop and back to
    // the list (never straight to the launcher).
    BackHandler(enabled = fullscreen || showPlayer || openingRoom || showHistory) {
        when {
            fullscreen -> fullscreen = false
            // Cancel the in-flight open before page navigation:
            // from history, back used to only close history while
            // the slow fetch still popped the player up after.
            openingRoom && !showPlayer -> {
                // Cancel the pending room fetch instead of letting it
                // pop the player up after the user backed out.
                playRequestGen.value++
                openingRoom = false; engineNote = null
                android.util.Log.i("PureLiveNative", "open room cancelled")
            }
            showHistory && !showPlayer -> showHistory = false
            showPlayer -> {
                playRequestGen.value++
                openingRoom = false; pendingFallback.value = null
                showPlayer = false; currentRoomInfo = null; currentAvatar = null
                currentSite.value = null; currentRoomId.value = null
                setPlayingUi(false, "backToList")
                videoWidth = 0; videoHeight = 0
                hintWidth = 0; hintHeight = 0
                activity?.pipVideoWidth = 16; activity?.pipVideoHeight = 9
                qualities = emptyList(); selectedQuality = null
                currentLines = emptyList(); currentLineIndex = 0
                currentLineCodecs = emptyList(); currentLineFormats = emptyList()
                player.stop(); deactivateMpvFocus(); mpv.stop(); useMpv = false
                syncPlaybackSession()
                stopAllDanmaku(); clearDanmakuSession()
                danmakuMessages = emptyList(); danmakuStatus = null
                engineNote = null; error = null
                android.util.Log.i("PureLiveNative", "back to list")
            }
        }
    }
    // Non-player pages lock portrait (fullscreen/PiP excepted):
    // the lock used to exist only inside the player, so list
    // pages rotated landscape before the first room and after
    // leaving it.
    LaunchedEffect(showPlayer, inPip) {
        if (com.muse.purelive.player.OrientationPolicy
                .lockPortraitOutsidePlayer(showPlayer, inPip)) {
            activity?.let { act ->
                if (act.requestedOrientation !=
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                    act.requestedOrientation =
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    android.util.Log.i("PureLiveNative",
                        "orientation lockPortrait outsidePlayer")
                }
            }
        }
    }
    val darkTheme = ThemeModePolicy.isDark(themeMode, isSystemInDarkTheme())
    // System bar icon contrast follows the theme (dark icons on the
    // light background, light icons on dark/fullscreen). Without
    // this the platform theme's white icons sat on the light app
    // background and time/battery were unreadable (user 2026-12-19).
    SideEffect {
        activity?.window?.let { window ->
            val lightIcons = ThemeModePolicy.lightSystemBarIcons(darkTheme, fullscreen)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = lightIcons
            controller.isAppearanceLightNavigationBars = lightIcons
            @Suppress("DEPRECATION")
            window.statusBarColor = when {
                fullscreen -> android.graphics.Color.BLACK
                darkTheme -> android.graphics.Color.rgb(0x12, 0x12, 0x12)
                else -> android.graphics.Color.rgb(0xF6, 0xF7, 0xF8)
            }
            @Suppress("DEPRECATION")
            window.navigationBarColor = window.statusBarColor
        }
    }
    LaunchedEffect(darkTheme, fullscreen) {
        android.util.Log.i("PureLiveNative",
            "statusBarIcons light=${ThemeModePolicy.lightSystemBarIcons(darkTheme, fullscreen)} " +
                "darkTheme=$darkTheme fullscreen=$fullscreen")
    }
    // PiP RemoteAction routes through the exact icon-bar toggle;
    // params refresh on playing/size changes (aspect + icon).
    SideEffect {
        activity?.mpvEngineRef = mpv
        activity?.pipTogglePlay = {
            if (useMpv) {
                if (mpvUserWantsPlay.value) setMpvUserIntent(false)
                else mpvPlayPressed()
            } else {
                android.util.Log.i("PureLiveNative",
                    "togglePlay source=pip intent=${player.userIntent}")
                player.setUserIntent(!player.userIntent,
                    com.muse.purelive.player.PlaybackIntentPolicy
                        .REASON_REMOTE, "pip")
            }
        }
        activity?.pipIsPlaying = isPlayingUi
        activity?.mpvForegroundFocus = {
            if (com.muse.purelive.player.MpvAudioFocusPolicy
                    .shouldReRequestOnForeground(
                        mpvUserWantsPlay.value,
                        mpvAudioFocus.playbackBlocked,
                        useMpvState.value,
                        currentLines.isNotEmpty())) {
                android.util.Log.i("PureLiveNative",
                    "mpv foreground focus re-request")
                mpvAudioFocus.request()
            }
        }
    }
    // One resolved geometry for box, fullscreen family and PiP:
    // hint before the first frame, plausible decoder size after,
    // malformed decoder metadata never frames the picture.
    val geometry = com.muse.purelive.player.StreamGeometryPolicy.resolve(
        hintWidth, hintHeight, videoWidth, videoHeight)
    LaunchedEffect(geometry) {
        android.util.Log.i("PureLiveNative",
            "geometry source=${geometry.source} " +
                "effective=${geometry.width}x${geometry.height} " +
                "hint=${hintWidth}x$hintHeight " +
                "decoder=${videoWidth}x$videoHeight")
    }
    LaunchedEffect(isPlayingUi, geometry, useMpv) {
        activity?.pipVideoWidth = if (geometry.width > 0) geometry.width else 16
        activity?.pipVideoHeight = if (geometry.height > 0) geometry.height else 9
        activity?.updatePipParams()
    }
    MaterialTheme(colorScheme = if (darkTheme)
        darkColorScheme(primary = Color(0xFFFB7299), background = Color(0xFF121212), surface = Color(0xFF1E1E1E))
    else lightColorScheme(primary = Color(0xFFFB7299), background = Color(0xFFF6F7F8), surface = Color.White)) {
        if (inPip && showPlayer) {
            // PiP window: video only, no lists/nav/controls shrunk in.
            PlayerArea(
                player = player, mpv = mpv, useMpv = useMpv, fullscreen = true,
                danmakuSettings = danmakuSettings, danmakuMessages = danmakuMessages,
                danmakuStatus = danmakuStatus,
                onToggleDanmaku = { updateDanmakuSettings(danmakuSettings.copy(enabled = !danmakuSettings.enabled)) },
                onToggleFullscreen = { fullscreen = !fullscreen },
                pipMode = true,
                // Real stream shape: defaulting to 16:9 letterboxed
                // a portrait room inside its own PiP window.
                videoWidth = geometry.width, videoHeight = geometry.height,
                geometrySource = geometry.source,
                isPlaying = isPlayingUi,
                statusNote = error ?: engineNote,
                videoFit = videoFit, onVideoFit = ::updateVideoFit,
            )
        } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                // No bottom nav while playing: tapping it changed the
                // tab invisibly under the player/danmaku list, and it
                // stole height from the danmaku list. Back returns.
                if (!fullscreen && !showPlayer) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 8.dp) {
                    listOf("关注" to "★", "热门" to "🔥", "分区" to "▦", "设置" to "⚙").forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i && !showHistory, onClick = {
                                cancelOpenRoom()
                                if (i == 3 && (tab != 3 || showHistory)) {
                                    if (tab != 3) tabBeforeSettings = tab
                                    historyBeforeSettings = showHistory
                                }
                                tab = i; showHistory = false
                                if (BannerPolicy.shouldClearErrorOnNavigate(showPlayer))
                                    error = null
                            },
                            icon = { Text(icon) }, label = { Text(label) },
                        )
                    }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(if (fullscreen) PaddingValues(0.dp) else padding)
                .background(MaterialTheme.colorScheme.background)) {
                if (showPlayer) PlayerArea(
                    player = player, mpv = mpv, useMpv = useMpv, fullscreen = fullscreen,
                    danmakuSettings = danmakuSettings, danmakuMessages = danmakuMessages,
                    danmakuStatus = danmakuStatus,
                    onToggleDanmaku = { updateDanmakuSettings(danmakuSettings.copy(enabled = !danmakuSettings.enabled)) },
                    onToggleFullscreen = { fullscreen = !fullscreen },
                    videoWidth = geometry.width, videoHeight = geometry.height,
                geometrySource = geometry.source,
                    title = currentRoomInfo?.let { it.title.ifEmpty { it.nickname } } ?: "",
                    isPlaying = isPlayingUi,
                    onTogglePlay = {
                        if (useMpv) {
                            if (mpvUserWantsPlay.value)
                                setMpvUserIntent(false)
                            else mpvPlayPressed()
                        }
                        else {
                            android.util.Log.i("PureLiveNative",
                                "togglePlay source=icon intent=${player.userIntent}")
                            player.setUserIntent(!player.userIntent,
                                com.muse.purelive.player.PlaybackIntentPolicy
                                    .REASON_USER_REQUEST, "icon")
                        }
                    },
                    onRefresh = {
                        // Refresh = re-fetch lines for the same room,
                        // keeping quality/line/danmaku/info. Opening
                        // the room from scratch reset all of those and
                        // stripped the saved title/cover. A pasted
                        // stream URL has no room to re-fetch: restart
                        // the same stream instead of doing nothing.
                        val info = currentRoomInfo
                        captureRecoveryIntent()
                        if (info != null) {
                            lastRefreshAt.value = System.currentTimeMillis()
                            engineNote = "正在刷新线路…"
                            requestRefreshImpl(info.site, info.roomId,
                                "manual", manual = true, known = info)
                        } else if (currentLines.isNotEmpty()) {
                            engineNote = "正在刷新线路…"
                            startPlayback(currentLines, qualityHeaders,
                                currentLineIndex, "refreshUrl",
                                autoPlay = recoveryAutoPlay.value,
                                codecs = currentLineCodecs,
                                formats = currentLineFormats)
                        }
                    },
                    isFavorite = currentRoomInfo?.let { info ->
                        favorites.any { it.site == info.site && it.roomId == info.roomId }
                    } ?: false,
                    showFavorite = currentRoomInfo != null,
                    onToggleFavorite = {
                        currentRoomInfo?.let { info ->
                            SavedRoomPolicy.toggleFeedback(favoritesStore.toggleFavoriteOutcome(info)).also { fb ->
                                if (fb != null) error = fb
                                else if (error?.startsWith("收藏已满") == true ||
                                    error?.startsWith("这个房间信息不完整") == true) error = null
                            }
                            favorites = favoritesStore.favorites()
                        }
                    },
                    qualities = qualities, selectedQuality = selectedQuality,
                    onSelectQuality = { q -> selectQuality(q) },
                    lines = currentLines, currentLineIndex = currentLineIndex,
                    onSelectLine = { index -> selectLine(index) },
                    onOpenDanmakuSettings = { showDanmakuSettings = true },
                    onEnterPip = { if (currentLines.isNotEmpty()) activity?.enterPip() },
                    statusNote = error ?: engineNote,
                    videoFit = videoFit, onVideoFit = ::updateVideoFit,
                )
                if (!fullscreen) {
                    // No quality/line strip below or over the player:
                    // both are chosen only from the player icon bar
                    // dropdowns (user screenshot 2026-12-17).
                    if (showPlayer) currentRoomInfo?.let { info ->
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFFFB7299)),
                                contentAlignment = Alignment.Center) {
                                if (currentAvatar != null) AsyncImage(model = ImageUrlPolicy.normalize(currentAvatar),
                                    contentDescription = info.nickname,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Text(AvatarInitialPolicy.firstGrapheme(info.nickname), color = Color.White,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info.title.ifEmpty { info.nickname },
                                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (info.title.isEmpty() || info.title == info.nickname)
                                        "${info.site} · 房间 ${info.roomId}"
                                    else "${info.nickname} · ${info.site} · ${info.roomId}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            val isFav = favorites.any { it.site == info.site && it.roomId == info.roomId }
                            TextButton(onClick = {
                                SavedRoomPolicy.toggleFeedback(favoritesStore.toggleFavoriteOutcome(info)).also { fb ->
                                    if (fb != null) error = fb
                                    else if (error?.startsWith("收藏已满") == true ||
                                        error?.startsWith("这个房间信息不完整") == true) error = null
                                }
                                favorites = favoritesStore.favorites()
                            }) { Text(if (isFav) "★ 已关注" else "☆ 关注") }
                            TextButton(onClick = {
                                captureRecoveryIntent()
                                lastRefreshAt.value = System.currentTimeMillis()
                                engineNote = "正在刷新线路…"
                                requestRefreshImpl(info.site, info.roomId,
                                    "manual", manual = true, known = info)
                            }) { Text("刷新") }
                        }
                    }
                    if (!showPlayer) {
                        // Top bar (pure_live): menu at top-left, search
                        // pinned top-right, only outside the player.
                        // History lives in the left menu as its own
                        // page, not mixed into the favorites tab.
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                TextButton(onClick = { showMainMenu = true }) {
                                    Text("☰", style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                }
                                DropdownMenu(expanded = showMainMenu,
                                    onDismissRequest = { showMainMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("历史记录") },
                                        onClick = {
                                            cancelOpenRoom()
                                            showMainMenu = false; showHistory = true
                                            if (BannerPolicy.shouldClearErrorOnNavigate(showPlayer))
                                                error = null
                                            history = favoritesStore.history()
                                            android.util.Log.i("PureLiveNative",
                                                "openHistoryPage history=${history.size}")
                                        })
                                    DropdownMenuItem(
                                        text = { Text("设置") },
                                        onClick = {
                                            cancelOpenRoom()
                                            showMainMenu = false
                                            if (tab != 3 || showHistory) {
                                                if (tab != 3) tabBeforeSettings = tab
                                                historyBeforeSettings = showHistory
                                            }
                                            showHistory = false; tab = 3
                                            if (BannerPolicy.shouldClearErrorOnNavigate(showPlayer))
                                                error = null
                                        })
                                }
                            }
                            // No wordmark: a search box sits
                            // at the top instead (user 2026-12-17).
                            // Tapping it opens the search dialog.
                            Box(
                                Modifier.weight(1f).padding(end = 8.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { cancelOpenRoom(); showSearch = true }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                            ) {
                                Text("🔍 搜索主播 / 标题 / 房间号",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1)
                            }
                        }
                    }
                    // Banners are scoped to where they belong: a
                    // failed room open must not hang over Settings,
                    // and danmaku/engine notes only mean something
                    // in (or on the way into) the player.
                    if (showPlayer) danmakuStatus?.let {
                        Text(it, color = Color.Gray, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    }
                    if (BannerPolicy.shouldShowError(
                            showPlayer, showHistory, tab)) error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    }
                    if (showPlayer || openingRoom) engineNote?.let {
                        Text(it, color = Color(0xFFB26A00), style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    }
                    if (showPlayer) {
                        // pure_live layout: player on top, scrolling
                        // danmaku list below.
                        DanmakuList(danmakuMessages, danmakuSettings, Modifier.weight(1f))
                    } else Box(Modifier.weight(1f)) {
                    if (showHistory) HistoryPage(history,
                        onPlay = { saved -> playSiteRoom(saved.site, saved.roomId, known = saved) },
                        onClearHistory = { historyEpoch.intValue++; favoritesStore.clearHistory(); history = emptyList() },
                        onRemoveHistory = { saved ->
                            val key = saved.site to saved.roomId
                            historyRemovalEpochs.value =
                                historyRemovalEpochs.value +
                                    (key to ((historyRemovalEpochs.value[key] ?: 0) + 1))
                            favoritesStore.removeHistory(saved.site, saved.roomId)
                            history = favoritesStore.history()
                        })
                    else when (tab) {
                        3 -> SettingsPage(danmakuSettings, ::updateDanmakuSettings, themeMode, ::updateThemeMode,
                            playerKernel = playerKernel, onPlayerKernel = ::updatePlayerKernel,
                            shieldWords = shieldWords,
                            onAddShield = { updateShieldWords(DanmakuShieldPolicy.add(shieldWords, it)) },
                            onRemoveShield = { updateShieldWords(DanmakuShieldPolicy.remove(shieldWords, it)) },
                            onClearShield = { updateShieldWords(emptyList()) },
                            preferResolution = preferResolution,
                            onPreferResolution = { updatePreferResolution(false, it) },
                            preferResolutionCellular = preferResolutionCellular,
                            onPreferResolutionCellular = {
                                updatePreferResolution(true, it) },
                            videoFit = videoFit,
                            onVideoFit = ::updateVideoFit,
                            onExitSettings = {
                                tab = SettingsNavPolicy.exitTarget(tabBeforeSettings)
                                showHistory = historyBeforeSettings
                            })
                        0 -> FavoritesPage(favorites,
                            onPlay = { saved -> playSiteRoom(saved.site, saved.roomId, known = saved) },
                            onRemoveFavorite = { saved ->
                                favoritesStore.removeFavorite(saved.site, saved.roomId)
                                favorites = favoritesStore.favorites()
                            })
                        2 -> CategoriesPage(siteTab, onSiteChange = {
                            cancelOpenRoom()
                            siteTab = it
                            if (BannerPolicy.shouldClearErrorOnNavigate(showPlayer))
                                error = null
                        },
                            openingRoom = openingRoom,
                            onNavigate = { cancelOpenRoom() },
                            state = categoryStates.getOrPut(siteTab) { CategoryPageState() },
                            onPlay = { summary -> playSummary(summary) },
                            isFavorite = { summary -> favorites.any { it.site == summary.site && it.roomId == summary.roomId } },
                            onToggleFavorite = { summary ->
                                val feedback = SavedRoomPolicy.toggleFeedback(favoritesStore.toggleFavoriteOutcome(SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar)))
                                if (feedback != null) error = feedback
                                else if (error?.startsWith("收藏已满") == true ||
                                    error?.contains("信息不完整") == true)
                                    error = null
                                favorites = favoritesStore.favorites()
                            })
                        else -> HotPage(siteTab, autoFirstRoom, autoRoomIndex, onSiteChange = {
                            cancelOpenRoom()
                            siteTab = it
                            if (BannerPolicy.shouldClearErrorOnNavigate(showPlayer))
                                error = null
                        },
                            state = hotStates.getOrPut(siteTab) { HotPageState() },
                            onPlay = { summary -> playSummary(summary) },
                            isFavorite = { summary -> favorites.any { it.site == summary.site && it.roomId == summary.roomId } },
                            onToggleFavorite = { summary ->
                                val feedback = SavedRoomPolicy.toggleFeedback(favoritesStore.toggleFavoriteOutcome(SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar)))
                                if (feedback != null) error = feedback
                                else if (error?.startsWith("收藏已满") == true ||
                                    error?.contains("信息不完整") == true)
                                    error = null
                                favorites = favoritesStore.favorites()
                            })
                    }
                    }
                }
            }
        }
        if (showDanmakuSettings) {
            AlertDialog(
                onDismissRequest = { showDanmakuSettings = false },
                title = { Text("弹幕设置") },
                text = { DanmakuSettingsPanel(danmakuSettings, ::updateDanmakuSettings) },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { showDanmakuSettings = false }) { Text("关闭") } },
            )
        }
        if (showSearch) {
            SearchDialog(
                initialSite = siteTab,
                history = searchHistory,
                onRecordSearch = { site, keyword -> recordSearch(site, keyword) },
                onRemoveHistory = { entry ->
                    searchHistory = SearchHistoryPolicy.remove(searchHistory, entry)
                    appSettings.saveSearchHistory(searchHistory)
                },
                onClearHistory = {
                    searchHistory = emptyList(); appSettings.saveSearchHistory(searchHistory)
                },
                onDismiss = { showSearch = false },
                onPlayUrl = { u ->
                    if (tab == 3) tab = 1; showHistory = false
                    playRequestGen.value++
                    openingRoom = false; pendingFallback.value = null
                    currentSite.value = null; currentRoomId.value = null
                    qualities = emptyList(); selectedQuality = null
                    // No inherited shape/headers from the previous
                    // room: a portrait room's box must not frame this
                    // stream, and its Referer must not leak onto a
                    // later line-switch restart of the pasted URL.
                    videoWidth = 0; videoHeight = 0; hintWidth = 0; hintHeight = 0
                    activity?.pipVideoWidth = 16; activity?.pipVideoHeight = 9
                    qualityHeaders = emptyMap()
                    currentLines = listOf(u); currentLineIndex = 0
                    currentLineCodecs = emptyList(); currentLineFormats = emptyList()
                    stopAllDanmaku(); clearDanmakuSession()
                    danmakuMessages = emptyList(); danmakuStatus = null
                    error = null; currentRoomInfo = null; currentAvatar = null; showPlayer = true
                    startPlayback(listOf(u), emptyMap(), 0, "pastedUrl"); showSearch = false
                },
                onPlayRoom = { site, roomId -> if (tab == 3) tab = 1; showHistory = false; playSiteRoom(site, roomId); showSearch = false },
                onPlaySummary = { summary -> if (tab == 3) tab = 1; showHistory = false; playSummary(summary); showSearch = false },
                isFavorite = { summary -> favorites.any { it.site == summary.site && it.roomId == summary.roomId } },
                onToggleFavorite = { summary ->
                    val feedback = SavedRoomPolicy.toggleFeedback(favoritesStore.toggleFavoriteOutcome(SavedRoom(summary.site, summary.roomId, summary.nickname, summary.title, 0, summary.cover, summary.avatar)))
                    if (feedback != null) error = feedback
                    else if (error?.startsWith("收藏已满") == true ||
                        error?.contains("信息不完整") == true)
                        error = null
                    favorites = favoritesStore.favorites()
                },
            )
        }
        }
    }

}


@Composable
fun SavedRoomCard(
    saved: SavedRoom, onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    // pure_live RoomCard: 16:9 cover, site badge, avatar + title/nick.
    Card(
        Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)) {
                // Letter placeholder always underneath: a cover URL
                // that fails to load (expired CDN link) used to leave
                // a bare grey box; AsyncImage draws nothing on error,
                // so the placeholder shows through.
                Text(AvatarInitialPolicy.firstGrapheme(saved.nickname.ifEmpty { saved.roomId }),
                    color = Color(0xFF9E9E9E), style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.align(Alignment.Center))
                if (!saved.cover.isNullOrBlank()) AsyncImage(
                    model = ImageUrlPolicy.normalize(saved.cover), contentDescription = saved.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Text(saved.site, color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp))
                if (onRemove != null) TextButton(onClick = onRemove,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.45f),
                            RoundedCornerShape(10.dp)),
                    contentPadding = PaddingValues(
                        horizontal = 7.dp, vertical = 3.dp)) {
                    Text("✕", color = Color.White)
                }
            }
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!saved.avatar.isNullOrBlank()) AsyncImage(
                    model = ImageUrlPolicy.normalize(saved.avatar), contentDescription = saved.nickname,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.DarkGray),
                ) else Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFFB7299)),
                    contentAlignment = Alignment.Center) {
                    Text(AvatarInitialPolicy.firstGrapheme(saved.nickname.ifEmpty { saved.roomId }),
                        color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(saved.title.ifEmpty { saved.nickname.ifEmpty { saved.roomId } },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    // Opened-by-id entries can carry the title as the
                    // nickname with an empty title; don't print it twice.
                    Text(if (saved.title.isEmpty() || saved.nickname == saved.title)
                            "${saved.site} · 房间 ${saved.roomId}"
                        else saved.nickname.ifEmpty { "${saved.site} · 房间 ${saved.roomId}" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}

fun formatViewers(v: Long): String = ViewersPolicy.format(v)

@Composable
fun SiteTabs(site: String, onSiteChange: (String) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(RoomList.sites) { s ->
            val selected = site == s
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable { onSiteChange(s) }.padding(horizontal = 2.dp)) {
                Text(s, color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = if (selected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(28.dp).height(3.dp)
                    .background(if (selected) Color(0xFFFB7299) else Color.Transparent, RoundedCornerShape(2.dp)))
            }
        }
    }
}

@Composable
fun RoomCard(room: RoomSummary, isFavorite: Boolean, onClick: () -> Unit, onToggleFavorite: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                // Letter placeholder always underneath: blank covers
                // (douyin category rooms) and covers that fail to load
                // both showed an empty grey box; AsyncImage draws
                // nothing on error, so the placeholder shows through.
                Text(AvatarInitialPolicy.firstGrapheme(room.nickname.ifEmpty { room.title.ifEmpty { room.roomId } }),
                    color = Color(0xFF9E9E9E), style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.align(Alignment.Center))
                if (!room.cover.isNullOrBlank()) AsyncImage(
                    model = ImageUrlPolicy.normalize(room.cover), contentDescription = room.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Text(
                    // Several feeds report 0 viewers for live rooms;
                    // "🔥 0" reads as dead, "直播中" is the truth.
                    if (room.viewers > 0) "🔥 ${formatViewers(room.viewers)}" else "直播中",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(6.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
                // Black 45% backdrop like the viewer-count badge: a
                // bare white star vanished on bright covers.
                TextButton(onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.45f),
                            RoundedCornerShape(10.dp)),
                    contentPadding = PaddingValues(
                        horizontal = 7.dp, vertical = 3.dp)) {
                    Text(if (isFavorite) "★" else "☆", color = Color.White)
                }
            }
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!room.avatar.isNullOrBlank()) AsyncImage(
                    model = ImageUrlPolicy.normalize(room.avatar), contentDescription = room.nickname,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.DarkGray),
                ) else Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFFB7299)),
                    contentAlignment = Alignment.Center) {
                    Text(AvatarInitialPolicy.firstGrapheme(room.nickname.ifEmpty { room.roomId }), color = Color.White,
                        style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(room.title.ifEmpty { room.nickname.ifEmpty { room.roomId } }, color = MaterialTheme.colorScheme.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Text(room.nickname.ifEmpty { "${room.site} · 房间 ${room.roomId}" }, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
// Page state hoisted above the player: entering a room removes the
// list pages from composition, so remember(site) state was lost and
// Back from a category room landed on the first-level category page
// instead of the room list the user came from.
class HotPageState {
    var rooms by mutableStateOf<List<RoomSummary>>(emptyList())
    var status by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(1)
    var loading by mutableStateOf(false)
    var loadFailed by mutableStateOf(false)
    // Which kind of load failed: retrying a failed refresh as
    // load-more skipped the refresh and paged ahead instead.
    var failedAppend by mutableStateOf(false)
    // Standing refresh failure, separate from the transient status
    // line: an auto load-more must not swallow it (ListPagingPolicy).
    var refreshError by mutableStateOf<String?>(null)
    var endReached by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    // Hoisted with the rest of the page state: a remember() generation
    // reset on return from the player could collide with the previous
    // composition's in-flight request and let it overwrite the list.
    var loadGen = 0
    // Pull-refresh requested while a load-more was in flight:
    // queued once, run when that load ends (was silently dropped).
    var refreshQueued = false
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()
}
class CategoryPageState {
    var categories by mutableStateOf<List<LiveCategory>>(emptyList())
    var selectedParent by mutableStateOf<String?>(null)
    var selected by mutableStateOf<LiveCategory?>(null)
    var rooms by mutableStateOf<List<RoomSummary>>(emptyList())
    var status by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(1)
    var loadingRooms by mutableStateOf(false)
    var roomsFailed by mutableStateOf(false)
    var roomsFailedAppend by mutableStateOf(false)
    // Standing refresh failure (see HotPageState.refreshError).
    var roomsRefreshError by mutableStateOf<String?>(null)
    var roomsEndReached by mutableStateOf(false)
    var categoriesFailed by mutableStateOf(false)
    var categoriesRetry by mutableIntStateOf(0)
    // Retry value already handled: after one manual categories
    // retry, retry stayed > 0 and every return from the player
    // refetched categories and reset the selection to top level.
    var categoriesRetryHandled = 0
    var loaded by mutableStateOf(false)
    var loadGen = 0
    var refreshQueued = false
    var queuedCategory: LiveCategory? = null
    var loadingCategoryId: String? = null
    // Replaceable: a successful select/refresh swaps in a fresh
    // state (top of list) instead of carrying a deep scroll from
    // the previous category; returning from the player keeps it.
    var gridState by mutableStateOf(
        androidx.compose.foundation.lazy.grid.LazyGridState())
}

@Composable
fun RoomGrid(
    rooms: List<RoomSummary>, status: String?,
    isFavorite: (RoomSummary) -> Boolean,
    onPlay: (RoomSummary) -> Unit, onToggleFavorite: (RoomSummary) -> Unit,
    onRetry: (() -> Unit)? = null,
    loading: Boolean = false,
    endReached: Boolean = false,
    loadFailed: Boolean = false,
    refreshError: String? = null,
    onRefresh: (() -> Unit)? = null,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState = rememberLazyGridState(),
    onLoadMore: () -> Unit,
) {
    // Original pure_live list behaviour (EasyRefresh): pull down to
    // refresh, scroll near the end to load more automatically. No
    // bottom button bar taking space from the covers.
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(gridState, rooms.size, loading, endReached, loadFailed) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (ListPagingPolicy.shouldAutoLoadMore(
                        lastVisible, rooms.size, loading, endReached, loadFailed)) {
                    android.util.Log.i("PureLiveNative",
                        "autoLoadMore lastVisible=$lastVisible total=${rooms.size}")
                    currentOnLoadMore()
                }
            }
    }
    Column(Modifier.fillMaxSize()) {
        status?.let {
            // While rooms are on screen the pull indicator / grid footer
            // already shows progress; still surface failures (not the
            // transient loading text) so a failed page is never silent.
            // A standing refresh error stays up even during an append
            // load -- hiding it then was how it got swallowed.
            if (ListPagingPolicy.shouldShowStatus(
                    it, refreshError, rooms.isEmpty(), loading))
                Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                if (onRetry != null) {
                    OutlinedButton(onClick = onRetry) { Text("重新加载") }
                }
            }
        }
        PullToRefreshBox(
            isRefreshing = loading && rooms.isNotEmpty(),
            // Forward unconditionally: ListPagingPolicy queues a
            // refresh during load-more; guarding here dropped it
            // and made QUEUE_REFRESH unreachable.
            onRefresh = { onRefresh?.invoke() },
            modifier = Modifier.weight(1f),
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // Stable keys: load-more/refresh must not reshuffle covers.
                gridItems(rooms, key = { it.site + "|" + it.roomId }) { room ->
                    RoomCard(room, isFavorite(room), { onPlay(room) }, { onToggleFavorite(room) })
                }
                if (rooms.isNotEmpty() && (loading || endReached)) {
                    item(span = { GridItemSpan(2) }) {
                        Text(
                            if (endReached) "已到底，没有更多了" else "加载中…",
                            color = Color(0xFF9E9E9E),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HotPage(
    site: String, autoFirstRoom: Boolean = false, autoRoomIndex: Int = 0, onSiteChange: (String) -> Unit,
    onPlay: (RoomSummary) -> Unit,
    isFavorite: (RoomSummary) -> Boolean, onToggleFavorite: (RoomSummary) -> Unit,
    state: HotPageState,
) {
    var rooms by state::rooms
    var status by state::status
    var page by state::page
    var loading by state::loading
    var loadFailed by state::loadFailed
    var failedAppend by state::failedAppend
    var refreshError by state::refreshError
    var endReached by state::endReached
    // Only the latest list request may apply; a slow earlier request
    // (site switch, retry, load-more) must not overwrite newer results.
    val scope = rememberCoroutineScope()
    fun load(targetPage: Int, append: Boolean) {
        when (ListPagingPolicy.onLoadRequest(
                loading, append, state.refreshQueued)) {
            ListPagingPolicy.LoadRequestAction.IGNORE -> return
            ListPagingPolicy.LoadRequestAction.QUEUE_REFRESH -> {
                state.refreshQueued = true; return
            }
            ListPagingPolicy.LoadRequestAction.RUN -> Unit
        }
        loading = true; loadFailed = false
        if (!append) endReached = false
        // Manual refresh/retry clears the standing refresh error;
        // an append load must not (it used to swallow it).
        refreshError = ListPagingPolicy.refreshErrorOnLoadStart(
            refreshError, append)
        val gen = ++state.loadGen
        status = ListPagingPolicy.statusOnLoadStart(refreshError, append)
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { RoomList.fetch(site, targetPage) } }
                .onSuccess { list ->
                    if (gen != state.loadGen) return@onSuccess
                    loading = false; failedAppend = false
                    // A retry that succeeds marks the page loaded:
                    // cancellation had reset it, and without this
                    // every return from the player refetched and
                    // reset scroll despite a good list on screen.
                    state.loaded = true
                    val before = rooms.size
                    // Merge, don't distinctBy: a room reappearing
                    // on a later page takes the fresh fields
                    // (viewers/title/cover) at its shown position;
                    // first-page duplicates merge the same way
                    // instead of crashing the grid on duplicate keys.
                    rooms = ListPagingPolicy.mergePage(
                        if (append) rooms else emptyList(), list,
                        key = { it.site to it.roomId },
                        merge = RoomSearch::mergeFresh)
                    // A page that adds nothing new means the list ended;
                    // stop offering load-more instead of paging forever
                    // (douyin feed ignores page and repeats the same rooms).
                    if (append && rooms.size == before) endReached = true
                    page = targetPage
                    refreshError = ListPagingPolicy.refreshErrorOnSuccess(
                        refreshError, append)
                    status = ListPagingPolicy.statusOnSuccess(
                        refreshError, append, rooms.isEmpty(), "列表为空")
                    android.util.Log.i("PureLiveNative", "siteList site=$site count=${rooms.size}")
                    if (autoFirstRoom && !append && rooms.isNotEmpty()) onPlay(rooms.getOrElse(autoRoomIndex) { rooms.first() })
                    if (state.refreshQueued) {
                        state.refreshQueued = false; load(1, append = false)
                    }
                }
                .onFailure {
                    // Leaving for the player cancels this scope; that
                    // is not a load failure and must not paint a
                    // "cancelled" error + retry over the kept list.
                    if (it is CancellationException) {
                        if (!ListPagingPolicy.shouldApplyCancellation(gen, state.loadGen)) return@onFailure
                        loading = false
                        // Honour a queued pull-refresh instead of
                        // dropping it with the cancelled load.
                        when (ListPagingPolicy.queuedRefreshOnCancel(
                                state.refreshQueued, scope.isActive)) {
                            ListPagingPolicy.QueuedRefreshOnCancel.RUN_NOW -> {
                                state.refreshQueued = false
                                load(1, append = false)
                                return@onFailure
                            }
                            ListPagingPolicy.QueuedRefreshOnCancel
                                .KEEP_FOR_ENTRY -> Unit // entry effect runs it
                            ListPagingPolicy.QueuedRefreshOnCancel.NONE -> Unit
                        }
                        if (ListPagingPolicy.cancellationShowsFailure(rooms.isEmpty())) {
                            // First load cancelled by leaving the
                            // tab: surface retry like the category
                            // rooms path, and allow re-entry fetch.
                            state.loaded = false
                            loadFailed = true; failedAppend = false
                            status = "加载未完成"
                        } else if (status == "加载中…") status = null
                        return@onFailure
                    }
                    if (gen != state.loadGen) return@onFailure
                    loading = false; loadFailed = true; failedAppend = append
                    refreshError = ListPagingPolicy.refreshErrorOnFailure(
                        refreshError, append,
                        ErrorMessagePolicy.userMessage(it, "列表加载失败"))
                    status = ErrorMessagePolicy.userMessage(it, "列表加载失败")
                    android.util.Log.e("PureLiveNative", "siteList site=$site failed", it)
                    if (state.refreshQueued) {
                        state.refreshQueued = false; load(1, append = false)
                    }
                }
        }
    }
    // Returning from the player keeps the loaded list and scroll
    // position; only the first entry (or auto-room test) loads.
    LaunchedEffect(site) {
        // A refresh queued before a cancellation that took the
        // page away runs on return, ahead of the loaded check.
        if (state.refreshQueued) {
            state.refreshQueued = false
            state.loaded = true; load(1, append = false)
        } else if (!state.loaded || autoFirstRoom) {
            state.loaded = true; load(1, append = false)
        }
    }
    Column(Modifier.fillMaxSize()) {
        SiteTabs(site, onSiteChange)
        RoomGrid(rooms, status, isFavorite, onPlay, onToggleFavorite,
            // Retry the thing that failed: a failed load-more keeps
            // the loaded rooms and retries the next page, instead of
            // throwing the whole list away back to page 1.
            // Empty success also gets a retry: pull-refresh on an
            // empty grid is easy to miss, and a transient empty feed
            // otherwise stuck until the user switched sites.
            onRetry = if (loadFailed || (refreshError != null && !loading) ||
                    (rooms.isEmpty() && !loading &&
                    status != null && status != "加载中…")) ({
                val (target, append) = ListPagingPolicy.retryTarget(
                    rooms.isNotEmpty(), failedAppend, page,
                    hasRefreshError = refreshError != null)
                load(target, append)
            }) else null,
            loading = loading, endReached = endReached,
            loadFailed = ListPagingPolicy.blocksAutoLoadMore(loadFailed, failedAppend),
            refreshError = refreshError,
            onRefresh = { load(1, append = false) },
            gridState = state.gridState,
        ) { load(page + 1, append = true) }
    }
}

@Composable
fun CategoriesPage(
    site: String, onSiteChange: (String) -> Unit,
    onPlay: (RoomSummary) -> Unit,
    isFavorite: (RoomSummary) -> Boolean, onToggleFavorite: (RoomSummary) -> Unit,
    state: CategoryPageState,
    // While a room open is in flight, back must cancel the fetch
    // (App-level handler), not walk the category hierarchy.
    openingRoom: Boolean = false,
    // In-page navigation (parent/category/back) must also cancel
    // an in-flight open, like tab/site switches already do:
    // otherwise the slow fetch completed later and hijacked the
    // category page the user had just navigated to.
    onNavigate: () -> Unit = {},
) {
    var categories by state::categories
    var selectedParent by state::selectedParent
    var selected by state::selected
    var rooms by state::rooms
    var status by state::status
    var page by state::page
    var loadingRooms by state::loadingRooms
    var roomsFailed by state::roomsFailed
    var roomsFailedAppend by state::roomsFailedAppend
    var roomsRefreshError by state::roomsRefreshError
    var roomsEndReached by state::roomsEndReached
    var categoriesFailed by state::categoriesFailed
    var categoriesRetry by state::categoriesRetry
    // Only the latest category/room request may apply; switching
    // categories quickly must not let the previous category's rooms
    // overwrite the current one.
    val scope = rememberCoroutineScope()
    LaunchedEffect(site, categoriesRetry) {
        // Keep selection/rooms when returning from the player; only
        // fetch categories on first entry or an unhandled retry.
        if (!ListPagingPolicy.shouldFetchCategories(
                state.loaded, categoriesRetry, state.categoriesRetryHandled))
            return@LaunchedEffect
        state.categoriesRetryHandled = categoriesRetry
        state.loaded = true
        val gen = ++state.loadGen
        selected = null; selectedParent = null; rooms = emptyList()
        loadingRooms = false; roomsFailed = false; categoriesFailed = false
        roomsRefreshError = null
        status = "加载分区中…"
        runCatching { withContext(Dispatchers.IO) { Categories.fetch(site) } }
            .onSuccess {
                if (gen != state.loadGen) return@onSuccess
                categories = it
                status = if (it.isEmpty()) "分区为空" else null
                android.util.Log.i("PureLiveNative",
                    "categories site=$site parents=${it.map { c -> c.parentName }.distinct()} total=${it.size}")
            }
            .onFailure {
                if (it is CancellationException) {
                    if (!ListPagingPolicy.shouldApplyCancellation(gen, state.loadGen)) return@onFailure
                    // Left the page mid-fetch: allow the next entry
                    // to fetch again instead of sticking on
                    // "加载分区中…" forever (loaded was already true).
                    state.loaded = false
                    if (ListPagingPolicy.cancellationShowsFailure(categories.isEmpty())) {
                        categoriesFailed = true
                        status = "加载未完成"
                    } else if (status == "加载分区中…") status = null
                    return@onFailure
                }
                if (gen != state.loadGen) return@onFailure
                categoriesFailed = true
                android.util.Log.e("PureLiveNative",
                    "categories site=$site failed", it)
                status = ErrorMessagePolicy.userMessage(it, "分区加载失败")
            }
    }
    fun loadRooms(category: LiveCategory, targetPage: Int, append: Boolean) {
        if (loadingRooms && !append &&
            category.id != state.loadingCategoryId) {
            // Tapped a different category while the previous one's
            // rooms were still loading: supersede it instead of
            // queueing behind it and showing its rooms under the
            // new category's title.
            state.loadGen++; loadingRooms = false
            state.refreshQueued = false; state.queuedCategory = null
        }
        when (ListPagingPolicy.onLoadRequest(
                loadingRooms, append, state.refreshQueued)) {
            ListPagingPolicy.LoadRequestAction.IGNORE -> return
            ListPagingPolicy.LoadRequestAction.QUEUE_REFRESH -> {
                state.refreshQueued = true
                state.queuedCategory = category; return
            }
            ListPagingPolicy.LoadRequestAction.RUN -> Unit
        }
        loadingRooms = true; roomsFailed = false
        state.loadingCategoryId = category.id
        if (!append) roomsEndReached = false
        roomsRefreshError = ListPagingPolicy.refreshErrorOnLoadStart(
            roomsRefreshError, append)
        val gen = ++state.loadGen
        status = ListPagingPolicy.statusOnLoadStart(roomsRefreshError, append)
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Categories.rooms(category, targetPage) } }
                .onSuccess { list ->
                    if (gen != state.loadGen) return@onSuccess
                    loadingRooms = false; roomsFailedAppend = false
                    val before = rooms.size
                    rooms = ListPagingPolicy.mergePage(
                        if (append) rooms else emptyList(), list,
                        key = { it.site to it.roomId },
                        merge = RoomSearch::mergeFresh)
                    // Select/refresh success starts at the top:
                    // the hoisted grid state otherwise parked the
                    // new category at the old deep scroll and
                    // auto-appended. Append and return-from-player
                    // keep the position (no reset here).
                    if (ListPagingPolicy.shouldResetCategoryScroll(
                            if (append)
                                ListPagingPolicy.CategoryScrollEvent
                                    .APPEND_SUCCESS
                            else ListPagingPolicy.CategoryScrollEvent
                                .SELECT_OR_REFRESH_SUCCESS))
                        state.gridState =
                            androidx.compose.foundation.lazy.grid
                                .LazyGridState()
                    if (append && rooms.size == before) roomsEndReached = true
                    page = targetPage
                    roomsRefreshError = ListPagingPolicy
                        .refreshErrorOnSuccess(roomsRefreshError, append)
                    status = ListPagingPolicy.statusOnSuccess(
                        roomsRefreshError, append, rooms.isEmpty(),
                        "该分区暂无直播")
                    state.loadingCategoryId = null
                    if (state.refreshQueued) {
                        val queued = state.queuedCategory
                        state.refreshQueued = false
                        state.queuedCategory = null
                        if (queued != null) loadRooms(queued, 1, append = false)
                    }
                }
                .onFailure {
                    if (it is CancellationException) {
                        if (!ListPagingPolicy.shouldApplyCancellation(gen, state.loadGen)) return@onFailure
                        loadingRooms = false; state.loadingCategoryId = null
                        // Queued refresh survives cancellation:
                        // run now if the scope lives, else keep
                        // it for the next entry (queuedCategory
                        // retained either way until it runs).
                        when (ListPagingPolicy.queuedRefreshOnCancel(
                                state.refreshQueued, scope.isActive)) {
                            ListPagingPolicy.QueuedRefreshOnCancel.RUN_NOW -> {
                                val queued = state.queuedCategory
                                state.refreshQueued = false
                                state.queuedCategory = null
                                if (queued != null) {
                                    loadRooms(queued, 1, append = false)
                                    return@onFailure
                                }
                            }
                            else -> Unit
                        }
                        if (ListPagingPolicy.cancellationShowsFailure(rooms.isEmpty())) {
                            // Same blank-page trap as the hot list:
                            // surface a retry instead of empty grid.
                            roomsFailed = true; roomsFailedAppend = false
                            status = "加载未完成"
                        } else if (status == "加载中…") status = null
                        return@onFailure
                    }
                    if (gen != state.loadGen) return@onFailure
                    loadingRooms = false; roomsFailed = true
                    roomsFailedAppend = append
                    android.util.Log.e("PureLiveNative",
                        "categoryRooms site=$site failed", it)
                    roomsRefreshError = ListPagingPolicy
                        .refreshErrorOnFailure(roomsRefreshError, append,
                            ErrorMessagePolicy.userMessage(it, "加载失败"))
                    status = ErrorMessagePolicy.userMessage(it, "加载失败")
                    state.loadingCategoryId = null
                    if (state.refreshQueued) {
                        val queued = state.queuedCategory
                        state.refreshQueued = false
                        state.queuedCategory = null
                        if (queued != null) loadRooms(queued, 1, append = false)
                    }
                }
        }
    }
    // Back: rooms -> second level -> first level.
    fun backFromRooms() {
        state.loadGen++; loadingRooms = false; roomsFailed = false
        roomsRefreshError = null
        state.refreshQueued = false; state.queuedCategory = null
        state.loadingCategoryId = null
        val parentSubs = categories.count {
            it.parentName.ifEmpty { "其他" } == selectedParent }
        selected = null; rooms = emptyList(); status = null
        if (parentSubs <= 1) selectedParent = null
        android.util.Log.i("PureLiveNative",
            "categoryBack site=$site parent=$selectedParent")
    }
    BackHandler(enabled = !openingRoom && (selected != null || selectedParent != null)) {
        if (selected != null) backFromRooms() else selectedParent = null
    }
    val parents = remember(categories) {
        categories.groupBy { it.parentName.ifEmpty { "其他" } }.entries.toList()
    }
    Column(Modifier.fillMaxSize()) {
        SiteTabs(site, onSiteChange)
        val current = selected
        val parent = selectedParent
        when {
            current != null -> {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = { onNavigate(); backFromRooms() }) {
                        Text("← ${parent ?: "分区"}") }
                    Text(current.name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                }
                LaunchedEffect(current.id) {
                    android.util.Log.i("PureLiveNative",
                        "categoryRoomsPage site=$site parent=$parent category=${current.name} rooms=${rooms.size}")
                    // Refresh queued before a cancellation that
                    // took the page away runs on return.
                    if (state.refreshQueued &&
                        state.queuedCategory?.id == current.id) {
                        state.refreshQueued = false
                        state.queuedCategory = null
                        loadRooms(current, 1, append = false)
                    }
                }
                RoomGrid(rooms, status, isFavorite, onPlay, onToggleFavorite,
                    onRetry = if (roomsFailed ||
                            (roomsRefreshError != null && !loadingRooms) ||
                            (rooms.isEmpty() &&
                            !loadingRooms && status != null &&
                            status != "加载中…")) ({
                        val (target, append) = ListPagingPolicy.retryTarget(
                            rooms.isNotEmpty(), roomsFailedAppend, page,
                            hasRefreshError = roomsRefreshError != null)
                        loadRooms(current, target, append)
                    }) else null,
                    loading = loadingRooms, endReached = roomsEndReached,
                    loadFailed = ListPagingPolicy.blocksAutoLoadMore(
                        roomsFailed, roomsFailedAppend),
                    refreshError = roomsRefreshError,
                    onRefresh = { loadRooms(current, 1, append = false) },
                    gridState = state.gridState,
                ) {
                    loadRooms(current, page + 1, append = true)
                }
            }
            parent != null -> {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = { onNavigate(); selectedParent = null }) { Text("← 一级分类") }
                    Text(parent, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                }
                status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(categories.filter { it.parentName.ifEmpty { "其他" } == parent }) { category ->
                        Card(
                            Modifier.fillMaxWidth().clickable {
                                onNavigate()
                                selected = category; rooms = emptyList(); loadRooms(category, 1, append = false)
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        ) {
                            Column {
                                if (category.pic != null) AsyncImage(
                                    model = ImageUrlPolicy.normalize(category.pic), contentDescription = category.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                                ) else Box(
                                    Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(AvatarInitialPolicy.firstGrapheme(category.name),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                }
                                Text(category.name, color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(6.dp))
                            }
                        }
                    }
                }
            }
            else -> {
                status?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                        if (categoriesFailed || (categories.isEmpty() && it != "加载分区中…")) {
                            OutlinedButton(onClick = { categoriesRetry++ }) { Text("重新加载") }
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(parents) { (name, subs) ->
                        Card(
                            Modifier.fillMaxWidth().clickable {
                                onNavigate()
                                selectedParent = name
                                // A parent with only itself (douyin 聊天/音乐…)
                                // opens its rooms directly, like the
                                // official site tabs, no dead second level.
                                if (subs.size == 1) {
                                    selected = subs.first(); rooms = emptyList()
                                    loadRooms(subs.first(), 1, append = false)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(name, color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                // Only douyin carries the parent itself as
                                // a child; other sites' children are all
                                // real subcategories (size-1 undercounted).
                                Text(subs.count { it.name != name }
                                    .let { if (it == 0) "全部直播" else "$it 个分区" },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                                Text(subs.filter { it.name != name }.take(3)
                                    .joinToString(" · ") { it.name },
                                    color = Color(0xFF9E9E9E), maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesPage(
    favorites: List<SavedRoom>,
    onPlay: (SavedRoom) -> Unit,
    onRemoveFavorite: (SavedRoom) -> Unit,
) {
    // Favorites tab shows favorites only; watch history is its own
    // page from the top-left menu, like pure_live.
    LaunchedEffect(favorites) {
        android.util.Log.i("PureLiveNative",
            "favoritesPage favorites=${favorites.size} " +
                "covers=${favorites.count { !it.cover.isNullOrBlank() }}")
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("我的关注 (${favorites.size})", color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium)
        }
        if (favorites.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("暂无关注，在热门列表点 ☆ 添加", color = Color.Gray)
            }
        }
        gridItems(favorites, key = { "fav|" + it.site + "|" + it.roomId }) { saved ->
            SavedRoomCard(saved, { onPlay(saved) },
                onRemove = { onRemoveFavorite(saved) })
        }
    }
}

@Composable
fun HistoryPage(
    history: List<SavedRoom>,
    onPlay: (SavedRoom) -> Unit, onClearHistory: () -> Unit,
    onRemoveHistory: (SavedRoom) -> Unit,
) {
    LaunchedEffect(history) {
        android.util.Log.i("PureLiveNative",
            "historyPage history=${history.size} " +
                "covers=${history.count { !it.cover.isNullOrBlank() }}")
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("观看历史 (${history.size}/50)", color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                if (history.isNotEmpty()) TextButton(onClick = onClearHistory) { Text("清空") }
            }
        }
        if (history.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("暂无观看历史", color = Color.Gray)
            }
        }
        // Stored history caps at 50; showing only 30 hid the rest.
        gridItems(history, key = { "his|" + it.site + "|" + it.roomId }) { saved ->
            SavedRoomCard(saved, { onPlay(saved) },
                onRemove = { onRemoveHistory(saved) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchDialog(
    initialSite: String = "哔哩哔哩",
    history: List<SearchHistoryEntry> = emptyList(),
    onRecordSearch: (String, String) -> Unit = { _, _ -> },
    onRemoveHistory: (SearchHistoryEntry) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onDismiss: () -> Unit,
    onPlayUrl: (String) -> Unit,
    onPlayRoom: (String, String) -> Unit,
    onPlaySummary: (RoomSummary) -> Unit,
    isFavorite: (RoomSummary) -> Boolean = { false },
    onToggleFavorite: (RoomSummary) -> Unit = {},
) {
    // Start on the site the user is browsing: defaulting to bilibili
    // made a search from the kuaishou tab silently search bilibili.
    var site by remember { mutableStateOf(
        if (initialSite in RoomList.sites) initialSite else "哔哩哔哩") }
    LaunchedEffect(Unit) {
        android.util.Log.i("PureLiveNative", "searchDialog site=$site")
    }
    var input by remember { mutableStateOf("") }
    // Focus the field on open so the keyboard is already up:
    // tapping the top search box then tapping the dialog field
    // again was a dead second tap.
    val inputFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { inputFocus.requestFocus() }
    }
    var inputError by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<RoomSummary>?>(null) }
    var resultsExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Only the latest search may apply; switching site/keyword mid-flight
    // must not let a stale result list land.
    var searchGen by remember { mutableIntStateOf(0) }
    // In-flight search job + sequence. Cancelling the job stops the
    // coroutine, but blocking IO inside RoomList.search cannot be
    // un-sent; the sequence is passed down so a superseded search
    // stops between phases and never writes the kuaishou pool cache.
    val searchJobState = remember { mutableStateOf<Job?>(null) }
    val searchSeq = remember { AtomicLong(0L) }
    fun cancelSearch() {
        searchSeq.incrementAndGet()
        searchJobState.value?.cancel()
        searchJobState.value = null
    }
    // Closing the dialog (any path) cancels the search instead of
    // leaving it running against a dismissed dialog.
    DisposableEffect(Unit) {
        onDispose { cancelSearch() }
    }
    fun runKeywordSearch(rawSearchSite: String, rawKeyword: String) {
        // Stale/corrupt history entries can carry an unknown site;
        // searching it threw "不支持的站点" with no chip selected.
        val searchSite = if (rawSearchSite in RoomList.sites) rawSearchSite else site
        // Search exactly what history stores: a >100-char keyword
        // used to search in full but record truncated, so tapping
        // the history row searched a different keyword.
        val keyword = SearchHistoryPolicy.truncateKeyword(rawKeyword)
        // A new search supersedes an in-flight one (generation guard
        // below); blocking it made history taps during a slow search
        // silently do nothing.
        if (keyword.isEmpty()) return
        site = searchSite; input = keyword
        onRecordSearch(searchSite, keyword)
        // New search cancels the old one outright (not just its
        // right to apply): two kuaishou board sweeps racing wasted
        // ~100 requests and the older could write the pool cache.
        cancelSearch()
        val seq = searchSeq.incrementAndGet()
        val gen = ++searchGen
        searching = true; results = null; inputError = null
        resultsExpanded = false
        searchJobState.value = scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    RoomList.search(searchSite, keyword, seq) {
                        !SearchSessionPolicy.isSuperseded(
                            seq, searchSeq.get())
                    }
                }
            }.onSuccess { found ->
                if (gen == searchGen) {
                    searching = false; results = found
                    android.util.Log.i("PureLiveNative",
                        "keywordSearch site=$searchSite hits=${found.size}")
                }
            }.onFailure {
                if (it is CancellationException) {
                    if (gen == searchGen) searching = false
                } else if (gen == searchGen) {
                    searching = false
                    android.util.Log.e("PureLiveNative",
                        "keywordSearch site=$searchSite failed", it)
                    inputError = "搜索失败：" +
                        ErrorMessagePolicy.userMessage(it, "网络错误")
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { cancelSearch(); onDismiss() },
        title = { Text("搜索 / 输入房间") },
        text = {
            // Scrollable: landscape + keyboard used to push the
            // field/results off-screen with no way to reach them.
            Column(Modifier.heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())) {
                // FlowRow, not a scrolling LazyRow: with 5 sites the
                // last chip (快手) sat off-screen, so the selected
                // site was invisible exactly when it mattered.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoomList.sites.forEach { s ->
                        FilterChip(selected = site == s, onClick = {
                            if (s == site) return@FilterChip
                            // Reset searching too: bumping the generation
                            // alone left the button stuck on "搜索中…"
                            // forever, since the in-flight result was
                            // discarded without clearing the flag.
                            cancelSearch()
                            site = s; results = null; searchGen++
                            searching = false; inputError = null
                            resultsExpanded = false
                        }, label = { Text(s) })
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it; inputError = null
                        // Editing invalidates shown results and a
                        // search still in flight; leaving either
                        // invited tapping a room that no longer
                        // matches the keyword.
                        if (SearchSessionPolicy.invalidateOnEdit(
                                searching, results != null)) {
                            cancelSearch()
                            results = null; searchGen++; searching = false
                        }
                    },
                    label = { Text("主播名 / 标题关键词，或房间号 / 链接 / 直播流") },
                    isError = inputError != null,
                    supportingText = inputError?.let { { Text(it) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            // A pasted link submitted from the keyboard
                            // opens the room/stream; keyword-searching
                            // the URL text (and recording it as history)
                            // never found anything.
                            if (SearchSessionPolicy.isLinkLikeInput(input)) {
                                when (val parsed = com.muse.purelive.site
                                    .RoomLinkParser.parse(input, site)) {
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Stream -> onPlayUrl(parsed.url)
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Room ->
                                        onPlayRoom(parsed.site, parsed.roomId)
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Invalid ->
                                        inputError = parsed.message
                                }
                            } else runKeywordSearch(site, input)
                        }),
                    modifier = Modifier.fillMaxWidth()
                        .focusRequester(inputFocus),
                )
                Spacer(Modifier.height(8.dp))
                // Stacked full-width: side by side, the two long
                // labels either squeezed into a 3-line oval or
                // truncated (screenshots 2026-12-17).
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = input.isNotBlank() && !searching,
                        onClick = {
                            // Same link routing as keyboard submit:
                            // keyword-searching a pasted URL (and
                            // recording it as history) found nothing.
                            if (SearchSessionPolicy.isLinkLikeInput(input)) {
                                when (val parsed = com.muse.purelive.site
                                    .RoomLinkParser.parse(input, site)) {
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Stream -> onPlayUrl(parsed.url)
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Room ->
                                        onPlayRoom(parsed.site, parsed.roomId)
                                    is com.muse.purelive.site.RoomLinkParser
                                        .Result.Invalid ->
                                        inputError = parsed.message
                                }
                            } else runKeywordSearch(site, input)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (searching) "搜索中…" else "按主播名/标题搜索",
                        maxLines = 1) }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        // A pasted room link determines the site itself; an
                        // unrecognised link stays in the dialog with a reason
                        // instead of failing later as a garbage room id.
                        when (val parsed = com.muse.purelive.site.RoomLinkParser.parse(input, site)) {
                            is com.muse.purelive.site.RoomLinkParser.Result.Stream ->
                                onPlayUrl(parsed.url)
                            is com.muse.purelive.site.RoomLinkParser.Result.Room ->
                                onPlayRoom(parsed.site, parsed.roomId)
                            is com.muse.purelive.site.RoomLinkParser.Result.Invalid ->
                                inputError = parsed.message
                        }
                    }) { Text("播放房间号/链接", maxLines = 1) }
                }
                Text(
                    "按主播名/标题搜索该站正在直播的房间，精确匹配优先；" +
                        "没搜到可能是主播未开播，可直接输房间号/链接。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (history.isNotEmpty() && results == null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索历史", style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearHistory) { Text("清空") }
                    }
                    Column(Modifier.heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())) {
                        history.forEach { entry ->
                            Row(Modifier.fillMaxWidth()
                                .clickable { runKeywordSearch(entry.site, entry.keyword) }
                                .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.keyword, Modifier.weight(1f), maxLines = 1,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(entry.site,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { onRemoveHistory(entry) }) { Text("✕") }
                            }
                            HorizontalDivider()
                        }
                    }
                }
                results?.let { found ->
                    Spacer(Modifier.height(8.dp))
                    if (found.isEmpty()) {
                        Text("未找到匹配的直播间（可能未开播）")
                    } else {
                        Text(
                            if (found.size > SearchSessionPolicy.RESULT_PAGE &&
                                !resultsExpanded)
                                "共 ${found.size} 个直播间，显示前 ${SearchSessionPolicy.RESULT_PAGE} 个"
                            else "共 ${found.size} 个直播间",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(
                            Modifier.heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            found.take(SearchSessionPolicy
                                .visibleResultCount(found.size, resultsExpanded))
                                .forEach { room ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { onPlaySummary(room) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.width(96.dp).aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                                        // Placeholder underneath, same
                                        // failed-cover fallback as cards.
                                        Text(AvatarInitialPolicy.firstGrapheme(
                                                room.nickname.ifEmpty {
                                                    room.title.ifEmpty { room.roomId } }),
                                            color = Color(0xFF9E9E9E),
                                            style = MaterialTheme.typography
                                                .titleMedium,
                                            modifier = Modifier
                                                .align(Alignment.Center))
                                        if (!room.cover.isNullOrBlank()) AsyncImage(
                                            model = ImageUrlPolicy.normalize(room.cover),
                                            contentDescription = room.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        // Douyin search nicknames can be
                                        // deliberately empty: fall back
                                        // like the cards instead of a
                                        // blank first line.
                                        Text(room.nickname.ifEmpty {
                                                room.title.ifEmpty { room.roomId } },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1)
                                        Text(room.title.ifEmpty {
                                                "${room.site} · 房间 ${room.roomId}" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1)
                                        Text(if (room.viewers > 0)
                                                "🔥 ${formatViewers(room.viewers)} 人观看"
                                            else "直播中",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1)
                                    }
                                    // Favorite straight from search
                                    // results, like the room cards:
                                    // finding an anchor then having
                                    // to enter the room to star it
                                    // lost the moment.
                                    TextButton(
                                        onClick = { onToggleFavorite(room) },
                                        contentPadding = PaddingValues(
                                            horizontal = 7.dp,
                                            vertical = 3.dp)) {
                                        Text(if (isFavorite(room)) "★"
                                            else "☆",
                                            style = MaterialTheme
                                                .typography.titleMedium)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                        if (SearchSessionPolicy.canExpandResults(
                                found.size, resultsExpanded)) {
                            TextButton(onClick = { resultsExpanded = true }) {
                                Text("展开全部 ${found.size} 个")
                            }
                        } else if (resultsExpanded &&
                            found.size > SearchSessionPolicy.RESULT_PAGE) {
                            TextButton(onClick = { resultsExpanded = false }) {
                                Text("收起")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(
            onClick = { cancelSearch(); onDismiss() }) { Text("关闭") } },
    )
}

@Composable
fun PlayerArea(
    player: LivePlayer, mpv: MpvEngine, useMpv: Boolean, fullscreen: Boolean,
    danmakuSettings: DanmakuSettings, danmakuMessages: List<DanmakuMessage>, danmakuStatus: String?,
    onToggleDanmaku: () -> Unit, onToggleFullscreen: () -> Unit,
    pipMode: Boolean = false,
    videoWidth: Int = 0, videoHeight: Int = 0,
    geometrySource: String = "unknown",
    title: String = "",
    isPlaying: Boolean = false,
    onTogglePlay: () -> Unit = {},
    onRefresh: () -> Unit = {},
    isFavorite: Boolean = false,
    // False for a pasted stream URL: there is no room to favorite,
    // and a dead ☆ button that silently does nothing reads as broken.
    showFavorite: Boolean = true,
    onToggleFavorite: () -> Unit = {},
    qualities: List<QualityOption> = emptyList(),
    selectedQuality: String? = null,
    onSelectQuality: (QualityOption) -> Unit = {},
    lines: List<String> = emptyList(),
    currentLineIndex: Int = 0,
    onSelectLine: (Int) -> Unit = {},
    onOpenDanmakuSettings: () -> Unit = {},
    onEnterPip: () -> Unit = {},
    videoFit: VideoFitMode = VideoFitMode.CONTAIN,
    onVideoFit: (VideoFitMode) -> Unit = {},
    // Fullscreen hides the banners below the player; without an
    // overlay a terminal failure was just a black screen.
    statusNote: String? = null,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var volumeRemainder by remember { mutableFloatStateOf(0f) }
    // Control bars (pure_live icon bar) auto-hide; tap toggles.
    var controlsVisible by remember { mutableStateOf(true) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showLineMenu by remember { mutableStateOf(false) }
    var showFitMenu by remember { mutableStateOf(false) }
    // Ordinary button taps poke this tick to restart the auto-hide
    // timer; before, only visibility/menu changes rekeyed it and
    // the bar vanished 4s after appearing however much it was used.
    var controlsResetTick by remember { mutableIntStateOf(0) }
    fun pokeControls(action: () -> Unit) {
        controlsResetTick = PlayerControlsPolicy.nextTick(controlsResetTick)
        action()
    }
    val portraitVideo = com.muse.purelive.player.OrientationPolicy
        .isPortraitVideo(videoWidth, videoHeight)
    // Pause auto-hide while a quality/line menu is open: hiding the
    // bar under its own dropdown closed the menu mid-choice. Closing
    // the menu restarts the 4s timer.
    // Entering/leaving fullscreen shows the bars again: double-tap
    // fullscreen with bars hidden left no visible way out but back.
    LaunchedEffect(fullscreen) { controlsVisible = true }
    // Fullscreen status banner expiry: informational notes
    // (libmpv 内核播放中 / 继续播放当前线路 / 重连中…) used to sit
    // over the picture for the whole room like terminal errors.
    // They now expire after StatusBannerPolicy.INFO_TTL_MS and
    // follow the control bars; terminal errors stay.
    var bannerShownAt by remember { mutableLongStateOf(0L) }
    var bannerTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(statusNote) {
        bannerShownAt = System.currentTimeMillis()
        if (statusNote != null &&
            StatusBannerPolicy.classify(statusNote) ==
                StatusBannerPolicy.Kind.INFO) {
            kotlinx.coroutines.delay(StatusBannerPolicy.INFO_TTL_MS + 100)
            bannerTick++ // recompose so the expired note leaves
        }
    }
    LaunchedEffect(controlsVisible, fullscreen, showQualityMenu,
        showLineMenu, showFitMenu, controlsResetTick) {
        if (PlayerControlsPolicy.shouldAutoHide(
                controlsVisible, showQualityMenu, showLineMenu,
                showFitMenu)) {
            kotlinx.coroutines.delay(PlayerControlsPolicy.AUTO_HIDE_MS)
            controlsVisible = false
        }
    }
    // Keep screen on while actually playing, like pure_live. A paused
    // or errored player left the screen burning indefinitely before.
    DisposableEffect(activity, isPlaying) {
        if (isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            android.util.Log.i("PureLiveNative", "keepScreenOn on")
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            android.util.Log.i("PureLiveNative", "keepScreenOn off")
        }
    }
    // Brightness gesture is per-playback: restore the system
    // brightness when leaving the player instead of leaving the
    // whole app dimmed/brightened.
    DisposableEffect(activity) {
        onDispose {
            activity?.let { act ->
                val attrs = act.window.attributes
                if (attrs.screenBrightness >= 0f) {
                    attrs.screenBrightness =
                        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    act.window.attributes = attrs
                    android.util.Log.i("PureLiveNative", "brightness restored")
                }
            }
        }
    }
    // Fullscreen-only 180-degree flip: sensorLandscape flips by
    // itself, but sensorPortrait does not flip upside-down on many
    // devices, so explicitly request the reverse direction when the
    // phone is flipped. Listener exists only in fullscreen and only
    // ever requests the same family (landscape<->reverseLandscape,
    // portrait<->reversePortrait); it never enters/leaves
    // fullscreen and never switches portrait<->landscape.
    val sizeKnown = com.muse.purelive.player.OrientationPolicy
        .sizeKnown(videoWidth, videoHeight)
    DisposableEffect(activity, pipMode, fullscreen, portraitVideo, sizeKnown) {
        // Unknown size: no flip listener either -- guessing the
        // family from 0x0 flipped cross-family once size arrived.
        if (pipMode || !fullscreen || !sizeKnown || activity == null)
            return@DisposableEffect onDispose {}
        val listener = object : android.view.OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                val flip = com.muse.purelive.player.OrientationPolicy
                    .flipOrientation(portraitVideo, degrees) ?: return
                val requested = when (flip) {
                    com.muse.purelive.player.OrientationPolicy.FlipOrientation.LANDSCAPE ->
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    com.muse.purelive.player.OrientationPolicy.FlipOrientation.REVERSE_LANDSCAPE ->
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                    com.muse.purelive.player.OrientationPolicy.FlipOrientation.PORTRAIT ->
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    com.muse.purelive.player.OrientationPolicy.FlipOrientation.REVERSE_PORTRAIT ->
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
                }
                if (activity.requestedOrientation != requested) {
                    activity.requestedOrientation = requested
                    android.util.Log.i("PureLiveNative",
                        "flip180 portraitVideo=$portraitVideo degrees=$degrees " +
                            "flip=$flip requested=$requested")
                }
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
    // Key on family, not exact size: a quality switch changing
    // 720x1280->540x960 re-ran this and overwrote the explicit
    // 180-degree flip request back to sensor orientation.
    LaunchedEffect(fullscreen, pipMode, portraitVideo, sizeKnown) {
        // PiP must not force orientation / hide system bars on the host.
        if (pipMode) return@LaunchedEffect
        activity?.let { act ->
            // No auto enter/leave fullscreen and no portrait<->landscape
            // switching on rotation. Inside fullscreen, sensorLandscape /
            // sensorPortrait only flips the picture 180 degrees within
            // the same family (volume keys up <-> down), so the picture
            // stays upright whichever way the phone is flipped.
            val fullscreenOrientation = com.muse.purelive.player.OrientationPolicy
                .fullscreenOrientationOrNull(videoWidth, videoHeight)
            // Fullscreen with unknown size requests no new
            // orientation: guessing landscape from 0x0 then flipping
            // cross-family when a portrait size arrived rotated the
            // UI twice. Bars still hide below.
            if (!fullscreen || fullscreenOrientation != null) {
                act.requestedOrientation = when {
                    // Outside fullscreen there is no auto rotation:
                    // tilting neither enters fullscreen nor switches
                    // the app to landscape.
                    !fullscreen -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    fullscreenOrientation ==
                        com.muse.purelive.player.OrientationPolicy.FullscreenOrientation.SENSOR_PORTRAIT ->
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }
            android.util.Log.i("PureLiveNative",
                "orientation fullscreen=$fullscreen portraitVideo=$portraitVideo " +
                    "mode=${if (fullscreen) fullscreenOrientation else "PORTRAIT_LOCKED"} " +
                    "requested=${act.requestedOrientation} " +
                    "video=${videoWidth}x${videoHeight}")
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    // Natural fit / letterbox, never crop or zoom: the outer box is
    // black, the video surface inside is sized to the stream aspect
    // and centred, so a portrait stream shows its whole picture
    // (user 2026-12-17: portrait playback was cropped/zoomed).
    // Portrait box is full width at the stream aspect (9:16 on a
    // 390dp phone = 390x693, no side bars); the old 560dp height cap
    // at full width fitted the surface to 315dp wide -- a narrow
    // pillar with black bars (user 2026-12-22). The danmaku list
    // below keeps the remaining height and scrolls; fullscreen
    // fills the screen in the stream's own orientation.
    val streamRatio = if (videoWidth > 0 && videoHeight > 0)
        videoWidth.toFloat() / videoHeight.toFloat() else 16f / 9f
    LaunchedEffect(streamRatio, fullscreen, portraitVideo, videoFit) {
        android.util.Log.i("PureLiveNative",
            "aspectFit mode=$videoFit label=${VideoFitPolicy.label(videoFit)} " +
                "ratio=$streamRatio " +
                "video=${videoWidth}x${videoHeight} source=$geometrySource " +
                "fullscreen=$fullscreen")
    }
    // 填充屏幕 stretches inside the surface rect on both kernels;
    // every other mode keeps the original aspect inside its rect.
    LaunchedEffect(videoFit, useMpv) {
        if (useMpv) mpv.setKeepAspect(!VideoFitPolicy.stretches(videoFit))
    }
    // Known shape (hint or decoder): full width at the stream's
    // own ratio, portrait and landscape alike -- the old fixed
    // 16:9 landscape box pillarboxed 4:3 streams (1920x1440 douyin
    // PC rooms) into a narrow strip, and an unknown shape keeps
    // the 16:9 placeholder only until hint/decoder lands.
    val boxModifier = when {
        fullscreen -> Modifier.fillMaxSize()
        sizeKnown -> Modifier.fillMaxWidth().aspectRatio(streamRatio)
        else -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    }
    // Fullscreen crop root cause (user 2026-12-17: portrait normal,
    // fullscreen zoomed/cropped): fillMaxSize().aspectRatio() gave
    // the surface EXACT box constraints, so AspectRatioFrameLayout
    // could not letterbox and the picture was scaled to fill/crop.
    // Size the surface explicitly to the largest stream-aspect
    // rectangle inside the box (original default fit): whole
    // picture, black bars, never enlarged past the screen.
    BoxWithConstraints(
        // clipToBounds: 居中裁剪/适应高度/适应宽度 surface rects
        // overflow the box and must crop at its edges, centred.
        boxModifier.clipToBounds().background(Color.Black)
            .pointerInput(fullscreen, pipMode) {
                // PiP is picture-only: drags there changed volume /
                // brightness with no hint, taps flipped invisible
                // control state.
                if (!com.muse.purelive.player.PlayerGesturePolicy
                        .gesturesEnabled(pipMode)) return@pointerInput
                detectVerticalDragGestures(
                    onDragStart = { volumeRemainder = 0f },
                    onDragEnd = { gestureHint = null; volumeRemainder = 0f },
                    // System-cancelled drag (call, notification
                    // shade, nav gesture) never fires onDragEnd:
                    // the volume/brightness hint stayed over the
                    // picture for the rest of the room.
                    onDragCancel = { gestureHint = null; volumeRemainder = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val leftSide = change.position.x < size.width / 2f
                        if (leftSide) {
                            activity?.let { act ->
                                val attrs = act.window.attributes
                                val systemBrightness = runCatching {
                                    android.provider.Settings.System.getInt(
                                        act.contentResolver,
                                        android.provider.Settings.System.SCREEN_BRIGHTNESS)
                                }.getOrDefault(-1)
                                val current = com.muse.purelive.player
                                    .BrightnessGesturePolicy.initial(
                                        attrs.screenBrightness, systemBrightness)
                                val next = (current - dragAmount / size.height).coerceIn(0.01f, 1f)
                                attrs.screenBrightness = next
                                act.window.attributes = attrs
                                gestureHint = "亮度 ${(next * 100).toInt()}%"
                            }
                        } else {
                            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val (step, remainder) = com.muse.purelive.player.VolumeGesturePolicy
                                .accumulate(volumeRemainder, dragAmount, size.height, max)
                            volumeRemainder = remainder
                            val next = (current + step).coerceIn(0, max)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            gestureHint = "音量 ${(next * 100 / max.coerceAtLeast(1))}%"
                        }
                    },
                )
            }
            .pointerInput(fullscreen, pipMode) {
                if (!com.muse.purelive.player.PlayerGesturePolicy
                        .gesturesEnabled(pipMode)) return@pointerInput
                detectTapGestures(
                    onTap = {
                        // Diagnostic: smoke double-tap failures were
                        // indistinguishable from taps never arriving
                        // (two singleTaps = injection gap past the
                        // double-tap timeout; none = wrong coords).
                        android.util.Log.i("PureLiveNative",
                            "singleTap controlsVisible=${!controlsVisible}")
                        controlsVisible = !controlsVisible
                    },
                    // Double-tap toggles fullscreen (user 2026-12-17),
                    // never pause/play: pause stays on the icon-bar
                    // button only. PiP is already picture-only, so a
                    // double-tap there must not flip the host state.
                    onDoubleTap = {
                        if (!pipMode) {
                            android.util.Log.i("PureLiveNative",
                                "doubleTapFullscreen from=$fullscreen to=${!fullscreen}")
                            onToggleFullscreen()
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current.density
        val (fitWidth, fitHeight) = VideoFitPolicy.surfaceSize(
            videoFit, maxWidth.value, maxHeight.value, streamRatio,
            intrinsicWidthDp = if (videoWidth > 0 && density > 0f)
                videoWidth / density else 0f)
            .let { it.first.dp to it.second.dp }
        // requiredSize, not size: size coerces to the box
        // constraints, so 居中裁剪/适应宽度 rects taller than the
        // box were clamped back to contain height and the picture
        // pillarboxed exactly like 默认比例 (v0.10.1 smoke
        // screenshots: COVER content 1920px = CONTAIN). Overflow
        // is centred and cropped by clipToBounds on the box.
        val videoModifier = Modifier.requiredSize(fitWidth, fitHeight)
            .onSizeChanged { measured ->
                android.util.Log.i("PureLiveNative",
                    "aspectFitMeasured mode=$videoFit " +
                        "measured=${measured.width}x${measured.height}px " +
                        "fullscreen=$fullscreen")
            }
        LaunchedEffect(fitWidth, fitHeight, fullscreen, videoFit) {
            android.util.Log.i("PureLiveNative",
                "aspectFitSurface mode=$videoFit box=${maxWidth}x$maxHeight " +
                    "fitted=${fitWidth}x$fitHeight ratio=$streamRatio " +
                    "fullscreen=$fullscreen")
        }
        if (useMpv) {
            MpvSurface(mpv, videoModifier)
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player.exoPlayer
                        // Custom pure_live-style icon bar below replaces
                        // the stock controller (which hid every action).
                        useController = false
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                // 填充屏幕 = RESIZE_MODE_FILL (stretch, like the
                // original); other modes FIT inside the rect that
                // already encodes their geometry. update{} so a
                // mode switch applies to the playing stream at once.
                update = { view ->
                    view.resizeMode = if (VideoFitPolicy.stretches(videoFit))
                        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = videoModifier,
            )
        }
        if (danmakuSettings.enabled) FlyingDanmaku(danmakuMessages, danmakuSettings, Modifier.fillMaxSize())
        if (!pipMode && controlsVisible) {
            // Top bar: title + PiP (pure_live player header).
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = Color.White, maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f))
                PlayerIconButton("⧉", "悬浮窗") { pokeControls(onEnterPip) }
            }
            // Bottom icon bar like pure_live: pause / refresh / follow /
            // danmaku toggle / danmaku settings / rotate / quality /
            // fullscreen.
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                PlayerIconButton(if (isPlaying) "❚❚" else "▶",
                    if (isPlaying) "暂停" else "播放") { pokeControls(onTogglePlay) }
                PlayerIconButton("⟳", "刷新") { pokeControls(onRefresh) }
                if (showFavorite) PlayerIconButton(if (isFavorite) "★" else "☆",
                    if (isFavorite) "已关注" else "关注") { pokeControls(onToggleFavorite) }
                PlayerIconButton("弹",
                    if (danmakuSettings.enabled) "弹幕开" else "弹幕关") { pokeControls(onToggleDanmaku) }
                PlayerIconButton("弹⚙", "弹幕设置") { pokeControls(onOpenDanmakuSettings) }
                // No ladder (pasted URL, douyin fallback): a 清晰度
                // button that opens nothing reads as broken, hide it
                // like the line selector hides with one line.
                if (qualities.isNotEmpty()) Box {
                    PlayerIconButton(qualities.firstOrNull { it.effectiveId == selectedQuality }?.label ?: "清晰度", "清晰度") {
                        pokeControls {
                            showQualityMenu = true
                            android.util.Log.i("PureLiveNative",
                                "qualityMenuOpen tiers=${qualities.size} selected=$selectedQuality " +
                                    "selectedLabel=${qualities.firstOrNull { it.effectiveId == selectedQuality }?.label}")
                        } }
                    DropdownMenu(expanded = showQualityMenu,
                        onDismissRequest = { showQualityMenu = false }) {
                        qualities.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(
                                    (if (q.effectiveId == selectedQuality) "✓ " else "") + q.label) },
                                onClick = { pokeControls {
                                    showQualityMenu = false; onSelectQuality(q) } },
                            )
                        }
                    }
                }
                // Line selector next to quality, like the original
                // control bar; only when there is a choice (>1 line).
                if (LinePolicy.shouldShowSelector(lines.size)) Box {
                    PlayerIconButton(
                        LinePolicy.currentLabel(currentLineIndex, lines.size), "线路") {
                        pokeControls {
                            showLineMenu = true
                            android.util.Log.i("PureLiveNative",
                                "lineMenuOpen lines=${lines.size} current=$currentLineIndex")
                        } }
                    DropdownMenu(expanded = showLineMenu,
                        onDismissRequest = { showLineMenu = false }) {
                        lines.forEachIndexed { index, url ->
                            DropdownMenuItem(
                                text = { Text(
                                    (if (index == currentLineIndex) "✓ " else "") +
                                        LinePolicy.label(index, url)) },
                                onClick = { pokeControls {
                                    showLineMenu = false; onSelectLine(index) } },
                            )
                        }
                    }
                }
                // Picture ratio (original videoFit panel button):
                // menu of the six modes, current checked, applies
                // to the playing surface immediately.
                Box {
                    PlayerIconButton("▭", VideoFitPolicy.label(videoFit)) {
                        pokeControls {
                            showFitMenu = true
                            android.util.Log.i("PureLiveNative",
                                "videoFitMenuOpen current=$videoFit")
                        } }
                    DropdownMenu(expanded = showFitMenu,
                        onDismissRequest = { showFitMenu = false }) {
                        VideoFitMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(
                                    (if (mode == videoFit) "✓ " else "") +
                                        VideoFitPolicy.label(mode)) },
                                onClick = { pokeControls {
                                    showFitMenu = false; onVideoFit(mode) } },
                            )
                        }
                    }
                }
                PlayerIconButton("⛶", if (fullscreen) "退出全屏" else "全屏") {
                    pokeControls(onToggleFullscreen) }
            }
        }
        if (pipMode) statusNote?.let {
            // Terminal/recovery state must be visible in PiP too,
            // not a silent black window.
            if (StatusBannerPolicy.classify(it) ==
                StatusBannerPolicy.Kind.TERMINAL)
                Text(it, color = Color.White, maxLines = 2,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.55f),
                            RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp))
        }
        if (fullscreen && !pipMode) statusNote?.let {
            // bannerTick read: expiry recomposition re-evaluates.
            val bannerVisible = bannerTick >= 0 &&
                StatusBannerPolicy.isVisible(
                    it, bannerShownAt, System.currentTimeMillis(),
                    controlsVisible)
            if (bannerVisible) Text(it, color = Color.White, maxLines = 2,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = 36.dp, start = 16.dp, end = 16.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
        gestureHint?.let {
            Text(it, color = Color.White,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

@Composable
fun PlayerIconButton(icon: String, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        // Bigger touch target: icon+label alone was ~30dp tall and
        // easy to miss-tap next to the neighbouring controls.
        modifier = Modifier.clickable { onClick() }
            .widthIn(min = 40.dp).padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        Text(icon, color = Color.White, fontSize = 17.sp, maxLines = 1)
        Text(label, color = Color.White, fontSize = 9.sp, maxLines = 1)
    }
}


/** One flying message with everything its animation needs captured
 * at entry: later arrivals, resizes (fullscreen toggle) or settings
 * changes must not restart, speed up or slow down a message that is
 * already on screen. */
private data class FlyingEntry(
    val msg: DanmakuMessage,
    val track: Int,
    val textPx: Int,
    val startXPx: Int,
    val durationMs: Int,
    // Captured at entry like duration/textPx: rendering with the
    // live fontSize/step made in-flight messages jump tracks,
    // vanish early (tail past the old textPx) or overlap when the
    // user dragged the danmaku settings sliders mid-flight.
    val fontSizeSp: Float,
    val stepPx: Float,
)

/** Danmaku flying across the video (飘屏), like pure_live: each new
 * message gets a track in the top area and scrolls right-to-left at
 * the one global speed (DanmakuSettingsPolicy.FLYING_SPEED_DP_PER_SEC
 * x user multiplier), linear from entry to exit. tween's default
 * FastOutSlowIn easing made every message start slow, surge across
 * the middle and slow at the end (device report 2026-12-21). */
@Composable
fun FlyingDanmaku(messages: List<DanmakuMessage>, settings: DanmakuSettings, modifier: Modifier = Modifier) {
    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    // Backlog present at first composition (danmaku toggled back on
    // mid-room) must not replay as fresh flying messages; only
    // messages arriving after this point fly.
    val seen = remember { mutableStateOf<Long?>(messages.maxOfOrNull { it.id }) }
    var flying by remember { mutableStateOf<List<FlyingEntry>>(emptyList()) }
    // Per-track moment the previous message's tail clears the entry
    // edge; a track takes a new message only after that, so at
    // uniform speed same-track texts can never overlap.
    val trackClearAt = remember { LongArray(8) }
    // Speed/font change clears in-flight entries + track-clear
    // table: entries capture speed/font at entry, so mixed
    // speeds on one track caught up and overlapped, and clear
    // times were computed for a speed tails were not moving at.
    var prevFlyingSpeed by remember { mutableStateOf<Float?>(null) }
    var prevFlyingFont by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(settings.speed, settings.fontSize) {
        if (DanmakuSettingsPolicy.shouldClearFlying(
                prevFlyingSpeed, prevFlyingFont,
                settings.speed, settings.fontSize)) {
            flying = emptyList()
            trackClearAt.fill(0L)
            android.util.Log.i("PureLiveNative",
                "danmaku_flying cleared speed=${settings.speed} font=${settings.fontSize}")
        }
        prevFlyingSpeed = settings.speed
        prevFlyingFont = settings.fontSize
    }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    LaunchedEffect(messages, widthPx, heightPx, settings.area, settings.fontSize) {
        if (widthPx <= 0) return@LaunchedEffect
        val lastSeen = seen.value
        val fresh = if (lastSeen == null) messages.takeLast(8)
            else messages.filter { it.id > lastSeen }
        if (messages.isNotEmpty()) seen.value = messages.maxOf { it.id }
        if (fresh.isNotEmpty()) {
            val stepPx = with(density) { (settings.fontSize * 1.9f).sp.toPx() }
            val tracks = DanmakuSettingsPolicy
                .tracksForHeight(settings.area, heightPx, stepPx)
            val nowMs = System.currentTimeMillis()
            val assigned = flying.toMutableList()
            fresh.forEach { m ->
                // Safety cap: drop the new message, never one that
                // is already flying (takeLast made mid-screen
                // messages vanish in busy rooms).
                if (assigned.size >= 60) return@forEach
                val track = DanmakuSettingsPolicy.pickClearTrack(
                    trackClearAt.take(tracks), nowMs) ?: return@forEach
                // Measured width, not chars x fontSize: Latin text
                // is narrower than 1em/char, so the tail left early
                // and the track freed too late (and vice versa).
                val textPx = textMeasurer.measure(
                    m.text, TextStyle(fontSize = settings.fontSize.sp),
                ).size.width
                trackClearAt[track] = nowMs + DanmakuSettingsPolicy
                    .trackClearDelayMs(settings.speed, textPx, density.density)
                assigned += FlyingEntry(
                    msg = m,
                    track = track,
                    textPx = textPx,
                    startXPx = widthPx,
                    durationMs = DanmakuSettingsPolicy.flyingDurationMs(
                        settings.speed, widthPx, textPx, density.density),
                    fontSizeSp = settings.fontSize,
                    stepPx = stepPx,
                )
            }
            flying = assigned
        }
    }
    Box(modifier.onSizeChanged { widthPx = it.width; heightPx = it.height }
        .clipToBounds()) {
        flying.forEach { entry ->
            key(entry.msg.id) {
                val anim = remember { Animatable(entry.startXPx.toFloat()) }
                LaunchedEffect(entry.msg.id) {
                    android.util.Log.i("PureLiveNative",
                        "danmaku_flying durationMs=${entry.durationMs} startX=${entry.startXPx} textPx=${entry.textPx}")
                    // LinearEasing is the whole point: constant px/s
                    // from the first frame to the last.
                    anim.animateTo(
                        -entry.textPx.toFloat(),
                        tween(entry.durationMs, easing = LinearEasing),
                    )
                    flying = flying.filter { it.msg.id != entry.msg.id }
                }
                Text(
                    entry.msg.text, maxLines = 1,
                    color = Color(0xFF000000 or entry.msg.colorRgb.toLong()).copy(alpha = settings.opacity),
                    fontSize = entry.fontSizeSp.sp,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        shadow = if (settings.stroke) androidx.compose.ui.graphics.Shadow(
                            Color.Black, androidx.compose.ui.geometry.Offset(1f, 1f), 2f) else null),
                    modifier = Modifier.offset {
                        // Track step in px, not sp-as-px: on a 3x
                        // display tracks overlapped into one band.
                        IntOffset(anim.value.toInt(),
                            (12 + entry.track * entry.stepPx).toInt())
                    },
                )
            }
        }
    }
}

/** Scrolling danmaku list below the player, newest at the
 * bottom, like pure_live's portrait layout.
 *
 * Mechanism (third iteration, device-verified failures first):
 * per-message animateScroll cancelled itself in busy rooms; the
 * pinned machine + scrollToItem(last, Int.MAX_VALUE) left new
 * messages below the viewport; reverseLayout alone also does
 * NOT anchor -- the v0.9.86 smoke log showed firstVisible
 * growing in lockstep with size (24@40, 44@60, 64@80), i.e. the
 * viewport stayed on the same old items. What works is
 * reverseLayout (newest at index 0, bottom edge) plus an
 * instant scrollToItem(0, 0) on every new message: target and
 * offset are unambiguous, no animation to cancel, no huge
 * offset to overflow. A manual drag away from the bottom sets
 * manualAway (reading old danmaku, never yanked); dragging
 * back to the bottom clears it and following resumes. */
@Composable
fun DanmakuList(messages: List<DanmakuMessage>, settings: DanmakuSettings, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    var manualAway by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        state.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                // Finger down: pause snapping immediately, or new
                // danmaku yank the list from under the finger.
                is androidx.compose.foundation.interaction.DragInteraction.Start ->
                    manualAway = DanmakuFollowPolicy.manualAwayOnDragStart()
                is androidx.compose.foundation.interaction.DragInteraction.Stop,
                is androidx.compose.foundation.interaction.DragInteraction.Cancel ->
                    manualAway = DanmakuFollowPolicy.manualAwayAfterDragEnd(
                        state.firstVisibleItemIndex,
                        state.isScrollInProgress)
                else -> Unit
            }
        }
    }
    // Fling settle: finger-up can happen while still near the
    // bottom, then the fling lands on old danmaku; re-judge only
    // once scrolling fully stops.
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) manualAway =
                DanmakuFollowPolicy.manualAwayAfterScrollSettled(
                    state.firstVisibleItemIndex)
        }
    }
    val newestId = messages.lastOrNull()?.id
    LaunchedEffect(newestId) {
        if (newestId == null) {
            manualAway = false
        } else if (DanmakuFollowPolicy.shouldSnapToLatest(manualAway)) {
            state.scrollToItem(0, 0)
            if (newestId == 1L || newestId % 20L == 0L) {
                android.util.Log.i("PureLiveNative",
                    "danmaku_follow snap newestId=$newestId " +
                        "size=${messages.size} " +
                        "firstVisible=${state.firstVisibleItemIndex} " +
                        "offset=${state.firstVisibleItemScrollOffset}")
            }
        }
    }
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Text("弹幕", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (!settings.enabled) {
            Text("弹幕已关闭", color = Color.Gray,
                modifier = Modifier.padding(horizontal = 16.dp))
        } else LazyColumn(state = state, reverseLayout = true,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(DanmakuFollowPolicy.newestFirst(messages), key = { it.id }) { msg ->
                Text(
                    if (msg.user.isEmpty()) msg.text else "${msg.user}：${msg.text}",
                    fontSize = (settings.fontSize - 1f).coerceAtLeast(12f).sp,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Preferred-resolution option chips (original resolutions list);
 * FlowRow so all five stay visible on narrow screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreferResolutionChips(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 8.dp)) {
        PreferResolutionPolicy.OPTIONS.forEach { option ->
            FilterChip(selected = selected == option,
                onClick = { onSelect(option) },
                label = { Text(option) })
        }
    }
}

/** Settings tab, two levels (user 2026-12-21): level 1 is the
 * entry list only (icon / name / current-value summary / arrow);
 * tapping an entry opens its sub-page with the actual options.
 * Back from a sub-page returns to the entry list, back again
 * leaves settings. All pre-refactor blocks live in exactly one
 * sub-page; storage keys and defaults are untouched. */
@Composable
fun SettingsPage(
    settings: DanmakuSettings, onChange: (DanmakuSettings) -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM, onThemeMode: (ThemeMode) -> Unit = {},
    playerKernel: PlayerKernel = PlayerKernel.AUTO,
    onPlayerKernel: (PlayerKernel) -> Unit = {},
    shieldWords: List<String> = emptyList(),
    onAddShield: (String) -> Unit = {},
    onRemoveShield: (String) -> Unit = {},
    onClearShield: () -> Unit = {},
    preferResolution: String = PreferResolutionPolicy.DEFAULT,
    onPreferResolution: (String) -> Unit = {},
    preferResolutionCellular: String = PreferResolutionPolicy.DEFAULT,
    onPreferResolutionCellular: (String) -> Unit = {},
    videoFit: VideoFitMode = VideoFitMode.CONTAIN,
    onVideoFit: (VideoFitMode) -> Unit = {},
    onExitSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    var section by remember { mutableStateOf<SettingsSection?>(null) }
    BackHandler {
        when (SettingsNavPolicy.backAction(section)) {
            SettingsNavPolicy.BackAction.TO_LIST ->
                section = SettingsNavPolicy.back(section)
            SettingsNavPolicy.BackAction.EXIT_SETTINGS -> onExitSettings()
        }
    }
    val versionName = remember {
        runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (section == null) {
            Text("设置", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            SettingsNavPolicy.entries.forEach { entry ->
                val summary = when (entry) {
                    SettingsSection.APPEARANCE -> ThemeModePolicy.label(themeMode)
                    SettingsSection.PLAYER_KERNEL -> PlayerKernelPolicy.label(playerKernel)
                    SettingsSection.VIDEO_FIT -> VideoFitPolicy.label(videoFit)
                    SettingsSection.RESOLUTION -> "$preferResolution / 移动 $preferResolutionCellular"
                    SettingsSection.DANMAKU ->
                        if (settings.enabled) "开 · 字号 ${settings.fontSize.toInt()}" else "关"
                    SettingsSection.SHIELD_WORDS -> "${shieldWords.size} 个"
                    SettingsSection.NOTIFICATION -> "后台播放时显示"
                    SettingsSection.ABOUT -> "Easy-live $versionName"
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                        .clickable { section = entry }
                        .padding(vertical = 14.dp)) {
                    Text(entry.icon, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.width(36.dp))
                    Text(entry.title, color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                    Text(summary, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(" ›", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            return@Column
        }
        val current = section!!
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()) {
            Text("‹", color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.clickable { section = SettingsNavPolicy.back(section) }
                    .padding(end = 12.dp))
            Text(current.title, color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        when (current) {
            SettingsSection.APPEARANCE -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(selected = themeMode == mode, onClick = { onThemeMode(mode) },
                            label = { Text(ThemeModePolicy.label(mode)) })
                    }
                }
            }
            SettingsSection.PLAYER_KERNEL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerKernel.entries.forEach { kernel ->
                        FilterChip(selected = playerKernel == kernel, onClick = { onPlayerKernel(kernel) },
                            label = { Text(PlayerKernelPolicy.label(kernel)) })
                    }
                }
                Text(PlayerKernelPolicy.description(playerKernel) + "。切换清晰度/线路或下次打开直播间生效。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
            }
            SettingsSection.VIDEO_FIT -> {
                Text("画面比例", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Text("播放页图标栏「比例」也可切换，立即生效。默认比例为原始比例完整显示。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)) {
                    VideoFitMode.entries.forEach { mode ->
                        FilterChip(selected = videoFit == mode,
                            onClick = { onVideoFit(mode) },
                            label = { Text(VideoFitPolicy.label(mode)) })
                    }
                }
                Text(VideoFitPolicy.description(videoFit),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp))
            }
            SettingsSection.RESOLUTION -> {
                Text("首选清晰度", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Text("进入直播间时首选的清晰度（没有该档时按档位比例就近选）。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
                PreferResolutionChips(preferResolution, onPreferResolution)
                Text("移动网络首选清晰度", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp))
                PreferResolutionChips(preferResolutionCellular, onPreferResolutionCellular)
            }
            SettingsSection.DANMAKU -> DanmakuSettingsPanel(settings, onChange)
            SettingsSection.SHIELD_WORDS -> {
                Text("弹幕包含屏蔽词时不显示（飘屏和列表都不显示）。已添加 ${shieldWords.size} 个。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                var shieldInput by remember { mutableStateOf("") }
                var shieldFeedback by remember { mutableStateOf<String?>(null) }
                fun tryAddShield() {
                    when (DanmakuShieldPolicy.addOutcome(shieldWords, shieldInput)) {
                        DanmakuShieldPolicy.AddOutcome.ADDED -> {
                            onAddShield(shieldInput); shieldInput = ""
                            shieldFeedback = null
                        }
                        DanmakuShieldPolicy.AddOutcome.ADDED_TRUNCATED -> {
                            onAddShield(shieldInput); shieldInput = ""
                            shieldFeedback = "屏蔽词超过 ${DanmakuShieldPolicy.MAX_KEYWORD_LENGTH} 字，已截断保存"
                        }
                        DanmakuShieldPolicy.AddOutcome.BLANK ->
                            shieldFeedback = "先输入屏蔽词"
                        DanmakuShieldPolicy.AddOutcome.DUPLICATE ->
                            shieldFeedback = "这个词已经在屏蔽列表里了"
                        DanmakuShieldPolicy.AddOutcome.FULL ->
                            shieldFeedback = "屏蔽词已达上限 ${DanmakuShieldPolicy.MAX_WORDS} 个，先删一些再添加"
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    OutlinedTextField(
                        value = shieldInput,
                        onValueChange = { shieldInput = it },
                        placeholder = { Text("输入屏蔽词") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { tryAddShield() }),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { tryAddShield() }) { Text("添加") }
                }
                shieldFeedback?.let { feedback ->
                    Text(feedback, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp))
                }
                shieldWords.forEach { word ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(word, color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onRemoveShield(word) }) { Text("✕") }
                    }
                }
                if (shieldWords.isNotEmpty()) {
                    TextButton(onClick = onClearShield) { Text("清空屏蔽词") }
                }
            }
            SettingsSection.NOTIFICATION -> {
                var notificationGranted by remember { mutableStateOf(false) }
                // Re-check on every resume, not just first composition:
                // returning from system settings only resumes the Activity,
                // so a remember{} snapshot kept showing "not granted" after
                // the user had just granted it there.
                val lifecycleOwner = context as? androidx.activity.ComponentActivity
                DisposableEffect(lifecycleOwner) {
                    if (lifecycleOwner == null) {
                        notificationGranted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS) ==
                            PackageManager.PERMISSION_GRANTED
                        return@DisposableEffect onDispose { }
                    }
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            notificationGranted = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS) ==
                                PackageManager.PERMISSION_GRANTED
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                Text(NotificationPermissionPolicy.statusLabel(
                        Build.VERSION.SDK_INT, notificationGranted),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (Build.VERSION.SDK_INT >= NotificationPermissionPolicy.RUNTIME_PERMISSION_SDK &&
                    !notificationGranted) {
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(
                                android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,
                                    context.packageName))
                        }
                    }) { Text("去系统设置开启通知") }
                }
            }
            SettingsSection.ABOUT -> {
                // Version from the package, not hardcoded: the hardcoded
                // string went stale every release and misled bug reports.
                Text("Easy-live $versionName · 哔哩哔哩 / 斗鱼 / 虎牙 / 抖音 / 快手",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text("播放器内核可选自动 / Media3 / libmpv；五站均可播放，抖音弹幕已接线（以直播间实际收到为准）。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
fun DanmakuSettingsPanel(settings: DanmakuSettings, onChange: (DanmakuSettings) -> Unit) {
    // Scrollable for landscape fullscreen (height ~360dp): bottom
    // sliders/reset were unreachable.
    Column(Modifier.heightIn(max = 520.dp)
        .verticalScroll(rememberScrollState())) {
        // Live preview so size/opacity/stroke changes are visible at once.
        Box(Modifier.fillMaxWidth().height(44.dp).background(Color.Black, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.CenterStart) {
            if (settings.enabled) Text("弹幕预览：前方高能！",
                color = Color.White.copy(alpha = settings.opacity),
                fontSize = settings.fontSize.sp, maxLines = 1,
                style = MaterialTheme.typography.bodyMedium.copy(
                    shadow = if (settings.stroke) androidx.compose.ui.graphics.Shadow(
                        Color.Black, androidx.compose.ui.geometry.Offset(1f, 1f), 2f) else null),
                modifier = Modifier.padding(start = 12.dp))
            else Text("弹幕已关闭", color = Color.Gray, modifier = Modifier.padding(start = 12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("显示弹幕", Modifier.weight(1f))
            Switch(checked = settings.enabled,
                onCheckedChange = { onChange(settings.copy(enabled = it)) })
        }
        SettingSlider("不透明度", "${(settings.opacity * 100).toInt()}%",
            settings.opacity, 0.2f..1.0f) { onChange(settings.copy(opacity = it)) }
        SettingSlider("字号", "${settings.fontSize.toInt()}",
            settings.fontSize, 12f..28f) { onChange(settings.copy(fontSize = it)) }
        SettingSlider("速度", String.format(java.util.Locale.US, "%.1fx", settings.speed),
            settings.speed, 0.5f..2.0f) { onChange(settings.copy(speed = it)) }
        SettingSlider("显示区域", "${(settings.area * 100).toInt()}%",
            settings.area, 0.25f..1.0f) { onChange(settings.copy(area = it)) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("文字描边", Modifier.weight(1f))
            Switch(checked = settings.stroke,
                onCheckedChange = { onChange(settings.copy(stroke = it)) })
        }
        // Restore display defaults only: resetting enabled too
        // silently turned danmaku back on for a user who had it
        // off and only wanted the size/opacity defaults.
        TextButton(onClick = {
            onChange(DanmakuSettings(enabled = settings.enabled))
        }) { Text("恢复默认") }
    }
}

@Composable
fun SettingSlider(
    label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, onValue: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(label, Modifier.width(72.dp))
        Slider(value = value, onValueChange = onValue, valueRange = range,
            modifier = Modifier.weight(1f))
        Text(valueText, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
    }
}
