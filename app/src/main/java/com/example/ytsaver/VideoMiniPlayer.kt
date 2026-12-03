package com.example.ytsaver

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlin.math.roundToInt
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
internal fun createTextureVideoPlayerView(context: Context): PlayerView =
    LayoutInflater.from(context).inflate(R.layout.preview_player_view, null, false) as PlayerView

private data class ReplayButtonListenerBinding(val player: Player, val listener: Player.Listener)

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
    var controlsVisible by remember { mutableStateOf(false) }
    var touchLocked by remember { mutableStateOf(false) }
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
                        useController = !touchLocked || pictureInPicture
                        controllerShowTimeoutMs = if (pictureInPicture) 0 else 2500
                        controllerHideOnTouch = !pictureInPicture
                        controllerAutoShow = pictureInPicture
                        setControllerVisibilityListener(
                            PlayerView.ControllerVisibilityListener { visibility ->
                                controlsVisible = visibility == View.VISIBLE && !pictureInPicture
                                showReplayButtonIfEnded(this, visibility, pictureInPicture)
                            },
                        )
                        bindReplayButtonListener(this, player, pictureInPicture)
                        setTag(R.id.pip_controller_mode, pictureInPicture)
                        if (pictureInPicture) showController() else hideController()
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = {
                    val wasPictureInPicture = it.getTag(R.id.pip_controller_mode) as? Boolean ?: false
                    it.player = player
                    it.useController = !touchLocked || pictureInPicture
                    it.controllerShowTimeoutMs = if (pictureInPicture) 0 else 2500
                    it.controllerHideOnTouch = !pictureInPicture
                    it.controllerAutoShow = pictureInPicture
                    it.setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controlsVisible = visibility == View.VISIBLE && !pictureInPicture
                            showReplayButtonIfEnded(it, visibility, pictureInPicture)
                        },
                    )
                    bindReplayButtonListener(it, player, pictureInPicture)
                    if (pictureInPicture && !wasPictureInPicture) it.showController()
                    if (!pictureInPicture && wasPictureInPicture) it.hideController()
                    it.setTag(R.id.pip_controller_mode, pictureInPicture)
                    it.findViewById<ImageButton>(androidx.media3.ui.R.id.exo_play)?.setOnClickListener {
                        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                        player.play()
                    }
                },
                onRelease = {
                    (it.getTag(R.id.pip_replay_button_listener) as? ReplayButtonListenerBinding)?.let { binding ->
                        binding.player.removeListener(binding.listener)
                    }
                    it.setTag(R.id.pip_replay_button_listener, null)
                    it.setTag(R.id.pip_controller_mode, null)
                    it.player = null
                },
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(if (pictureInPicture) 0.dp else 16.dp)),
            )
            if (!pictureInPicture && touchLocked) {
                Box(
                    Modifier.fillMaxSize().clickable(onClick = {}),
                )
            }
            if (!pictureInPicture && (controlsVisible || touchLocked)) {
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
        }
    }
}

private fun showReplayButtonIfEnded(playerView: PlayerView, visibility: Int, pictureInPicture: Boolean) {
    if (!pictureInPicture || visibility != View.VISIBLE || playerView.player?.playbackState != Player.STATE_ENDED) return
    playerView.findViewById<ImageButton>(androidx.media3.ui.R.id.exo_play)?.apply {
        setImageResource(R.drawable.ic_replay)
        contentDescription = L.t("Replay video", "إعادة تشغيل الفيديو")
    }
}

private fun bindReplayButtonListener(playerView: PlayerView, player: Player, pictureInPicture: Boolean) {
    val oldBinding = playerView.getTag(R.id.pip_replay_button_listener) as? ReplayButtonListenerBinding
    if (oldBinding?.player !== player) {
        oldBinding?.player?.removeListener(oldBinding.listener)
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                showReplayButtonIfEnded(playerView, View.VISIBLE, pictureInPicture)
            }
        }
        player.addListener(listener)
        playerView.setTag(R.id.pip_replay_button_listener, ReplayButtonListenerBinding(player, listener))
    }
    showReplayButtonIfEnded(playerView, View.VISIBLE, pictureInPicture)
}
