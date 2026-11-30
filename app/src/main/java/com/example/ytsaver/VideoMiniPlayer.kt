package com.example.ytsaver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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

enum class VideoMiniSource {
    PLAYER,
    SEARCH_PREVIEW,
    BROWSER,
}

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
) {
    var dragOffset by remember { mutableStateOf(IntOffset.Zero) }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val minX = with(density) { -(configuration.screenWidthDp.dp - 232.dp - 24.dp).toPx().roundToInt() }
    val minY = with(density) { -(configuration.screenHeightDp.dp - 170.dp - 48.dp).toPx().roundToInt() }
    val dismissThreshold = with(density) { 120.dp.toPx() }
    Surface(
        modifier = modifier.offset { dragOffset }.width(232.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        shadowElevation = 12.dp,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(38.dp)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(start = 12.dp)
                    .dragMiniVideoWindow(
                        onDrag = { x, y ->
                            dragOffset = miniVideoOffsetAfterDrag(dragOffset, x, y, minX, minY)
                        },
                        onDismiss = onDismiss,
                        dismissThreshold = dismissThreshold,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title.ifBlank { tr("Now playing", "قيد التشغيل") },
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
                    Text(tr("Open", "فتح"), fontSize = 10.sp, color = MaterialTheme.colorScheme.onPrimary)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Dismiss mini player", "إغلاق المشغل المصغّر"), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }

            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        this.player = player
                        useController = true
                        controllerShowTimeoutMs = 2500
                        controllerHideOnTouch = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = { it.player = player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxWidth().height(132.dp),
            )
        }
    }
}

@Composable
@OptIn(UnstableApi::class)
fun MiniVideoPipContent(
    player: Player,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context ->
            (android.view.LayoutInflater.from(context)
                .inflate(R.layout.mini_video_pip_player, null) as PlayerView).apply {
                this.player = player
                useController = true
                controllerShowTimeoutMs = 2500
                controllerHideOnTouch = true
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}
