package com.example.ytsaver

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

fun prettyName(name: String): String = name.substringBeforeLast('.').replace('_', ' ')

/**
 * One player for the whole app. The screen and the background playback service
 * share it, so audio/video keeps playing when the app is not on screen.
 */
@OptIn(UnstableApi::class)
object PlayerHolder {
    private const val STREAM_CACHE_BYTES = 64L * 1024 * 1024
    private const val PREFETCH_SEGMENT_BYTES = 256L * 1024

    private data class SegmentPrefetchKey(val pageUrl: String, val streamUrl: String)

    private var player: ExoPlayer? = null
    private var playerContext: Context? = null
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null
    private var cachedYoutubeMediaSourceFactory: DefaultMediaSourceFactory? = null
    private var cachedStreamCache: SimpleCache? = null

    private val _entries = MutableStateFlow<List<HistoryItem>>(emptyList())
    /** The "Now playing" list, in the same order as the player's media items. */
    val entries: StateFlow<List<HistoryItem>> = _entries.asStateFlow()

    private val _playing = MutableStateFlow(false)
    /** True while something is playing (the animated background freezes then). */
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _videoPlaying = MutableStateFlow(false)
    /** True only while a video file's video track is actively playing. */
    val videoPlaying: StateFlow<Boolean> = _videoPlaying.asStateFlow()

    private val _artworkWatermarkVisible = MutableStateFlow(false)
    val artworkWatermarkVisible: StateFlow<Boolean> = _artworkWatermarkVisible.asStateFlow()

    // some sites only serve a stream to a request that carries their cookies / referer / user-agent
    private val streamHeaders = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    private val segmentPrefetchKeys = ConcurrentHashMap.newKeySet<SegmentPrefetchKey>()
    private val cancelledSegmentPrefetches = ConcurrentHashMap.newKeySet<SegmentPrefetchKey>()
    private val segmentPrefetches = ConcurrentHashMap<SegmentPrefetchKey, CacheWriter>()
    private val artworkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun registerHeaders(url: String, headers: Map<String, String>) {
        if (headers.isNotEmpty()) streamHeaders[url] = headers
    }

    @OptIn(UnstableApi::class)
    fun prefetchYouTubeSegments(ctx: Context, pageUrl: String, stream: StreamInfo) {
        val cache = try {
            streamCache(ctx)
        } catch (e: Exception) {
            android.util.Log.w("PlayerHolder", "YouTube segment cache is unavailable", e)
            return
        }
        val factory = cacheDataSourceFactory(
            ctx,
            cache,
            upstreamDataSourceFactory(ctx, connectTimeoutMs = 5_000, readTimeoutMs = 5_000),
        )
        stream.urls.take(2).forEach { url ->
            val key = SegmentPrefetchKey(pageUrl, url)
            if (!segmentPrefetchKeys.add(key)) return@forEach
            registerHeaders(url, stream.headers)
            val writer = CacheWriter(
                factory.createDataSource(),
                DataSpec.Builder().setUri(Uri.parse(url)).setLength(PREFETCH_SEGMENT_BYTES).build(),
                ByteArray(64 * 1024),
                null,
            )
            segmentPrefetches[key] = writer
            try {
                writer.cache()
            } catch (e: Exception) {
                if (key !in cancelledSegmentPrefetches) {
                    android.util.Log.w("PlayerHolder", "YouTube stream segment prefetch failed", e)
                }
            } finally {
                segmentPrefetches.remove(key, writer)
                segmentPrefetchKeys.remove(key)
                cancelledSegmentPrefetches.remove(key)
            }
        }
    }

    fun prioritizeYouTubePlayback(pageUrl: String) {
        cancelSegmentPrefetches { it.pageUrl != pageUrl }
    }

    fun cancelYouTubeSegmentPrefetch(pageUrl: String) {
        cancelSegmentPrefetches { it.pageUrl == pageUrl }
    }

