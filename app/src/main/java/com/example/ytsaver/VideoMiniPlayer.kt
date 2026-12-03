package com.example.ytsaver

import android.content.Context
import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
internal fun createTextureVideoPlayerView(context: Context): PlayerView =
    LayoutInflater.from(context).inflate(R.layout.preview_player_view, null, false) as PlayerView

enum class VideoMiniSource {
    PLAYER,
    SEARCH_PREVIEW,
    BROWSER,
}

internal enum class PipPrimaryAction {
    PLAY,
    PAUSE,
    REPLAY,
}

internal fun pipPrimaryAction(isPlaying: Boolean, isEnded: Boolean): PipPrimaryAction = when {
    isEnded -> PipPrimaryAction.REPLAY
    isPlaying -> PipPrimaryAction.PAUSE
    else -> PipPrimaryAction.PLAY
}

internal fun shouldAutoEnterVideoPip(source: VideoMiniSource?): Boolean =
    source != null && source != VideoMiniSource.BROWSER

internal enum class VideoBackAction {
    GO_HOME,
    ENTER_PIP,
}

internal fun videoBackAction(isHomeRoot: Boolean): VideoBackAction =
    if (isHomeRoot) VideoBackAction.ENTER_PIP else VideoBackAction.GO_HOME

data class BrowserNativePipHandoff(
    val item: HistoryItem,
    val positionMs: Long,
    val headers: Map<String, String>,
)

internal object PipVideoActionBridge {
    @Volatile private var previewPlayer: Player? = null

    fun setPreviewPlayer(player: Player?) {
        previewPlayer = player
    }

    fun dispatch(context: Context, source: VideoMiniSource, action: BrowserPipAction) {
        if (source == VideoMiniSource.BROWSER) {
            BrowserPipActionBridge.dispatch(action)
            return
        }
        val player = when (source) {
            VideoMiniSource.PLAYER -> PlayerHolder.peek()
            VideoMiniSource.SEARCH_PREVIEW -> previewPlayer
            VideoMiniSource.BROWSER -> null
        } ?: return
        when (action) {
            BrowserPipAction.PREVIOUS -> player.seekToPreviousMediaItem()
            BrowserPipAction.TOGGLE -> {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition()
                    player.play()
                } else {
                    player.playWhenReady = !player.playWhenReady
                }
            }
            BrowserPipAction.NEXT -> player.seekToNextMediaItem()
            BrowserPipAction.SEEK_BACK -> player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
            BrowserPipAction.SEEK_FORWARD -> {
                val target = player.currentPosition + 10_000L
                player.seekTo(if (player.duration > 0) target.coerceAtMost(player.duration) else target)
            }
            BrowserPipAction.STOP -> when (source) {
                VideoMiniSource.PLAYER -> PlayerHolder.clear(context.applicationContext)
                VideoMiniSource.SEARCH_PREVIEW -> player.apply {
                    playWhenReady = false
                    stop()
                    clearMediaItems()
                }
                VideoMiniSource.BROWSER -> Unit
            }
        }
    }
}

fun isVideoMiniPlayerActive(
    currentItemIsVideo: Boolean,
    playerIsPlaying: Boolean,
    videoTrackEnabled: Boolean,
): Boolean = currentItemIsVideo && playerIsPlaying && videoTrackEnabled

fun videoMiniSourceAfterHome(
    playerVideoPlaying: Boolean,
    searchPreviewPlaying: Boolean,
    browserVideoPlaying: Boolean,
    browserOpen: Boolean,
): VideoMiniSource? = when {
    browserOpen && browserVideoPlaying -> VideoMiniSource.BROWSER
    searchPreviewPlaying -> VideoMiniSource.SEARCH_PREVIEW
    playerVideoPlaying -> VideoMiniSource.PLAYER
    else -> null
}

fun miniVideoOffsetAfterDrag(
    offset: Offset,
    dragX: Float,
    dragY: Float,
    minX: Float,
    minY: Float,
): Offset = Offset(
    x = (offset.x + dragX).coerceIn(minX.coerceAtMost(0f), 0f),
    y = (offset.y + dragY).coerceIn(minY.coerceAtMost(0f), 0f),
)

internal fun miniVideoSizeAfterResize(
    width: Float,
    height: Float,
    dragX: Float,
    dragY: Float,
    minWidth: Float,
    maxWidth: Float,
    maxHeight: Float,
): Pair<Float, Float> {
    val aspectRatio = width / height
    val widthDelta = maxOf(dragX, dragY * aspectRatio)
    val upperWidth = minOf(maxWidth, maxHeight * aspectRatio).coerceAtLeast(1f)
    val lowerWidth = minWidth.coerceAtMost(upperWidth)
    val boundedWidth = (width + widthDelta).coerceIn(lowerWidth, upperWidth)
    return boundedWidth to boundedWidth / aspectRatio
}

