package com.example.ytsaver

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: DownloaderViewModel by viewModels()
    private val pictureInPicture = mutableStateOf(false)
    @Volatile private var pictureInPictureEligible = false
    @Volatile private var pictureInPictureVideoSource: VideoMiniSource? = null
    @Volatile private var pictureInPictureVideoPlaying = false
    @Volatile private var browserNativePipHandoff: BrowserNativePipHandoff? = null
    @Volatile private var browserNativeMiniHandoffPending = false
    private var completeBrowserPipHandoff: (() -> Unit)? = null
    private var browserRestoreAfterPip: String? = null
    private var restoreBrowserFromPip: ((String, Long) -> Unit)? = null

    internal fun setRestoreBrowserFromPip(callback: ((String, Long) -> Unit)?) {
        restoreBrowserFromPip = callback
    }

    private fun urlAtPosition(url: String, positionMs: Long): String {
        val sec = positionMs / 1000
        if (sec < 3) return url
        var base = url.substringBefore('#').replace(Regex("[?&](t|start)=[^&]*"), "")
        if (!base.contains('?') && base.contains('&')) base = base.replaceFirst('&', '?')
        return base + (if (base.contains('?')) "&" else "?") + "t=${sec}s"
    }
    private var wasInPictureInPicture = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiveWallpaper.init(applicationContext)
        SearchEngines.init(applicationContext)
        handleIntent(intent, coldStart = true)
        setContent {
            val ar by vm.ar.collectAsStateWithLifecycle()
            val light by vm.lightMode.collectAsStateWithLifecycle()
            val themeId by vm.theme.collectAsStateWithLifecycle()
            val liveBg by vm.liveBackground.collectAsStateWithLifecycle()
            val job by vm.state.collectAsStateWithLifecycle()
            val playing by PlayerHolder.playing.collectAsStateWithLifecycle()
            val videoPlaying by PlayerHolder.videoPlaying.collectAsStateWithLifecycle()
            val feedPreviewSnapshot = rememberSnapshot(vm.feedPreviewPlayer)
            val rootView = LocalView.current
            SideEffect { rootView.keepScreenOn = videoPlaying || feedPreviewSnapshot.isPlaying }
            DisposableEffect(rootView) {
                onDispose { rootView.keepScreenOn = false }
            }
            CompositionLocalProvider(
                LocalAr provides ar,
                LocalLayoutDirection provides if (ar) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                MaterialTheme(
                    colorScheme = animatedScheme(if (themeId == THEME_WALLPAPER) wallpaperScheme(light) else schemeFor(themeId, light)),
                    shapes = Shapes(
                        extraSmall = RoundedCornerShape(10.dp),
                        small = RoundedCornerShape(14.dp),
                        medium = RoundedCornerShape(18.dp),
                        large = RoundedCornerShape(24.dp),
                        extraLarge = RoundedCornerShape(30.dp),
                    ),
                ) {
                    SystemBarsEffect(light)
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize()) {
                            // the live picture (Settings > Live pictures), under the animated shapes
                            LivePicture()
                            // frozen while a download or playback runs, so it costs no battery then
                            if (liveBg) LiveBackground(paused = job.phase == Phase.Working || playing)
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Box(Modifier.widthIn(max = Vv.maxContentWidth).fillMaxSize()) {
                                    App(vm, isPictureInPicture = pictureInPicture.value)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent, coldStart = false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            shouldAutoEnterVideoPip(pictureInPictureVideoSource)
        ) return
        enterPictureInPictureForActiveVideo()
    }

    internal fun enterPictureInPictureForActiveVideo(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !pictureInPictureEligible) return false
        if (isFinishing || isInPictureInPictureMode) return isInPictureInPictureMode
        holdPlaybackForPictureInPicture()
        if (pictureInPictureVideoSource == VideoMiniSource.BROWSER) tryHandoffBrowserVideoToNativePlayer()
        return enterPictureInPictureForCurrentVideo()
    }

    private fun enterPictureInPictureForCurrentVideo(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isFinishing) return false
        if (isInPictureInPictureMode) return true
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        pictureInPictureVideoSource?.let {
            params.setActions(videoPictureInPictureActions(it, pictureInPictureVideoPlaying))
        }
        return enterPictureInPictureMode(params.build())
    }

    internal fun updateBrowserNativePipHandoff(handoff: BrowserNativePipHandoff?) {
        browserNativePipHandoff = handoff
        // the page cannot be trusted to keep playing in the PiP window: move to the internal player as soon as it is ready
        if (handoff != null) {
            if (isInPictureInPictureMode && pictureInPictureVideoSource == VideoMiniSource.BROWSER) {
                tryHandoffBrowserVideoToNativePlayer()
            } else if (browserNativeMiniHandoffPending) {
                tryHandoffBrowserVideoToNativePlayer()
            }
        }
    }

    internal fun requestBrowserNativeMiniHandoff() {
        browserNativeMiniHandoffPending = true
        if (browserNativePipHandoff != null) tryHandoffBrowserVideoToNativePlayer()
    }

    internal fun cancelBrowserNativeMiniHandoff() {
        browserNativeMiniHandoffPending = false
    }

    internal fun restoreBrowserFromMiniPlayer(): Boolean {
        val url = browserRestoreAfterPip ?: return false
        val restore = restoreBrowserFromPip ?: return false
        val position = PlayerHolder.peek()?.currentPosition ?: 0L
        browserRestoreAfterPip = null
        restore(urlAtPosition(url, position), position)
        return true
    }

    internal fun clearBrowserRestoreAfterPip() {
        browserRestoreAfterPip = null
    }

    internal fun updateBrowserNativePipPosition(positionMs: Long) {
        browserNativePipHandoff = browserNativePipHandoff?.copy(positionMs = positionMs)
    }

    internal fun tryHandoffBrowserVideoToNativePlayer(): Boolean {
        val handoff = browserNativePipHandoff ?: return false
        browserNativeMiniHandoffPending = false
        // stop the page's own copy first: a playing page keeps grabbing audio focus and pauses the internal player
        BrowserPipActionBridge.silenceBrowserMedia()
        holdPlaybackForPictureInPicture()
        handoff.item.streamUrls.forEach { PlayerHolder.registerHeaders(it, handoff.headers) }
        PlayerHolder.get(applicationContext)
        // the page can still take audio focus away while it shuts down, which paused the internal player:
        // play without waiting for focus (it is switched back on as soon as the user pauses)
        PlayerHolder.ignoreAudioFocus()
        PlayerHolder.playNow(applicationContext, listOf(handoff.item))
        PlayerHolder.peek()?.apply {
            if (FeedLoader.isYouTubeSource(handoff.item.sourceUrl)) volume = 1f
            seekTo(handoff.positionMs)
        }
        browserNativePipHandoff = null
        browserRestoreAfterPip = handoff.item.sourceUrl
        setPictureInPictureEligible(
            eligible = true,
            videoSource = VideoMiniSource.PLAYER,
            videoPlaying = true,
        )
        completeBrowserPipHandoff?.invoke()
        return true
    }

    internal fun setCompleteBrowserPipHandoff(callback: (() -> Unit)?) {
        completeBrowserPipHandoff = callback
    }

    internal fun setPictureInPictureEligible(
        eligible: Boolean,
        videoSource: VideoMiniSource? = null,
        videoPlaying: Boolean = false,
    ) {
        if (!eligible && (isInPictureInPictureMode || pictureInPicturePlaybackHeld())) {
            // a page that pauses while the window moves must not take the buttons away
            refreshPictureInPictureActions()
            return
        }
        if (pictureInPictureEligible == eligible &&
            pictureInPictureVideoSource == videoSource &&
            pictureInPictureVideoPlaying == videoPlaying
        ) return
        pictureInPictureEligible = eligible
        pictureInPictureVideoSource = videoSource
        pictureInPictureVideoPlaying = videoPlaying
        updatePictureInPictureKeepScreenOn()
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setAutoEnterEnabled(eligible && shouldAutoEnterVideoPip(videoSource))
        }
        params.setActions(
            if (eligible && videoSource != null) videoPictureInPictureActions(videoSource, videoPlaying) else emptyList(),
        )
        setPictureInPictureParams(params.build())
    }

    private var pipKeepScreenOnSet = false

    @Volatile private var pipHoldUntil = 0L

    /** For a few seconds around the move into the PiP window the video must not be paused by anything but the user. */
    internal fun holdPlaybackForPictureInPicture(ms: Long = 5_000L) {
        pipHoldUntil = android.os.SystemClock.elapsedRealtime() + ms
    }

    internal fun pictureInPicturePlaybackHeld(): Boolean = android.os.SystemClock.elapsedRealtime() < pipHoldUntil

    /** While a video plays in the PiP window the screen must stay on; once it is paused (or PiP closes) it may sleep again. */
    internal fun updatePictureInPictureKeepScreenOn() {
        val keep = isInPictureInPictureMode && pictureInPictureVideoPlaying
        if (keep && !pipKeepScreenOnSet) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            pipKeepScreenOnSet = true
        } else if (!keep && pipKeepScreenOnSet) {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            pipKeepScreenOnSet = false
        }
    }

    /** Rebuilds the mini-window buttons from the real playback state so Play/Pause always shows the right shape. */
    internal fun refreshPictureInPictureActions(source: VideoMiniSource? = null, playing: Boolean? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val current = pictureInPictureVideoSource
            ?: (if (isInPictureInPictureMode) (if (PlayerHolder.peek()?.currentMediaItem != null) VideoMiniSource.PLAYER else VideoMiniSource.BROWSER) else null)
            ?: return
        if (!pictureInPictureEligible && !isInPictureInPictureMode) return
        if (source != null && source != current) return
        val isPlaying = playing ?: when (current) {
            VideoMiniSource.PLAYER -> PlayerHolder.peek()?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED } == true
            else -> pictureInPictureVideoPlaying
        }
        pictureInPictureVideoPlaying = isPlaying
        updatePictureInPictureKeepScreenOn()
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setAutoEnterEnabled(shouldAutoEnterVideoPip(current))
        }
        params.setActions(videoPictureInPictureActions(current, isPlaying))
        runCatching { setPictureInPictureParams(params.build()) }
    }

    private fun videoPictureInPictureActions(
        source: VideoMiniSource,
        playing: Boolean,
    ): List<RemoteAction> {
        val player = when (source) {
            VideoMiniSource.PLAYER -> PlayerHolder.peek()
            VideoMiniSource.SEARCH_PREVIEW -> vm.feedPreviewPlayer
            VideoMiniSource.BROWSER -> null
        }
        val primaryAction = pipPrimaryAction(playing, player?.playbackState == Player.STATE_ENDED)
        val primaryLabel = when (primaryAction) {
            PipPrimaryAction.PLAY -> L.t("Play video", "تشغيل الفيديو")
            PipPrimaryAction.PAUSE -> L.t("Pause video", "إيقاف الفيديو")
            PipPrimaryAction.REPLAY -> L.t("Replay video", "إعادة تشغيل الفيديو")
        }
        val primaryIcon = when (primaryAction) {
            PipPrimaryAction.PLAY -> R.drawable.ic_play
            PipPrimaryAction.PAUSE -> R.drawable.ic_pause
            PipPrimaryAction.REPLAY -> R.drawable.ic_replay
        }
        return listOf(
            videoPictureInPictureAction(
                source,
                BrowserPipAction.PREVIOUS,
                L.t("Previous", "السابق"),
                R.drawable.ic_skip_previous,
            ),
            videoPictureInPictureAction(
                source,
                BrowserPipAction.TOGGLE,
                primaryLabel,
                primaryIcon,
            ),
            videoPictureInPictureAction(
                source,
                BrowserPipAction.NEXT,
                L.t("Next", "التالي"),
                R.drawable.ic_skip_next,
            ),
        )
    }

    private fun videoPictureInPictureAction(
        source: VideoMiniSource,
        action: BrowserPipAction,
        label: String,
        iconResource: Int,
    ): RemoteAction {
        val intent = Intent(this, VideoPipActionReceiver::class.java)
            .setAction("$ACTION_VIDEO_PIP_PREFIX${action.name}")
            .putExtra(VideoPipActionReceiver.EXTRA_SOURCE, source.name)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            source.ordinal * 100 + action.ordinal + 100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(Icon.createWithResource(this, iconResource), label, label, pendingIntent)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val wasInPip = wasInPictureInPicture
        wasInPictureInPicture = isInPictureInPictureMode
        pictureInPicture.value = isInPictureInPictureMode
        updatePictureInPictureKeepScreenOn()
        if (isInPictureInPictureMode) holdPlaybackForPictureInPicture()
        if (isInPictureInPictureMode) {
            // some devices ignore buttons set before the window finishes moving: set them again as it settles
            refreshPictureInPictureActions()
            for (wait in longArrayOf(250L, 800L, 1800L)) {
                android.os.Handler(mainLooper).postDelayed({
                    if (this.isInPictureInPictureMode) refreshPictureInPictureActions()
                }, wait)
            }
        }
        if (isInPictureInPictureMode && pictureInPictureVideoSource == VideoMiniSource.BROWSER) {
            BrowserPipActionBridge.onPictureInPictureEntered(pictureInPictureVideoPlaying)
        }
        if (wasInPip && !isInPictureInPictureMode && browserRestoreAfterPip != null) {
            // the user tapped "expand" on a browser video that played in PiP through the internal player:
            // go back to the browser page, at the same moment of the video, instead of the internal player
            android.os.Handler(mainLooper).postDelayed({
                if (browserRestoreAfterPip != null && !this.isInPictureInPictureMode && vm.appInForeground) {
                    restoreBrowserFromMiniPlayer()
                }
            }, 350L)
        }
        if (wasInPip && !isInPictureInPictureMode) {
            val source = pictureInPictureVideoSource
            android.os.Handler(mainLooper).postDelayed({
                if (!isInPictureInPictureMode && !vm.appInForeground && !isChangingConfigurations) {
                    source?.let {
                        PipVideoActionBridge.dispatch(applicationContext, it, BrowserPipAction.STOP)
                    }
                    browserNativePipHandoff = null
                    browserRestoreAfterPip = null
                    setPictureInPictureEligible(eligible = false)
                }
            }, 700L)
        }
    }

    override fun onStart() {
        super.onStart()
        vm.appInForeground = true
        LiveWallpaper.refreshIfDue(applicationContext)      // a new live picture when it is due
    }

    override fun onStop() {
        vm.appInForeground = false
        if (isFinishing && wasInPictureInPicture) {
            pictureInPictureVideoSource?.let {
                PipVideoActionBridge.dispatch(applicationContext, it, BrowserPipAction.STOP)
            }
        }
        VaultStore.lock(applicationContext)      // the vault locks when the app goes to the background
        super.onStop()
    }

    private companion object {
        const val ACTION_VIDEO_PIP_PREFIX = "com.example.ytsaver.action.VIDEO_PIP_"
    }

    /** Tapping the "download complete" notification opens the History tab (and the file details for groups). */
    private fun handleIntent(i: Intent?, coldStart: Boolean) {
        val authLink = i?.dataString?.takeIf {
            i?.data?.host == "mediasaver-c3ee7.firebaseapp.com" &&
                i?.data?.path?.startsWith("/__/auth/links") == true
        }
        if (!authLink.isNullOrBlank()) {
            i.data = null
            lifecycleScope.launch {
                try {
                    when (VaultRecovery.completeEmailLink(applicationContext, authLink)) {
                        RecoveryLinkPurpose.SETUP -> {
                            val hasPin = VaultStore.hasPin(applicationContext)
                            if (!hasPin) {
                                if (coldStart) {
                                    VaultStore.screenOpen.value = true
                                    vm.openSettings()
                                }
                                android.widget.Toast.makeText(
                                    this@MainActivity,
                                    L.t("Recovery email verified. Set your vault PIN.", "تم تأكيد بريد الاسترداد. عيّن رمز الخزنة."),
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                        RecoveryLinkPurpose.RESET -> {
                            VaultStore.authorizePinReset()
                            vm.openSettings()
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                L.t("Recovery email verified. Choose a new vault PIN.", "تم تأكيد بريد الاسترداد. اختر رمزًا جديدًا للخزنة."),
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                        null -> Unit
                    }
                } catch (e: Exception) {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        e.message ?: "The recovery link could not be verified.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        if (i != null && i.getBooleanExtra(EXTRA_BT_OPEN, false)) {
            // started by a Bluetooth device connecting: show the player as soon as the first track is ready
            vm.requestOpenPlayerWhenReady()
            i.removeExtra(EXTRA_BT_OPEN)
        }
        // a shortcut of the home-screen widget: open that page, with VV underneath so Back returns to it
        val page = i?.getStringExtra(EXTRA_VV_OPEN)
        if (i != null && page != null) {
            i.removeExtra(EXTRA_VV_OPEN)
            vm.closePlayer(); vm.closeFavorites(); vm.closePlaylists(); vm.closeSettings(); vm.closeBrowser()
            vm.closeRadio(); vm.closeDetector()
            when (page) {
                "identify" -> { vm.setTab(4); vm.openDetector() }
                "radio" -> { vm.setTab(4); vm.openRadio() }
                "search" -> vm.setTab(0)
                "download" -> vm.setTab(1)
                "media" -> vm.setTab(2)
                "history" -> vm.setTab(3)
                else -> vm.setTab(4)
            }
        }
        if (i != null && i.getIntExtra(DownloadService.EXTRA_OPEN_TAB, -1) == 1) {
            vm.closePlayer()
            vm.closeFavorites()
            vm.closePlaylists()
            vm.closeSettings()
            vm.closeBrowser()
            vm.setTab(2)
            if (i.getBooleanExtra(DownloadService.EXTRA_SHOW_DETAILS, false)) vm.showLatestGroupDetails()
            i.removeExtra(DownloadService.EXTRA_OPEN_TAB)
            i.removeExtra(DownloadService.EXTRA_SHOW_DETAILS)
        }
    }
}

/** Status / navigation bar icons and colour follow the light / dark theme. */
@Suppress("DEPRECATION")
@Composable
private fun SystemBarsEffect(light: Boolean) {
    val view = LocalView.current
    val bg = MaterialTheme.colorScheme.background
    SideEffect {
        val w = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        w.decorView.setBackgroundColor(bg.toArgb())
        w.statusBarColor = bg.toArgb()
        w.navigationBarColor = bg.toArgb()
        WindowCompat.getInsetsController(w, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
fun App(vm: DownloaderViewModel, isPictureInPicture: Boolean = false) {
    val ctx = LocalContext.current
    var compactMiniPlayer by remember { mutableStateOf(Prefs.bool(ctx, "mini_player_compact", true)) }
    val tab by vm.tab.collectAsStateWithLifecycle()
    val playerOpen by vm.playerOpen.collectAsStateWithLifecycle()
    val notes by vm.notifications.collectAsStateWithLifecycle()
    val notesOpen by vm.notesOpen.collectAsStateWithLifecycle()
    val expandId by vm.expandId.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val queue by PlayerHolder.entries.collectAsStateWithLifecycle()
    val feed by vm.feed.collectAsStateWithLifecycle()
    val feedPreviewSnapshot = rememberSnapshot(vm.feedPreviewPlayer)
    val feedPreviewPlaying = feedPreviewSnapshot.isPlaying
    val settingsOpen by vm.settingsOpen.collectAsStateWithLifecycle()
    val radioOpen by vm.radioOpen.collectAsStateWithLifecycle()
    val detectorOpen by vm.detectorOpen.collectAsStateWithLifecycle()
    val browserUrl by vm.browserUrl.collectAsStateWithLifecycle()
    val job by vm.state.collectAsStateWithLifecycle()
    val favoritesOpen by vm.favoritesOpen.collectAsStateWithLifecycle()
    val playlistsOpen by vm.playlistsOpen.collectAsStateWithLifecycle()
    val playerVideoPlaying by PlayerHolder.videoPlaying.collectAsStateWithLifecycle()
    val playerCurrentIsVideo = queue.getOrNull(PlayerHolder.peek()?.currentMediaItemIndex ?: 0)?.format == "MP4"
    val currentPlayer = PlayerHolder.peek()
    val currentPlayerVideoActive = isVideoMiniPlayerActive(
        currentItemIsVideo = playerCurrentIsVideo,
        playerIsPlaying = currentPlayer?.isPlaying == true,
        videoTrackEnabled = currentPlayer?.trackSelectionParameters
            ?.disabledTrackTypes?.contains(C.TRACK_TYPE_VIDEO) != true,
    )
    val nativeVideoPlaying = playerVideoPlaying || currentPlayerVideoActive
    var miniVideoSource by rememberSaveable { mutableStateOf<VideoMiniSource?>(null) }
    var browserMiniPlayer by rememberSaveable { mutableStateOf(false) }
    var browserRetainedForNativeMini by remember { mutableStateOf(false) }
    var browserNativeMiniHandoffPending by remember { mutableStateOf(false) }
    var browserVideoPlaying by remember { mutableStateOf(false) }
    var resumeBrowserAfterPip by remember { mutableStateOf(false) }
    var guideOpen by rememberSaveable { mutableStateOf(false) }
    // the (i) button is shown once after the first install and once after every update; opening it hides it for good
    val appVersion = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    var showGuideButton by remember { mutableStateOf(Prefs.str(ctx, "guide_seen_version") != appVersion) }

    val goHomeWithBrowserState: (Boolean?) -> Unit = { browserPlaying ->
        val source = videoMiniSourceAfterHome(
            playerVideoPlaying = nativeVideoPlaying,
            searchPreviewPlaying = feedPreviewPlaying,
            browserVideoPlaying = browserPlaying ?: browserVideoPlaying,
            browserOpen = browserUrl != null,
        )
        miniVideoSource = source
        browserMiniPlayer = source == VideoMiniSource.BROWSER
        if (browserUrl != null && source != VideoMiniSource.BROWSER) vm.closeBrowser()
        vm.goHome(keepFeedPreview = source == VideoMiniSource.SEARCH_PREVIEW)
    }
    val goHome = { goHomeWithBrowserState(null) }

    val activeVideoSource = videoMiniSourceAfterHome(
        playerVideoPlaying = nativeVideoPlaying,
        searchPreviewPlaying = feedPreviewPlaying,
        browserVideoPlaying = browserVideoPlaying,
        browserOpen = browserUrl != null,
    )
    // the video that was playing just before the window shrank: a blip of "paused" while it moves must not drop it
    var sourceBeforePip by remember { mutableStateOf<VideoMiniSource?>(null) }
    SideEffect { if (!isPictureInPicture) sourceBeforePip = activeVideoSource }
    val stableActiveSource = if (isPictureInPicture) (activeVideoSource ?: sourceBeforePip) else activeVideoSource
    val pictureInPictureVideoSource = miniVideoSource ?: stableActiveSource
    // keep the mini-window Play/Pause button in step with every play / pause, whoever caused it
    DisposableEffect(currentPlayer, vm.feedPreviewPlayer) {
        val activity = ctx as? MainActivity
        fun listenerFor(source: VideoMiniSource, player: Player) = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                activity?.refreshPictureInPictureActions(source, player.playWhenReady && player.playbackState != Player.STATE_ENDED)
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // moving into the PiP window: only the user may pause (focus loss, noisy, suppression etc. are undone)
                if (!playWhenReady &&
                    reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                    activity?.pictureInPicturePlaybackHeld() == true &&
                    player.playbackState != Player.STATE_ENDED
                ) {
                    player.playWhenReady = true
                    return
                }
                activity?.refreshPictureInPictureActions(source, playWhenReady && player.playbackState != Player.STATE_ENDED)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                activity?.refreshPictureInPictureActions(
                    source,
                    player.playWhenReady && playbackState != Player.STATE_ENDED,
                )
            }
        }
        val main = currentPlayer?.let { listenerFor(VideoMiniSource.PLAYER, it) }
        val preview = listenerFor(VideoMiniSource.SEARCH_PREVIEW, vm.feedPreviewPlayer)
        if (currentPlayer != null && main != null) currentPlayer.addListener(main)
        vm.feedPreviewPlayer.addListener(preview)
        onDispose {
            if (currentPlayer != null && main != null) currentPlayer.removeListener(main)
            vm.feedPreviewPlayer.removeListener(preview)
        }
    }
    SideEffect {
        PipVideoActionBridge.setPreviewPlayer(
            if (pictureInPictureVideoSource == VideoMiniSource.SEARCH_PREVIEW) vm.feedPreviewPlayer else null,
        )
        (ctx as? MainActivity)?.setCompleteBrowserPipHandoff {
            miniVideoSource = VideoMiniSource.PLAYER
            browserMiniPlayer = true
            browserRetainedForNativeMini = true
            browserNativeMiniHandoffPending = false
            browserVideoPlaying = false
            (ctx as? MainActivity)?.cancelBrowserNativeMiniHandoff()
            vm.goHome(keepFeedPreview = false)
        }
        (ctx as? MainActivity)?.setRestoreBrowserFromPip { url, positionMs ->
            vm.stopPlayback()
            miniVideoSource = null
            if (browserRetainedForNativeMini) {
                browserRetainedForNativeMini = false
                browserMiniPlayer = false
                browserNativeMiniHandoffPending = false
                BrowserPipActionBridge.restoreBrowserMedia(positionMs)
            } else {
                browserMiniPlayer = false
                resumeBrowserAfterPip = true
                vm.openBrowser(url)
            }
        }
        (ctx as? MainActivity)?.setPictureInPictureEligible(
            eligible = pictureInPictureVideoSource != null,
            videoSource = pictureInPictureVideoSource,
            videoPlaying = when (pictureInPictureVideoSource) {
                VideoMiniSource.BROWSER -> browserVideoPlaying
                VideoMiniSource.PLAYER -> currentPlayer?.isPlaying == true
                VideoMiniSource.SEARCH_PREVIEW -> feedPreviewSnapshot.isPlaying
                null -> false
            },
        )
    }
    LaunchedEffect(queue, feed.previewUrl, browserUrl, playerCurrentIsVideo) {
        if (miniVideoSource == VideoMiniSource.PLAYER && !playerCurrentIsVideo) miniVideoSource = null
        if (miniVideoSource == VideoMiniSource.SEARCH_PREVIEW && feed.previewUrl == null) miniVideoSource = null
        if (browserUrl == null && miniVideoSource == VideoMiniSource.BROWSER) {
            miniVideoSource = null
            browserMiniPlayer = false
        }
        if (browserRetainedForNativeMini && miniVideoSource == VideoMiniSource.PLAYER && queue.isEmpty()) {
            browserRetainedForNativeMini = false
            browserNativeMiniHandoffPending = false
            browserMiniPlayer = false
            miniVideoSource = null
            (ctx as? MainActivity)?.clearBrowserRestoreAfterPip()
            vm.closeBrowser()
        }
    }

    // "Removed – Undo" after a removal from the Media / History lists
    val undo by vm.undo.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(undo?.id) {
        val u = undo ?: return@LaunchedEffect
        val r = snackbar.showSnackbar(u.message, actionLabel = L.t("Undo", "تراجع"), duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed) vm.performUndo() else vm.clearUndo()
    }

    // start / stop the Bluetooth watcher to match the saved settings (also after the phone restarts)
    LaunchedEffect(Unit) { vm.refreshBluetooth() }

    // First run (and Settings → Permissions): the permissions are asked for one by one with the system's own dialogs
    val permSetup by vm.permSetup.collectAsStateWithLifecycle()
    if (permSetup != 0) PermissionSetupDialog(review = permSetup == 2, onFinish = vm::closePermissionSetup)

    Box(
        Modifier.fillMaxSize().then(
            if (playerOpen || isPictureInPicture) Modifier else Modifier.systemBarsPadding(),
        ),
    ) {
        Column(Modifier.fillMaxSize()) {
        if (playerOpen) {
            PlayerScreen(
                vm,
                onClose = { if (activeVideoSource != null) goHome() else vm.closePlayer() },
                onHome = goHome,
                pictureInPicture = isPictureInPicture,
            )
        } else if (!isPictureInPicture) {
        if (browserUrl != null && !browserMiniPlayer && !browserRetainedForNativeMini) {
            Spacer(Modifier.weight(1f).fillMaxWidth())
        } else if (radioOpen) {
            Box(Modifier.weight(1f).fillMaxWidth().mainPagesSwipe(1, vm)) {
                RadioScreen(vm, onClose = goHome)
                if (queue.isNotEmpty() && !Radio.isRadioPlaying() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
            if (queue.isNotEmpty() && !Radio.isRadioPlaying() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
        } else if (detectorOpen) {
            Box(Modifier.weight(1f).fillMaxWidth().mainPagesSwipe(0, vm)) {
                DetectorScreen(vm, onClose = goHome)
                if (queue.isNotEmpty() && !Radio.isRadioPlaying() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
            if (queue.isNotEmpty() && !Radio.isRadioPlaying() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
        } else if (settingsOpen) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SettingsScreen(
                    vm,
                    onClose = {
                        vm.closeSettings()
                        goHome()
                    },
                    onCompactMiniPlayerChanged = { compactMiniPlayer = it },
                )
                if (queue.isNotEmpty() && !Radio.isRadioPlaying() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
            if (queue.isNotEmpty() && !Radio.isRadioPlaying() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
        } else if (favoritesOpen || playlistsOpen) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (favoritesOpen) {
                    FavoritesScreen(vm, onClose = goHome)
                } else {
                    Box(Modifier.fillMaxSize().returnHomeOnHorizontalSwipe(goHome)) {
                        PlaylistsScreen(vm, onClose = goHome)
                    }
                }
                if (queue.isNotEmpty() && !Radio.isRadioPlaying() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
            if (queue.isNotEmpty() && !Radio.isRadioPlaying() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
            BottomTabs(favoritesOpen, playlistsOpen, vm, goHome)
        } else if (tab == 4) {
            // ---- VV = the one main screen: header + dashboard. Search / Download / Media / History open from it.
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                    Text("VibeVault", fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    // (i) = the full guide of the app's features
                    if (showGuideButton) IconButton(
                        onClick = {
                            Prefs.putStr(ctx, "guide_seen_version", appVersion)
                            showGuideButton = false
                            guideOpen = true
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = tr("App guide", "دليل التطبيق"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // melody + lens = Music Detector, radio = FM Radio, bell = notifications, gear = settings
                    // (favorites and playlists are the two tabs at the bottom)
                    IconButton(onClick = vm::openDetector, modifier = Modifier.size(34.dp)) {
                        Sym(R.drawable.ic_music_search, 22.dp, tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = vm::openRadio, modifier = Modifier.size(34.dp)) {
                        Sym(R.drawable.ic_radio, 22.dp, tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = vm::openFavorites, modifier = Modifier.size(34.dp)) {
                        Sym(R.drawable.ic_heart_outline, 22.dp, tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = vm::openPlaylists, modifier = Modifier.size(34.dp)) {
                        Sym(R.drawable.ic_queue_music, 22.dp, tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = vm::openNotifications, modifier = Modifier.size(34.dp)) {
                        val unread = notes.count { !it.read }
                        BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) {
                            Icon(Icons.Filled.Notifications, contentDescription = tr("Notifications", "الإشعارات"))
                        }
                    }
                    IconButton(onClick = vm::openSettings, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Settings, contentDescription = tr("Settings", "الإعدادات"))
                    }
                }
            }
            HorizontalDivider(color = Muted.copy(alpha = 0.25f))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                HomeTab(vm)
                if (queue.isNotEmpty() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
            if (queue.isNotEmpty() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
            if (Prefs.showHomeLibraryTabs(ctx)) BottomTabs(false, false, vm, goHome)
        } else {
            // ---- a page opened from VV: its own window with a back arrow; Back (button or gesture) returns to VV
            BackHandler { goHome() }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = goHome) {
                    Icon(Icons.Filled.Home, contentDescription = tr("Home", "الرئيسية"))
                }
                Text(
                    when (tab) {
                        0 -> tr("Search", "بحث")
                        1 -> tr("Download", "التنزيل")
                        2 -> tr("Media", "الوسائط")
                        else -> tr("History", "السجل")
                    },
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f),
                )
                VvLogo(28.dp)
                Spacer(Modifier.width(8.dp))
            }
            HorizontalDivider(color = Muted.copy(alpha = 0.25f))

            // a download started from another page stays visible here; tap it to see the details
            if (job.phase == Phase.Working && tab != 1) {
                Column(
                    Modifier.fillMaxWidth().clickable { vm.setTab(1) }.padding(horizontal = 24.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(job.message.replace("\n", " "), color = Muted, fontSize = 12.sp, maxLines = 1)
                    LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth().height(4.dp))
                }
            }

            val swipePage = when (tab) {
                1 -> 2
                2 -> 3
                3 -> 4
                else -> null
            }
            Box(Modifier.weight(1f).fillMaxWidth().then(if (swipePage == null) Modifier else Modifier.mainPagesSwipe(swipePage, vm))) {
                when (tab) {
                    1 -> PageWatermark(R.drawable.watermark_downloader)
                    2 -> PageWatermark(R.drawable.watermark_headphones)
                    3 -> PageWatermark(R.drawable.watermark_history)
                }
                when (tab) {
                    0 -> Box(Modifier.fillMaxSize().returnHomeOnHorizontalSwipe(goHome)) {
                        FeedTab(vm, onBackToHome = goHome)
                    }
                    1 -> DownloadTab(vm)
                    2 -> MediaTab(vm)
                    else -> HistoryTab(vm)
                }
                if (queue.isNotEmpty() && !Radio.isRadioPlaying() && !compactMiniPlayer && miniVideoSource == null) {
                    MiniPlayer(vm::openPlayer, vm::stopPlayback, compacted = false, modifier = Modifier.align(Alignment.BottomCenter))
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
            if (queue.isNotEmpty() && !Radio.isRadioPlaying() && compactMiniPlayer && miniVideoSource == null) MiniPlayer(vm::openPlayer, vm::stopPlayback)
            if (tab == 2 && Prefs.showMediaLibraryTabs(ctx)) BottomTabs(false, false, vm, goHome)
        }
        }
        }

        if (browserUrl != null) {
            BrowserScreen(
                vm = vm,
                startUrl = browserUrl.orEmpty(),
                resumeVideoOnOpen = resumeBrowserAfterPip,
                onResumeVideoHandled = { resumeBrowserAfterPip = false },
                onClose = {
                    (ctx as? MainActivity)?.cancelBrowserNativeMiniHandoff()
                    browserRetainedForNativeMini = false
                    browserNativeMiniHandoffPending = false
                    browserMiniPlayer = false
                    miniVideoSource = null
                    vm.closeBrowser()
                },
                miniMode = browserMiniPlayer || browserRetainedForNativeMini || isPictureInPicture,
                systemPictureInPicture = isPictureInPicture,
                onHome = { active ->
                    browserVideoPlaying = active
                    val activity = ctx as? MainActivity
                    if (active && activity != null) {
                        browserRetainedForNativeMini = true
                        browserMiniPlayer = true
                        browserNativeMiniHandoffPending = true
                        vm.goHome(keepFeedPreview = false)
                        if (!activity.tryHandoffBrowserVideoToNativePlayer()) {
                            activity.requestBrowserNativeMiniHandoff()
                        }
                    } else if (active) {
                        goHomeWithBrowserState(true)
                    } else {
                        goHomeWithBrowserState(false)
                    }
                },
                onExpand = {
                    (ctx as? MainActivity)?.cancelBrowserNativeMiniHandoff()
                    browserRetainedForNativeMini = false
                    browserNativeMiniHandoffPending = false
                    browserMiniPlayer = false
                    miniVideoSource = null
                },
                onVideoPlayingChanged = { browserVideoPlaying = it },
                onNativePipHandoffPrepared = { (ctx as? MainActivity)?.updateBrowserNativePipHandoff(it) },
                onBrowserVideoPositionChanged = { (ctx as? MainActivity)?.updateBrowserNativePipPosition(it) },
                modifier = if (browserRetainedForNativeMini) {
                    Modifier.align(Alignment.BottomEnd).padding(12.dp).zIndex(-1f).alpha(0f)
                } else if (isPictureInPicture) {
                    Modifier.fillMaxSize()
                } else if (browserMiniPlayer) {
                    Modifier.align(Alignment.BottomEnd).padding(12.dp)
                } else {
                    Modifier.fillMaxSize()
                },
            )
        }
        if (!isPictureInPicture && browserUrl != null && !browserMiniPlayer && queue.isNotEmpty() && miniVideoSource == null) {
            MiniPlayer(
                vm::openPlayer,
                vm::stopPlayback,
                compacted = compactMiniPlayer,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            )
        }

        if (browserNativeMiniHandoffPending) {
            BrowserNativeHandoffLoadingWindow(
                isPictureInPicture = isPictureInPicture,
                modifier = if (isPictureInPicture) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.align(Alignment.BottomEnd).padding(12.dp)
                },
            )
        }

        // pressing Home on the Search tab: the preview video itself moves into the PiP window
        val pipMiniSource = miniVideoSource
            ?: if (isPictureInPicture && stableActiveSource == VideoMiniSource.SEARCH_PREVIEW) VideoMiniSource.SEARCH_PREVIEW else null
        val miniNativePlayer = when (pipMiniSource) {
            VideoMiniSource.PLAYER -> PlayerHolder.peek()
            VideoMiniSource.SEARCH_PREVIEW -> vm.feedPreviewPlayer
            else -> null
        }
        if (miniNativePlayer != null) {
            val title = when (pipMiniSource) {
                VideoMiniSource.PLAYER -> {
                    val index = PlayerHolder.peek()?.currentMediaItemIndex ?: 0
                    queue.getOrNull(index)?.name?.let(::prettyName).orEmpty()
                }
                VideoMiniSource.SEARCH_PREVIEW ->
                    feed.items.firstOrNull { it.url == feed.previewUrl }?.title.orEmpty()
                else -> ""
            }
            MiniVideoWindow(
                player = miniNativePlayer,
                title = title,
                onOpen = {
                    when (pipMiniSource) {
                        VideoMiniSource.PLAYER -> {
                            if ((ctx as? MainActivity)?.restoreBrowserFromMiniPlayer() != true) {
                                miniVideoSource = null
                                vm.openPlayer()
                            }
                        }
                        VideoMiniSource.SEARCH_PREVIEW -> {
                            miniVideoSource = null
                            vm.setTab(0)
                        }
                        else -> Unit
                    }
                },
                onDismiss = {
                    when (pipMiniSource) {
                        VideoMiniSource.PLAYER -> {
                            val closeRetainedBrowser = browserRetainedForNativeMini
                            browserRetainedForNativeMini = false
                            browserNativeMiniHandoffPending = false
                            browserMiniPlayer = false
                            vm.stopPlayback()
                            if (closeRetainedBrowser) vm.closeBrowser()
                            (ctx as? MainActivity)?.clearBrowserRestoreAfterPip()
                        }
                        VideoMiniSource.SEARCH_PREVIEW -> vm.stopFeedPreview()
                        else -> Unit
                    }
                    miniVideoSource = null
                },
                modifier = if (isPictureInPicture) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.align(Alignment.BottomEnd).padding(12.dp)
                },
                pictureInPicture = isPictureInPicture,
            )
        }
        val isHomeRoot = tab == 4 && !playerOpen && !settingsOpen && !radioOpen && !detectorOpen &&
            !favoritesOpen && !playlistsOpen && !notesOpen && !guideOpen &&
            (browserUrl == null || browserMiniPlayer)
        BackHandler(enabled = activeVideoSource != null && !isPictureInPicture) {
            when (videoBackAction(isHomeRoot)) {
                VideoBackAction.GO_HOME -> goHome()
                VideoBackAction.ENTER_PIP -> {
                    if ((ctx as? MainActivity)?.enterPictureInPictureForActiveVideo() != true) {
                        toast(ctx, L.t("Picture-in-picture could not be started.", "تعذّر بدء صورة داخل صورة."))
                    }
                }
            }
        }
    }

    if (!isPictureInPicture && guideOpen) FeaturesGuideDialog(onClose = { guideOpen = false })

    if (!isPictureInPicture && notesOpen) {
        NotificationsDialog(
            notes = notes,
            startExpanded = expandId,
            onClose = vm::closeNotifications,
            onClear = vm::clearNotifications,
            onUpdateEngine = vm::updateEngine,
            onPlayFile = { uri ->
                val item = history.firstOrNull { it.uri == uri }
                if (item != null && fileExists(ctx, item)) {
                    vm.closeNotifications()
                    vm.playNow(listOf(item))
                } else {
                    toast(ctx, L.t("File not found. It may have been moved or deleted.", "الملف غير موجود. ربما تم نقله أو حذفه."))
                }
            },
        )
    }
}

@Composable
private fun BrowserNativeHandoffLoadingWindow(
    isPictureInPicture: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = if (isPictureInPicture) modifier.fillMaxSize() else modifier.width(232.dp).height(130.dp),
        shape = RoundedCornerShape(if (isPictureInPicture) 0.dp else 16.dp),
        color = Color.Black,
        contentColor = Color.White,
        shadowElevation = if (isPictureInPicture) 0.dp else 12.dp,
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = Color.White,
                strokeWidth = 3.dp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                L.t("Starting player…", "جارٍ بدء المشغّل…"),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
}

// ----------------------------------------------------------------------
// Notification bell popup (grouped, expandable entries)
// ----------------------------------------------------------------------

@Composable
fun NotificationsDialog(
    notes: List<AppNotification>,
    startExpanded: Long?,
    onClose: () -> Unit,
    onClear: () -> Unit,
    onUpdateEngine: () -> Unit,
    onPlayFile: (String) -> Unit,
) {
    val fmt = remember { SimpleDateFormat("MMM d • HH:mm", Locale.getDefault()) }
    var expanded by remember(startExpanded) { mutableStateOf(startExpanded) }

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Notifications", "الإشعارات"))
                if (notes.isNotEmpty()) TextButton(onClick = onClear) { Text(tr("Clear all", "مسح الكل")) }
            }
        },
        text = {
            if (notes.isEmpty()) {
                Text(tr("No notifications yet", "لا توجد إشعارات بعد"), color = Muted)
            } else {
                LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(notes, key = { it.id }) { n ->
                        val accent = when (n.type) {
                            "DONE", "ENGINE_UPDATED" -> Green
                            "FAILED", "ENGINE_UPDATE_FAILED" -> Red
                            "ENGINE_NEEDS_UPDATE" -> Amber
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val canExpand = n.files.size > 1          // only grouped notifications expand
                        val single = n.files.size == 1          // a single file shows everything right away
                        val isOpen = expanded == n.id
                        Column(
                            Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                                .then(if (canExpand) Modifier.clickable { expanded = if (isOpen) null else n.id } else Modifier)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!n.read) Text("● ", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                                Text(n.title, color = accent, fontWeight = FontWeight.SemiBold)
                            }
                            if (!single) Text(n.text, fontSize = 13.sp)
                            if (single) {
                                val f = n.files[0]
                                val q = runCatching { qualityLabel(Format.valueOf(f.format), f.quality) }.getOrDefault("")
                                Text(prettyName(f.name), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("${f.format} • $q • ${formatSize(f.sizeBytes)}", color = Muted, fontSize = 12.sp)
                            }
                            Text(fmt.format(n.timeMillis), color = Muted, fontSize = 11.sp)
                            if (single) {
                                TextButton(onClick = { onPlayFile(n.files[0].uri) }) { Text(tr("Play", "تشغيل")) }
                            }

                            if (canExpand) {
                                Text(
                                    (if (isOpen) "▲ " else "▼ ") +
                                        tr("${n.files.size} files — tap for details",
                                            "${n.files.size} ملفات — اضغط للتفاصيل"),
                                    color = MaterialTheme.colorScheme.primary, fontSize = 12.sp,
                                )
                            }
                            if (isOpen) {
                                n.files.forEach { f ->
                                    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                        Text(prettyName(f.name), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        val q = runCatching { qualityLabel(Format.valueOf(f.format), f.quality) }.getOrDefault("")
                                        Text("${f.format} • $q • ${formatSize(f.sizeBytes)}", color = Muted, fontSize = 12.sp)
                                        TextButton(onClick = { onPlayFile(f.uri) }) { Text(tr("Play", "تشغيل")) }
                                    }
                                }
                            }
                            if (n.type == "ENGINE_NEEDS_UPDATE") {
                                TextButton(onClick = onUpdateEngine) { Text(tr("Update now", "حدّث الآن")) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close", "إغلاق")) } },
    )
}

/**
 * The two tabs at the bottom of the screen: Favorites and Playlists. Tapping the open one again goes back to the
 * main tabs (Search / Download / Media / History).
 */
@Composable
private fun BottomTabs(favoritesOpen: Boolean, playlistsOpen: Boolean, vm: DownloaderViewModel, onHome: () -> Unit) {
    HorizontalDivider(color = Muted.copy(alpha = 0.25f))
    Row(Modifier.fillMaxWidth().height(56.dp).background(MaterialTheme.colorScheme.surface)) {
        BottomTab(
            selected = favoritesOpen, label = tr("Favorites", "المفضلة"),
            onClick = { if (favoritesOpen) onHome() else vm.openFavorites() },
        ) { tint -> Sym(if (favoritesOpen) R.drawable.ic_heart else R.drawable.ic_heart_outline, 24.dp, tint = if (favoritesOpen) HeartColor else tint) }
        BottomTab(
            selected = playlistsOpen, label = tr("Playlists", "قوائم التشغيل"),
            onClick = { if (playlistsOpen) onHome() else vm.openPlaylists() },
        ) { tint -> Sym(R.drawable.ic_queue_music, 24.dp, tint = tint) }
    }
}

@Composable
private fun RowScope.BottomTab(selected: Boolean, label: String, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else Muted
    Column(
        Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(color)
        Text(label, color = color, fontSize = 11.sp, maxLines = 1)
    }
}

private fun Modifier.mainPagesSwipe(page: Int, vm: DownloaderViewModel): Modifier = pointerInput(page) {
    var drag = 0f
    val threshold = 72.dp.toPx()
    detectHorizontalDragGestures(
        onHorizontalDrag = { _, amount -> drag += amount },
        onDragEnd = {
            if (abs(drag) >= threshold) {
                val destination = page + if (drag < 0f) 1 else -1
                if (destination in 0..4) openMainSwipePage(vm, destination)
            }
            drag = 0f
        },
        onDragCancel = { drag = 0f },
    )
}

private fun Modifier.returnHomeOnHorizontalSwipe(onHome: () -> Unit): Modifier = pointerInput(onHome) {
    var drag = 0f
    val threshold = 72.dp.toPx()
    detectHorizontalDragGestures(
        onHorizontalDrag = { _, amount -> drag += amount },
        onDragEnd = {
            if (abs(drag) >= threshold) {
                onHome()
            }
            drag = 0f
        },
        onDragCancel = { drag = 0f },
    )
}

private fun openMainSwipePage(vm: DownloaderViewModel, page: Int) {
    vm.closeDetector()
    vm.closeRadio()
    when (page) {
        0 -> { vm.setTab(4); vm.openDetector() }
        1 -> { vm.setTab(4); vm.openRadio() }
        2 -> vm.setTab(1)
        3 -> vm.setTab(2)
        4 -> vm.setTab(3)
    }
}
