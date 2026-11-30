package com.example.ytsaver

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Calendar

/** User-configurable Home sections. The library section is always shown separately at the bottom. */
object HomePrefs {
    val SECTIONS = listOf("shortcuts", "recommend_audio", "recommend_video", "played", "recent", "smart")
    fun on(ctx: android.content.Context, id: String) = Prefs.bool(ctx, "home_$id", true)
    fun set(ctx: android.content.Context, id: String, v: Boolean) = Prefs.putBool(ctx, "home_$id", v)
}

private fun greeting(): Pair<String, String> {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        h < 5 -> "Good night" to "طاب مساؤك"
        h < 12 -> "Good morning" to "صباح الخير"
        h < 18 -> "Good afternoon" to "مساء الخير"
        else -> "Good evening" to "مساء الخير"
    }
}

/** The dashboard: what the app can do and what the user was doing, at a glance. */
@Composable
fun HomeTab(vm: DownloaderViewModel) {
    val ctx = LocalContext.current
    val history by vm.history.collectAsStateWithLifecycle()
    val job by vm.state.collectAsStateWithLifecycle()
    val recommendations by vm.recommendations.collectAsStateWithLifecycle()
    val recommendationPlayer by vm.recommendationVideoPlayer.collectAsStateWithLifecycle()
    var customize by remember { mutableStateOf(false) }
    var homeMenuOpen by remember { mutableStateOf(false) }
    // the shown sections are read again after the dialog closes
    var version by remember { mutableStateOf(0) }
    val show = HomePrefs.SECTIONS.associateWith { HomePrefs.on(ctx, it) } + ("library" to true)
    val scrollState = rememberScrollState()
    val refreshThreshold = with(LocalDensity.current) { 112.dp.toPx() }
    var pullDistance by remember { mutableFloatStateOf(0f) }
    val refreshConnection = remember(vm, scrollState, refreshThreshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && scrollState.value == 0) {
                    pullDistance = (pullDistance + available.y * 0.65f).coerceAtMost(refreshThreshold * 1.25f)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (pullDistance >= refreshThreshold) vm.refreshRecommendations(forceFresh = true)
                pullDistance = 0f
                return Velocity.Zero
            }
        }
    }

    val recent = remember(history) { history.sortedByDescending { it.timeMillis }.take(12) }
    val playedItems = remember(history, version) {
        val byUri = history.associateBy { it.uri }
        PlayLog.recent(ctx, 12).mapNotNull { byUri[it] }
    }
    val audioRecommendationsOn = show["recommend_audio"] == true && Prefs.homeRecommendations(ctx, "audio")
    val videoRecommendationsOn = show["recommend_video"] == true && Prefs.homeRecommendations(ctx, "video")

    fun play(item: HistoryItem) {
        if (fileExists(ctx, item)) vm.playNow(listOf(item))
        else toast(ctx, L.t("File not found. It may have been moved or deleted.", "الملف غير موجود. ربما تم نقله أو حذفه."))
    }

    Column(
        Modifier.fillMaxSize().nestedScroll(refreshConnection).verticalScroll(scrollState)
            .padding(horizontal = Vv.lg, vertical = Vv.md),
        verticalArrangement = Arrangement.spacedBy(Vv.lg),
    ) {
        if (recommendations.loading || pullDistance > 0f) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (recommendations.loading) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    if (recommendations.loading) tr("Refreshing recommendations…", "جارٍ تحديث المقترحات…")
                    else tr("Pull down to refresh recommendations", "اسحب للأسفل لتحديث المقترحات"),
                    color = Muted,
                    fontSize = VvText.caption,
                    modifier = Modifier.padding(start = Vv.sm),
                )
            }
        }

        // ---- greeting
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
            VvLogo(44.dp)
            Column(Modifier.weight(1f)) {
                Text(tr(greeting().first, greeting().second), color = Muted, fontSize = VvText.caption)
                Text(tr("What are we playing?", "ماذا نشغّل اليوم؟"), fontSize = VvText.title, fontWeight = FontWeight.Bold)
            }
            Box {
                androidx.compose.material3.IconButton(onClick = { homeMenuOpen = true }, modifier = Modifier.size(Vv.touch)) {
                    Sym(R.drawable.ic_more, 22.dp, tint = MaterialTheme.colorScheme.onSurface)
                }
                DropdownMenu(expanded = homeMenuOpen, onDismissRequest = { homeMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(tr("Customize Home", "تخصيص الرئيسية")) },
                        onClick = { homeMenuOpen = false; customize = true },
                    )
                    Text(
                        tr("Recommendations Player", "مشغّل التوصيات"),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Muted,
                        fontSize = 12.sp,
                    )
                    RecommendationVideoPlayer.values().forEach { option ->
                        DropdownMenuItem(
                            text = { Text(recommendationVideoPlayerLabel(option)) },
                            leadingIcon = if (option == recommendationPlayer) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                homeMenuOpen = false
                                vm.setRecommendationVideoPlayer(option)
                            },
                        )
                    }
                }
            }
        }

        // ---- search bar: opens the Search tab
        Row(
            Modifier.fillMaxWidth().height(Vv.touch + 4.dp).clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(role = Role.Button) { vm.setTab(0) }
                .padding(horizontal = Vv.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Vv.md),
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = Muted)
            Text(tr("Search songs, artists, videos…", "ابحث عن أغنية أو فنان أو فيديو…"), color = Muted, fontSize = VvText.body)
        }

        // ---- a download that is running (tap for details)
        if (job.phase == Phase.Working) {
            VvCard(Modifier.fillMaxWidth(), onClick = { vm.setTab(1) }) {
                Text(tr("Downloading", "جارٍ التنزيل"), fontWeight = FontWeight.SemiBold)
                Text(job.message.replace("\n", " "), color = Muted, fontSize = VvText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(Vv.sm))
                LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
            }
        }

        // ---- shortcuts
        if (show["shortcuts"] == true) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                VvIconTile(R.drawable.ic_music_search, tr("Radar", "رادار"), vm::openDetector, Modifier.weight(1f))
                VvIconTile(R.drawable.ic_radio, tr("Radio", "الراديو"), vm::openRadio, Modifier.weight(1f), accent = MaterialTheme.colorScheme.secondary)
                VvIconTile(R.drawable.ic_download, tr("Download", "التنزيل"), { vm.setTab(1) }, Modifier.weight(1f))
                VvIconTile(R.drawable.ic_folder, tr("Media", "الوسائط"), { vm.setTab(2) }, Modifier.weight(1f), accent = MaterialTheme.colorScheme.secondary)
                VvIconTile(R.drawable.ic_history, tr("History", "السجل"), { vm.setTab(3) }, Modifier.weight(1f))
            }
        }

        if (audioRecommendationsOn) {
            VvSectionHeader(tr("Recommended music", "موسيقى مقترحة"))
            RecommendationRow(
                items = recommendations.music.filter(RecommendationActivity::isMusicVideoRecommendation),
                loading = recommendations.loading,
                prefetchPlayableTracks = true,
                onAddToNowPlaying = { entry -> vm.enqueuePlaylists(listOf(entry)) },
                onClick = { item ->
                    val url = if (item.isAudio) LinkResolver.youtubeVideoUrlFromMusic(item.url) else item.url
                    if (url != null) vm.playEntries(
                        listOf(item.copy(url = url).toEntry().copy(preferThumbArtwork = true, isMusicRecommendation = true)),
                    ) else toast(ctx, L.t("This recommendation isn't a playable track.", "هذا الاقتراح ليس مقطعًا موسيقيًا قابلاً للتشغيل."))
                },
                onDownload = { vm.sendToDownload(it.url, asMp3 = true, quality = 192) },
                onMoreLikeThis = { vm.moreLikeThisRecommendation(it, fromMusic = true) },
                onRemove = { vm.removeRecommendation(it, fromMusic = true) },
            )
        }

        if (videoRecommendationsOn) {
            VvSectionHeader(tr("Recommended videos", "فيديوهات مقترحة"))
            RecommendationRow(
                items = recommendations.videos.filter(RecommendationActivity::isNonMusicVideo),
                loading = recommendations.loading,
                prefetchPlayableTracks = true,
                onClick = vm::playVideoRecommendation,
                onDownload = { vm.sendToDownload(it.url, asMp4 = true) },
                onMoreLikeThis = { vm.moreLikeThisRecommendation(it, fromMusic = false) },
                onRemove = { vm.removeRecommendation(it, fromMusic = false) },
            )
        }

        // ---- recently played (the last files that were started)
        if (show["played"] == true && playedItems.isNotEmpty()) {
            VvSectionHeader(tr("Recently played", "تم تشغيله مؤخرًا"))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
                items(playedItems, key = { it.uri }) { item ->
                    MediaCard(item, subtitle = "${item.format} • ${formatSize(item.sizeBytes)}", onClick = { play(item) })
                }
            }
        }

        // ---- recently downloaded
        if (show["recent"] == true) {
            VvSectionHeader(tr("Recently downloaded", "التنزيلات الأخيرة"), tr("See all", "عرض الكل"), onAction = { vm.setTab(2) })
            if (recent.isEmpty()) {
                VvCard(Modifier.fillMaxWidth()) {
                    VvEmptyState(
                        title = tr("Nothing saved yet", "لا يوجد شيء محفوظ بعد"),
                        message = tr("Find a song or a video, and save it. It will show up here.", "ابحث عن أغنية أو فيديو واحفظه. سيظهر هنا."),
                        actionLabel = tr("Start searching", "ابدأ البحث"),
                        onAction = { vm.setTab(0) },
                    )
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
                    items(recent, key = { it.uri }) { item ->
                        MediaCard(item, subtitle = "${item.format} • ${formatSize(item.sizeBytes)}", onClick = { play(item) })
                    }
                }
            }
        }

        // ---- smart playlists: built by the app from what is saved
        val smart = remember(history) { SmartPlaylists.build(history) }
        if (show["smart"] == true && smart.isNotEmpty()) {
            VvSectionHeader(tr("Smart playlists", "قوائم تشغيل ذكية"))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Vv.sm)) {
                items(smart, key = { it.id }) { sp ->
                    VvChip(tr(sp.en, sp.ar) + " (${sp.items.size})", selected = false, onClick = {
                        val playable = sp.items.filter { fileExists(ctx, it) }
                        if (playable.isEmpty()) toast(ctx, L.t("File not found. It may have been moved or deleted.", "الملف غير موجود. ربما تم نقله أو حذفه."))
                        else vm.playNow(playable)
                    })
                }
            }
        }

        // ---- library shortcuts
        if (show["library"] == true) {
            VvSectionHeader(tr("Your library", "مكتبتك"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
                LibraryTile(tr("Favorites", "المفضلة"), R.drawable.ic_heart, Modifier.weight(1f), vm::openFavorites)
                LibraryTile(tr("Playlists", "قوائم التشغيل"), R.drawable.ic_queue_music, Modifier.weight(1f), vm::openPlaylists)
            }
        }
        Spacer(Modifier.height(Vv.lg))
    }

    if (customize) {
        AlertDialog(
            onDismissRequest = { customize = false },
            title = { Text(tr("Customize Home", "تخصيص الرئيسية")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Vv.sm)) {
                    HomePrefs.SECTIONS.forEach { id ->
                        var on by remember(id) { mutableStateOf(HomePrefs.on(ctx, id)) }
                        Row(Modifier.fillMaxWidth().height(Vv.touch), verticalAlignment = Alignment.CenterVertically) {
                            Text(sectionName(id), Modifier.weight(1f))
                            Switch(checked = on, onCheckedChange = { on = it; HomePrefs.set(ctx, id, it) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { customize = false; version++ }) { Text(tr("Done", "تم")) } },
        )
    }
}

private fun sectionName(id: String) = when (id) {
    "recommend_audio" -> L.t("Recommended music", "موسيقى مقترحة")
    "recommend_video" -> L.t("Recommended videos", "فيديوهات مقترحة")
    "shortcuts" -> L.t("Shortcuts", "الاختصارات")
    "recent" -> L.t("Recently downloaded", "التنزيلات الأخيرة")
    "played" -> L.t("Recently played", "تم تشغيله مؤخرًا")
    "smart" -> L.t("Smart playlists", "قوائم تشغيل ذكية")
    else -> L.t("Your library", "مكتبتك")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecommendationRow(
    items: List<FeedItem>,
    loading: Boolean,
    prefetchPlayableTracks: Boolean = false,
    onAddToNowPlaying: ((PlEntry) -> Unit)? = null,
    onClick: (FeedItem) -> Unit,
    onDownload: (FeedItem) -> Unit,
    onMoreLikeThis: ((FeedItem) -> Unit)? = null,
    onRemove: ((FeedItem) -> Unit)? = null,
) {
    val musicRow = onAddToNowPlaying != null
    if (items.isEmpty()) {
        Text(
            when {
                musicRow && loading -> tr("Finding music picks…", "جارٍ العثور على اقتراحات موسيقية…")
                musicRow -> tr("Music picks will appear here.", "ستظهر اقتراحات الموسيقى هنا.")
                loading -> tr("Finding podcasts, documentaries, and more…", "جارٍ العثور على بودكاست وأفلام وثائقية وغيرها…")
                else -> tr("Non-music video picks will appear here.", "ستظهر هنا اقتراحات فيديوهات غير موسيقية.")
            },
            color = Muted,
            fontSize = VvText.caption,
        )
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
        items(items, key = { it.url }) { item ->
            var menuOpen by remember(item.url) { mutableStateOf(false) }
            var addToPlaylistOpen by remember(item.url) { mutableStateOf(false) }
            val host = hostOf(item.url).removePrefix("www.")
            val youtubeVideoUrl = item.url.takeIf {
                host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
            }
            val youtubeUrl = LinkResolver.youtubeVideoUrlFromMusic(item.url)
            val entryUrl = if (item.isAudio) youtubeUrl ?: item.url else youtubeVideoUrl ?: item.url
            val playlistEntry = remember(item.url, item.title, item.uploader, entryUrl, musicRow) {
                item.copy(url = entryUrl).toEntry().copy(isMusicRecommendation = musicRow)
            }
            val playablePrefetchUrl = if (item.isAudio) youtubeUrl else youtubeVideoUrl
            if (prefetchPlayableTracks && playablePrefetchUrl != null) {
                LaunchedEffect(playablePrefetchUrl, item.isAudio) {
                    FeedLoader.prefetchPlayableStream(playablePrefetchUrl, audio = item.isAudio)
                }
            }
            val artworkWidth = if (item.isAudio) 150.dp else 180.dp
            val artworkHeight = if (item.isAudio) 150.dp else 101.25.dp
            Column(Modifier.width(artworkWidth), verticalArrangement = Arrangement.spacedBy(Vv.xs)) {
                Box {
                    RecommendationArtwork(
                        item,
                        Modifier.size(width = artworkWidth, height = artworkHeight)
                            .clip(RoundedCornerShape(Vv.rMedium))
                            .combinedClickable(
                                role = Role.Button,
                                onClick = { onClick(item) },
                                onLongClick = { menuOpen = true },
                            ),
                    )
                    Box(Modifier.align(Alignment.TopEnd)) {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.MoreVert, contentDescription = tr("More options", "خيارات إضافية"))
                        }
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (onAddToNowPlaying != null) {
                            DropdownMenuItem(
                                text = { Text(tr("Add to playlist", "إضافة إلى قائمة تشغيل")) },
                                onClick = {
                                    menuOpen = false
                                    addToPlaylistOpen = true
                                },
                            )
                        }
                        if (onMoreLikeThis != null) {
                            DropdownMenuItem(
                                text = { Text(tr("More like this", "المزيد من هذا النوع")) },
                                onClick = {
                                    menuOpen = false
                                    onMoreLikeThis(item)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(if (musicRow || item.isAudio) tr("Download as MP3", "تنزيل بصيغة MP3") else tr("Download as MP4", "تنزيل بصيغة MP4"))
                            },
                            onClick = {
                                menuOpen = false
                                onDownload(item)
                            },
                        )
                        if (onRemove != null) {
                            DropdownMenuItem(
                                text = { Text(tr("Not interested", "غير مهتم")) },
                                onClick = {
                                    menuOpen = false
                                    onRemove(item)
                                },
                            )
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().combinedClickable(
                        role = Role.Button,
                        onClick = { onClick(item) },
                        onLongClick = { menuOpen = true },
                    ),
                ) {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = VvText.body)
                    Text(item.uploader, color = Muted, fontSize = VvText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.recommendationReason?.let { reason ->
                        val label = when (reason) {
                            "activity" -> tr("Based on your activity", "بناءً على نشاطك")
                            "feedback" -> tr("Based on your feedback", "بناءً على ملاحظاتك")
                            "search" -> tr("Related to a search", "مرتبط ببحث")
                            "recent" -> tr("Recently uploaded", "مُضاف حديثًا")
                            "related" -> tr("Related to your interests", "مرتبط باهتماماتك")
                            "discovery" -> tr("A new discovery", "اكتشاف جديد")
                            else -> null
                        }
                        label?.let { Text(it, color = Muted, fontSize = 10.sp, maxLines = 1) }
                    }
                }
            }
            if (addToPlaylistOpen) {
                AddToPlaylistDialog(
                    entries = listOf(playlistEntry),
                    onNowPlaying = onAddToNowPlaying?.let { add -> { add(playlistEntry) } },
                    allowedKinds = setOf(KIND_ONLINE),
                ) { addToPlaylistOpen = false }
            }
        }
    }
}

@Composable
private fun RecommendationArtwork(item: FeedItem, modifier: Modifier) {
    val coverUrl = item.thumbUrl ?: TrackArt.youtubeThumbUrl(item.url)
    RemoteCover(coverUrl, item.title, item.isAudio, modifier, iconSize = 30.dp)
}


/** A card with the picture of the file (video frame, album cover or the artist's photo), its name and one line of detail. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaCard(
    item: HistoryItem,
    subtitle: String,
    onClick: () -> Unit,
    menuContent: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    var menuOpen by remember(item.uri) { mutableStateOf(false) }
    Column(
        Modifier.width(150.dp).clip(RoundedCornerShape(Vv.rMedium)).combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = if (menuContent == null) null else ({ menuOpen = true }),
        ),
        verticalArrangement = Arrangement.spacedBy(Vv.xs),
    ) {
        Box {
            TrackArtImage(item, Modifier.size(150.dp).clip(RoundedCornerShape(Vv.rMedium)), iconSize = 40.dp)
            if (menuContent != null) {
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuOpen = true }) {
                        Sym(R.drawable.ic_more, 22.dp, tint = Color.White)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        menuContent { menuOpen = false }
                    }
                }
            }
        }
        Text(prettyName(item.name), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = VvText.body)
        Text(subtitle, color = Muted, fontSize = VvText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LibraryTile(label: String, iconRes: Int, modifier: Modifier, onClick: () -> Unit) {
    VvCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Vv.md)) {
            Sym(iconRes, 24.dp, tint = MaterialTheme.colorScheme.primary)
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}