fun shouldDismissMiniVideoOnSwipe(totalY: Float, threshold: Float): Boolean = totalY > threshold

fun canAdjustVideoQuality(
    format: String?,
    audioOnly: Boolean,
    availableQualityCount: Int,
    sourceUrl: String,
): Boolean = format == "MP4" && !audioOnly && availableQualityCount > 0 && sourceUrl.isNotBlank()

@Composable
fun Modifier.dragMiniVideoWindow(
    onDrag: (Float, Float) -> Unit,
    onDismiss: () -> Unit,
    dismissThreshold: Float,
    onResize: ((Float, Float) -> Unit)? = null,
): Modifier {
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnResize by rememberUpdatedState(onResize)
    return pointerInput(dismissThreshold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var lastPosition = down.position
            var accumulatedX = 0f
            var totalY = 0f
            var dragging = false
            var pinching = false
            var lastPinchDistance = 0f
            val touchSlop = viewConfiguration.touchSlop
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2 && currentOnResize != null) {
                    val first = pressed[0].position
                    val second = pressed[1].position
                    val deltaX = first.x - second.x
                    val deltaY = first.y - second.y
                    val distance = sqrt(deltaX * deltaX + deltaY * deltaY)
                    if (pinching) {
                        val delta = distance - lastPinchDistance
                        if (kotlin.math.abs(delta) > 0.1f) currentOnResize?.invoke(delta, delta)
                    } else {
                        pinching = true
                        dragging = false
                    }
                    lastPinchDistance = distance
                    pressed.forEach { it.consume() }
                    continue
                }
                if (pinching) {
                    if (pressed.isEmpty()) break
                    event.changes.forEach { it.consume() }
                    continue
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val deltaX = change.position.x - lastPosition.x
                val deltaY = change.position.y - lastPosition.y
                lastPosition = change.position
                if (change.pressed) {
                    accumulatedX += deltaX
                    totalY += deltaY
                    if (!dragging && accumulatedX * accumulatedX + totalY * totalY > touchSlop * touchSlop) {
                        dragging = true
                        currentOnDrag(accumulatedX, totalY)
                        change.consume()
                    } else if (dragging) {
                        currentOnDrag(deltaX, deltaY)
                        change.consume()
                    }
                }
                if (!change.pressed) break
            }
            if (dragging && !pinching) {
                if (shouldDismissMiniVideoOnSwipe(totalY, dismissThreshold)) currentOnDismiss()
            }
        }
    }
}

