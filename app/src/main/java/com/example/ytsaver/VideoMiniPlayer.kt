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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.math.abs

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

fun Modifier.dismissOnSwipe(onDismiss: () -> Unit): Modifier = pointerInput(onDismiss) {
    var dragX = 0f
    var dragY = 0f
    val threshold = 56.dp.toPx()
    detectDragGestures(
        onDragStart = {
            dragX = 0f
            dragY = 0f
        },
        onDragEnd = {
            if (maxOf(abs(dragX), abs(dragY)) >= threshold) onDismiss()
        },
        onDragCancel = {
            dragX = 0f
            dragY = 0f
        },
        onDrag = { change, amount ->
            dragX += amount.x
            dragY += amount.y
            change.consume()
        },
    )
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
    Surface(
        modifier = modifier.width(232.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF171717),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color(0xFFE53935)),
        shadowElevation = 12.dp,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(38.dp).background(Color(0xFFB71C1C)).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title.ifBlank { tr("Now playing", "قيد التشغيل") },
                    modifier = Modifier.weight(1f).dismissOnSwipe(onDismiss),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
                    Text(tr("Open", "فتح"), fontSize = 10.sp, color = Color.White)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Dismiss mini player", "إغلاق المشغل المصغّر"), tint = Color.White)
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
        modifier = modifier,
    )
}