    private fun cancelSegmentPrefetches(shouldCancel: (SegmentPrefetchKey) -> Boolean) {
        segmentPrefetches.entries
            .filter { shouldCancel(it.key) }
            .forEach {
                if (segmentPrefetches[it.key] === it.value) {
                    cancelledSegmentPrefetches.add(it.key)
                    it.value.cancel()
                    if (segmentPrefetches[it.key] !== it.value) cancelledSegmentPrefetches.remove(it.key)
                }
            }
    }

    @OptIn(UnstableApi::class)
    fun youtubeMediaSourceFactory(ctx: Context): DefaultMediaSourceFactory =
        DefaultMediaSourceFactory(youtubeDataSourceFactory(ctx))

    @OptIn(UnstableApi::class)
    @Synchronized
    fun get(ctx: Context): ExoPlayer {
        player?.let { return it }
        val upstream = upstreamDataSourceFactory(ctx)
        val sourceFactory = DefaultMediaSourceFactory(upstream)
        val youtubeSourceFactory = DefaultMediaSourceFactory(youtubeDataSourceFactory(ctx))
        val p = ExoPlayer.Builder(ctx.applicationContext)
            .setMediaSourceFactory(sourceFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(50_000, 120_000, 400, 1_000)
                    .build(),
            )
            .setAudioAttributes(MEDIA_ATTRIBUTES, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)       // keeps the CPU and Wi-Fi awake while a stream plays with the screen off
            .setSeekBackIncrementMs(10_000L)        // the seek buttons (app, lock screen, car) jump 10 s
            .setSeekForwardIncrementMs(10_000L)
            .build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        playerContext = ctx.applicationContext
        mediaSourceFactory = sourceFactory
        cachedYoutubeMediaSourceFactory = youtubeSourceFactory
        player = p
        attachBookkeeping(p, ctx.applicationContext)
        return p
    }