@Composable
@OptIn(UnstableApi::class)
fun MiniVideoWindow(
    player: Player,
    title: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    pictureInPicture: Boolean = false,
) {
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var windowWidth by remember { mutableStateOf(232.dp) }
    var controlsVisible by remember(player, pictureInPicture) { mutableStateOf(false) }
    var touchLocked by remember { mutableStateOf(false) }
    var playerPositionMs by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var playerDurationMs by remember(player) {
        mutableLongStateOf(player.duration.takeIf { it > 0L } ?: 0L)
    }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val windowHeight = windowWidth * (9f / 16f)
    val minX = with(density) { -(configuration.screenWidthDp.dp - windowWidth - 24.dp).toPx() }
    val minY = with(density) { -(configuration.screenHeightDp.dp - windowHeight - 48.dp).toPx() }
    val dismissThreshold = with(density) { 120.dp.toPx() }
    val minWidthPx = with(density) { 160.dp.toPx() }
    val maxWidthPx = with(density) { (configuration.screenWidthDp.dp - 24.dp).toPx() }
    val maxHeightPx = with(density) { (configuration.screenHeightDp.dp - 48.dp).toPx() }
    LaunchedEffect(minX, minY) {
        dragOffset = miniVideoOffsetAfterDrag(dragOffset, 0f, 0f, minX, minY)
    }
    LaunchedEffect(player, controlsVisible) {
        while (isActive && controlsVisible) {
            playerPositionMs = player.currentPosition.coerceAtLeast(0L)
            playerDurationMs = player.duration.takeIf { it > 0L } ?: 0L
            delay(250L)
        }
    }
    Surface(
        modifier = if (pictureInPicture) {
            modifier.fillMaxSize()
        } else {
            modifier.offset { IntOffset(dragOffset.x.roundToInt(), dragOffset.y.roundToInt()) }
                .width(windowWidth).height(windowHeight)
        },
        shape = RoundedCornerShape(if (pictureInPicture) 0.dp else 16.dp),
        color = androidx.compose.ui.graphics.Color.Black,
        contentColor = androidx.compose.ui.graphics.Color.White,
        shadowElevation = 12.dp,
    ) {
        Box(
            Modifier.fillMaxSize().then(
                if (!pictureInPicture) Modifier.dragMiniVideoWindow(
                    onDrag = { x, y ->
                        if (!touchLocked) {
                            dragOffset = miniVideoOffsetAfterDrag(dragOffset, x, y, minX, minY)
                        }
                    },
                    onDismiss = onDismiss,
                    dismissThreshold = dismissThreshold,
                    onResize = if (touchLocked) null else { x, y ->
                            val (width, _) = miniVideoSizeAfterResize(
                                with(density) { windowWidth.toPx() },
                                with(density) { windowHeight.toPx() },
                                x,
                                y,
                                minWidthPx,
                                maxWidthPx,
                                maxHeightPx,
                            )
                            windowWidth = with(density) { width.toDp() }
                        },
                ) else Modifier,
            ),
        ) {
            AndroidView(
                factory = { context ->
                    createTextureVideoPlayerView(context).apply {
                        this.player = player
                        useController = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = {
                    it.player = player
                    it.useController = false
                    it.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(if (pictureInPicture) 0.dp else 16.dp)),
            )
            Box(
                Modifier.fillMaxSize().pointerInput(controlsVisible) {
                    detectTapGestures { controlsVisible = !controlsVisible }
                },
            )
            if (!pictureInPicture && controlsVisible) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title.ifBlank { tr("Now playing", "قيد التشغيل") },
                        modifier = Modifier.weight(1f),
                        color = androidx.compose.ui.graphics.Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { touchLocked = !touchLocked }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = if (touchLocked) tr("Unlock mini player", "إلغاء قفل المشغل المصغّر") else tr("Lock mini player", "قفل المشغل المصغّر"),
                            tint = if (touchLocked) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.65f),
                        )
                    }
                    IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
                        Text(tr("Fullscreen", "ملء الشاشة"), fontSize = 9.sp, color = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Dismiss mini player", "إغلاق المشغل المصغّر"), tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            if (controlsVisible) {
                MiniVideoPlaybackControls(
                    player = player,
                    positionMs = playerPositionMs,
                    durationMs = playerDurationMs,
                    systemPictureInPicture = pictureInPicture,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MiniVideoPlaybackControls(
    player: Player,
    positionMs: Long,
    durationMs: Long,
    systemPictureInPicture: Boolean,
    modifier: Modifier = Modifier,
) {
    val progress = if (durationMs > 0L) {
        (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    var seekFraction by remember(player) { mutableFloatStateOf(progress) }
    var seeking by remember(player) { mutableStateOf(false) }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(positionMs, durationMs, seeking) {
        if (!seeking) seekFraction = progress
    }
    Column(
        modifier.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Slider(
            value = seekFraction,
            onValueChange = {
                seeking = true
                seekFraction = it
            },
            onValueChangeFinished = {
                if (durationMs > 0L) {
                    player.seekTo((seekFraction * durationMs).toLong().coerceIn(0L, durationMs))
                }
                seeking = false
            },
            enabled = durationMs > 0L,
            modifier = Modifier.fillMaxWidth().height(if (systemPictureInPicture) 24.dp else 32.dp),
            colors = SliderDefaults.colors(
                thumbColor = androidx.compose.ui.graphics.Color.White,
                activeTrackColor = androidx.compose.ui.graphics.Color(0xFFE53935),
                inactiveTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f),
            ),
        )
        if (!systemPictureInPicture) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { player.seekToPreviousMediaItem() }) {
                    Icon(
                        painterResource(R.drawable.ic_skip_previous),
                        contentDescription = tr("Previous video", "الفيديو السابق"),
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
                IconButton(onClick = {
                    when (playbackState) {
                        Player.STATE_ENDED -> {
                            player.seekToDefaultPosition()
                            player.play()
                        }
                        else -> if (isPlaying) player.pause() else player.play()
                    }
                }) {
                    val icon = when {
                        playbackState == Player.STATE_ENDED -> R.drawable.ic_replay
                        isPlaying -> R.drawable.ic_pause
                        else -> R.drawable.ic_play
                    }
                    val description = when {
                        playbackState == Player.STATE_ENDED -> tr("Replay video", "إعادة تشغيل الفيديو")
                        isPlaying -> tr("Pause video", "إيقاف الفيديو مؤقتًا")
                        else -> tr("Play video", "تشغيل الفيديو")
                    }
                    Icon(
                        painterResource(icon),
                        contentDescription = description,
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
                IconButton(onClick = { player.seekToNextMediaItem() }) {
                    Icon(
                        painterResource(R.drawable.ic_skip_next),
                        contentDescription = tr("Next video", "الفيديو التالي"),
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
            }
        }
    }
}
