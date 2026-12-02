package com.example.ytsaver

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@OptIn(UnstableApi::class)
internal fun createTextureVideoPlayerView(context: Context): PlayerView =
    LayoutInflater.from(context).inflate(R.layout.preview_player_view, null, false) as PlayerView

enum class VideoMiniSource {
    PLAYER,
    SEARCH_PREVIEW,
    BROWSER,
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
    offset: IntOffset,
    dragX: Float,
    dragY: Float,
    minX: Int,
    minY: Int,
): IntOffset = IntOffset(
    x = (offset.x + dragX.roundToInt()).coerceIn(minX, 0),
    y = (offset.y + dragY.roundToInt()).coerceIn(minY, 0),
)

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
): Modifier {
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return pointerInput(dismissThreshold) {
        var totalY = 0f
        detectDragGestures(
            onDragStart = { totalY = 0f },
            onDragEnd = {
                if (shouldDismissMiniVideoOnSwipe(totalY, dismissThreshold)) currentOnDismiss()
            },
            onDrag = { change, amount ->
                totalY += amount.y
                currentOnDrag(amount.x, amount.y)
                change.consume()
            },
        )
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
    var dragOffset by remember { mutableStateOf(IntOffset.Zero) }
    var controlsVisible by remember { mutableStateOf(false) }
    var touchLocked by remember { mutableStateOf(false) }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val minX = with(density) { -(configuration.screenWidthDp.dp - 232.dp - 24.dp).toPx().roundToInt() }
    val minY = with(density) { -(configuration.screenHeightDp.dp - 132.dp - 48.dp).toPx().roundToInt() }
    val dismissThreshold = with(density) { 120.dp.toPx() }
    Surface(
        modifier = if (pictureInPicture) {
            modifier.fillMaxSize()
        } else {
            modifier.offset { dragOffset }.width(232.dp).height(132.dp)
        },
        shape = RoundedCornerShape(0.dp),
        color = androidx.compose.ui.graphics.Color.Black,
        contentColor = androidx.compose.ui.graphics.Color.White,
        shadowElevation = 12.dp,
    ) {
        Box(
            Modifier.fillMaxSize().then(
                if (!pictureInPicture && !touchLocked) Modifier.dragMiniVideoWindow(
                    onDrag = { x, y -> dragOffset = miniVideoOffsetAfterDrag(dragOffset, x, y, minX, minY) },
                    onDismiss = onDismiss,
                    dismissThreshold = dismissThreshold,
                ) else Modifier,
            ),
        ) {
            AndroidView(
                factory = { context ->
                    createTextureVideoPlayerView(context).apply {
                        this.player = player
                        useController = !touchLocked || pictureInPicture
                        controllerShowTimeoutMs = 2500
                        controllerHideOnTouch = true
                        controllerAutoShow = false
                        setControllerVisibilityListener(
                            PlayerView.ControllerVisibilityListener { visibility ->
                                controlsVisible = visibility == View.VISIBLE && !pictureInPicture
                            },
                        )
                        hideController()
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = {
                    it.player = player
                    it.useController = !touchLocked || pictureInPicture
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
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
                            if (touchLocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                            contentDescription = if (touchLocked) tr("Unlock mini player", "إلغاء قفل المشغل المصغّر") else tr("Lock mini player", "قفل المشغل المصغّر"),
                            tint = androidx.compose.ui.graphics.Color.White,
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