    private fun upstreamDataSourceFactory(
        ctx: Context,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
    ): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(connectTimeoutMs)
            .setReadTimeoutMs(readTimeoutMs)
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(ctx.applicationContext, http)) { spec ->
            val headers = streamHeaders[spec.uri.toString()]
            if (headers != null) spec.withAdditionalHeaders(headers) else spec
        }
    }

    @OptIn(UnstableApi::class)
    private fun youtubeDataSourceFactory(ctx: Context): DataSource.Factory {
        val upstream = upstreamDataSourceFactory(ctx)
        return try {
            cacheDataSourceFactory(ctx, streamCache(ctx), upstream)
        } catch (e: Exception) {
            android.util.Log.e("PlayerHolder", "YouTube stream cache initialization failed; using direct streaming", e)
            upstream
        }
    }

    @OptIn(UnstableApi::class)
    private fun cacheDataSourceFactory(
        ctx: Context,
        cache: SimpleCache,
        upstream: DataSource.Factory = upstreamDataSourceFactory(ctx),
    ): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    @OptIn(UnstableApi::class)
    @Synchronized
    private fun streamCache(ctx: Context): SimpleCache {
        cachedStreamCache?.let { return it }
        val app = ctx.applicationContext
        return SimpleCache(
            File(app.cacheDir, "youtube-stream-cache"),
            LeastRecentlyUsedCacheEvictor(STREAM_CACHE_BYTES),
            StandaloneDatabaseProvider(app),
        ).also { cachedStreamCache = it }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 1) remembers the position of the playing file (Settings -> "Resume where you left off");
     * 2) keeps [entries] equal to the player's list when something else (the car's screen, a controller) changed it.
     */
    private fun attachBookkeeping(p: ExoPlayer, app: Context) {
        val tick = object : Runnable {
            override fun run() {
                saveResume(p, app, false)
                if (p.isPlaying) main.postDelayed(this, 5_000L)
            }
        }
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                refreshVideoPlaying(player)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playing.value = isPlaying
                refreshVideoPlaying(p)
                runCatching { VibeWidget.refresh(app) }
                main.removeCallbacks(tick)
                if (isPlaying) main.postDelayed(tick, 5_000L) else saveResume(p, app, true)
            }
            override fun onPositionDiscontinuity(
                oldPosition: androidx.media3.common.Player.PositionInfo,
                newPosition: androidx.media3.common.Player.PositionInfo,
                reason: Int,
            ) {
                // a file that played to its end is finished: next time it starts from the beginning
                if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    oldPosition.mediaItem?.mediaId?.let { ResumeStore.forget(app, it) }
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_ENDED) {
                    p.currentMediaItem?.mediaId?.let { ResumeStore.forget(app, it) }
                }
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                main.post { syncEntries(p) }
            }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                main.post { runCatching { VibeWidget.refresh(app) } }
                loadAudioArtwork(mediaItem?.mediaId, app)
                if (reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) {
                    _entries.value.firstOrNull { it.uri == mediaItem?.mediaId }
                        ?.let { PlayLog.recordChannel(app, it.uploader) }
                }
            }
        })
    }

    private fun loadAudioArtwork(mediaId: String?, app: Context) {
        main.post {
            _artworkWatermarkVisible.value = false
            if (mediaId == null) return@post
            val item = _entries.value.firstOrNull { it.uri == mediaId } ?: return@post
            if (item.format != "MP3" || item.location == "radio") return@post
            artworkScope.launch {
                TrackArt.load(app, item)?.let { updateArtwork(item, it) }
                main.post {
                    if (player?.currentMediaItem?.mediaId == item.uri) {
                        _artworkWatermarkVisible.value = TrackArt.hasOriginalArtwork(item)
                    }
                }
            }
        }
    }

    private fun refreshVideoPlaying(p: androidx.media3.common.Player) {
        val current = _entries.value.getOrNull(p.currentMediaItemIndex)
        val isVideo = current?.format == "MP4" &&
            !p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
        _videoPlaying.value = p.isPlaying && isVideo
    }

    private fun saveResume(p: ExoPlayer, app: Context, force: Boolean) {
        if (!Prefs.resumePlayback(app)) return
        val id = p.currentMediaItem?.mediaId ?: return
        if (id.startsWith("http")) return          // streamed links have no stable position
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        ResumeStore.put(app, id, p.currentPosition, dur, force)
    }

    /** Rebuilds [entries] from the player's own list when they differ (e.g. a controller replaced the list). */
    private fun syncEntries(p: ExoPlayer) {
        val n = p.mediaItemCount
        val ids = (0 until n).map { p.getMediaItemAt(it).mediaId }
        if (ids == _entries.value.map { it.uri }) return
        if (n == 0) return                         // clear() / removal paths update the list themselves
        val known = (_entries.value + HistoryStore.items.value).associateBy { it.uri }
        _entries.value = (0 until n).map { i ->
            val m = p.getMediaItemAt(i)
            known[m.mediaId] ?: HistoryItem(
                name = m.mediaMetadata.title?.toString() ?: m.mediaId.substringAfterLast('/'),
                format = "MP3", quality = 0, sizeBytes = 0L, timeMillis = System.currentTimeMillis(),
                location = "", uri = m.mediaId, sourceUrl = "",
                artworkUrl = m.mediaMetadata.artworkUri?.toString(),
            )
        }
        refreshVideoPlaying(p)
    }

    fun peek(): ExoPlayer? = player

    fun updateArtwork(item: HistoryItem, bitmap: Bitmap) {
        val p = player ?: return
        if (android.os.Looper.myLooper() != p.applicationLooper) {
            main.post { updateArtwork(item, bitmap) }
            return
        }
        val index = _entries.value.indexOfFirst { it.uri == item.uri }
        if (index !in 0 until p.mediaItemCount) return
        val mediaItem = p.getMediaItemAt(index)
        if (item.location == "radio" && mediaItem.mediaMetadata.artworkUri != null) return

        val artwork = centeredNotificationArtwork(bitmap)
        val bytes = ByteArrayOutputStream().use { output ->
            if (!artwork.compress(Bitmap.CompressFormat.JPEG, 90, output)) return
            output.toByteArray()
        }
        val metadata = mediaItem.mediaMetadata.buildUpon()
            .setArtworkUri(null)
            .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()
        val isCurrent = index == p.currentMediaItemIndex
        val position = if (isCurrent) p.currentPosition else 0L
        p.replaceMediaItem(index, mediaItem.buildUpon().setMediaMetadata(metadata).build())
        if (isCurrent) p.seekTo(index, position)
    }

    private fun centeredNotificationArtwork(bitmap: Bitmap): Bitmap {
        val size = maxOf(512, minOf(TrackArt.MAX_ARTWORK_EDGE_PX, maxOf(bitmap.width, bitmap.height)))
        val scale = minOf(
            1f,
            size.toFloat() / bitmap.width,
            size.toFloat() / bitmap.height,
        )
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        val left = (size - width) / 2f
        val top = (size - height) / 2f
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { target ->
            Canvas(target).drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + width, top + height),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        }
    }

    private val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private var focusIgnored = false

    /**
     * A playlist started by an alarm, with the app in the background, can have its audio-focus request refused by Android;
     * the player then sits paused although its notification is showing. In that case playback goes ahead without waiting
     * for focus (like an alarm clock) and focus handling is switched back on as soon as playback stops.
     */
    @Synchronized
    fun ignoreAudioFocus() {
        val p = player ?: return
        if (focusIgnored) return
        focusIgnored = true
        p.setAudioAttributes(MEDIA_ATTRIBUTES, false)
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying && p.playWhenReady.not()) restoreAudioFocus()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_ENDED || state == androidx.media3.common.Player.STATE_IDLE) restoreAudioFocus()
            }
        })
    }

    @Synchronized
    fun restoreAudioFocus() {
        val p = player ?: return
        if (!focusIgnored) return
        focusIgnored = false
        p.setAudioAttributes(MEDIA_ATTRIBUTES, true)
    }

    private fun mediaItemOf(h: HistoryItem, ctx: Context): MediaItem {
        val metadata = MediaMetadata.Builder().setTitle(prettyName(h.name))
        h.uploader.takeIf { it.isNotBlank() }?.let(metadata::setArtist)
        val artwork = when {
            h.artworkUrl?.startsWith("http") == true -> h.artworkUrl
            h.location == "radio" -> "android.resource://${ctx.packageName}/${R.drawable.radio_fallback_artwork}"
            else -> null
        }
        artwork?.let { metadata.setArtworkUri(Uri.parse(it)) }
        return MediaItem.Builder()
            .setMediaId(h.uri)
            .setUri(h.uri)
            .setMediaMetadata(metadata.build())
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun mediaSourceOf(h: HistoryItem): MediaSource {
        val ctx = playerContext ?: throw IllegalStateException("The player context is not initialized.")
        val factory = if (h.location == "Online" && FeedLoader.isYouTubeSource(h.sourceUrl)) {
            cachedYoutubeMediaSourceFactory
        } else {
            mediaSourceFactory
        } ?: throw IllegalStateException("The media source factory is not initialized.")
        val urls = h.streamUrls.ifEmpty { listOf(h.uri) }
        val sources = urls.mapIndexed { index, url ->
            val item = mediaItemOf(h, ctx).buildUpon()
                .setUri(Uri.parse(url))
                .build()
            factory.createMediaSource(item)
        }
        return if (sources.size == 1) sources.single() else MergingMediaSource(*sources.toTypedArray())
    }

    private fun replacePlaylistSources(
        p: ExoPlayer,
        items: List<HistoryItem>,
        startIndex: Int,
        positionMs: Long,
        playWhenReady: Boolean,
    ) {
        _entries.value = items
        p.setMediaSources(items.map(::mediaSourceOf), startIndex, positionMs)
        p.prepare()
        p.playWhenReady = playWhenReady
        refreshVideoPlaying(p)
    }

    private fun ensureService(ctx: Context) {
        try {
            ctx.applicationContext.startService(Intent(ctx.applicationContext, PlaybackService::class.java))
        } catch (_: Exception) {
        }
    }

    /** Replace the Now playing list and start playing. */
    fun playNow(ctx: Context, items: List<HistoryItem>, startIndex: Int = 0) {
        if (items.isEmpty()) return
        val p = get(ctx)
        val start = startIndex.coerceIn(0, items.size - 1)
        // resume where this file was left (Settings -> Behavior)
        val resumeAt = if (Prefs.resumePlayback(ctx)) ResumeStore.get(ctx, items[start].uri) else 0L
        _entries.value = items
        p.setMediaSources(items.map(::mediaSourceOf), start, resumeAt)
        if (resumeAt > 0) {
            val s = resumeAt / 1000
            toast(ctx, L.t("Resuming from %d:%02d".format(s / 60, s % 60), "استئناف من %d:%02d".format(s / 60, s % 60)))
        }
        p.prepare()
        p.playWhenReady = true
        refreshVideoPlaying(p)
        PlayLog.add(ctx, listOf(items[start]))
        ensureService(ctx)
    }

    /** Append to the Now playing list (skips files that are already in it). Returns how many were added. */
    fun addToQueue(ctx: Context, items: List<HistoryItem>): Int {
        val p = get(ctx)
        val have = _entries.value.map { it.uri }.toSet()
        val fresh = items.filter { it.uri !in have }.distinctBy { it.uri }
        if (fresh.isEmpty()) return 0
        if (_entries.value.isEmpty()) {
            p.setMediaSources(fresh.map(::mediaSourceOf), 0, 0L)
            p.prepare()
            p.playWhenReady = false
        } else {
            p.addMediaSources(fresh.map(::mediaSourceOf))
        }
        _entries.value = _entries.value + fresh
        ensureService(ctx)
        return fresh.size
    }

    fun removeAt(ctx: Context, index: Int) {
        val list = _entries.value
        if (index !in list.indices) return
        get(ctx).removeMediaItem(index)
        _entries.value = list.toMutableList().also { it.removeAt(index) }
        if (_entries.value.isEmpty()) clear(ctx)
    }

    /** Takes a file out of Now playing (used when the file is deleted from the phone). Main thread only. */
    fun removeByUri(ctx: Context, uri: String) {
        val i = _entries.value.indexOfFirst { it.uri == uri }
        if (i >= 0) removeAt(ctx, i)
    }

    /** Swap the current item for another file (e.g. the MP3 of the same video), keeping the position. */
    fun swapCurrent(ctx: Context, newItem: HistoryItem) {
        val p = get(ctx)
        val idx = p.currentMediaItemIndex
        val list = _entries.value
        if (idx !in list.indices) return
        replacePlaylistSources(
            p,
            list.toMutableList().also { it[idx] = newItem },
            idx,
            p.currentPosition,
            p.playWhenReady,
        )
    }

    /** Re-resolves and replaces the current source while retaining its queue position and playback state. */
    fun changeVideoQuality(expectedItem: HistoryItem, updatedItem: HistoryItem): Boolean {
        val p = player ?: return false
        val index = p.currentMediaItemIndex
        val items = _entries.value
        if (index !in items.indices ||
            items[index].uri != expectedItem.uri ||
            items[index].sourceUrl != expectedItem.sourceUrl
        ) return false
        replacePlaylistSources(
            p,
            items.toMutableList().also { it[index] = updatedItem },
            index,
            p.currentPosition,
            p.playWhenReady,
        )
        return true
    }

    fun clear(ctx: Context) {
        PlaylistPlayer.cancel()
        player?.let {
            it.playWhenReady = false
            it.pause()
            it.stop()
            it.clearMediaItems()
        }
        _entries.value = emptyList()
        _playing.value = false
        _videoPlaying.value = false
        _artworkWatermarkVisible.value = false
        restoreAudioFocus()
        try {
            ctx.applicationContext.stopService(Intent(ctx.applicationContext, PlaybackService::class.java))
        } catch (_: Exception) {
        }
    }
}
