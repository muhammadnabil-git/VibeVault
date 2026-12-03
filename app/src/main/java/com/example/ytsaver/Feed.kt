package com.example.ytsaver

import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException

/** One search result in the Search tab. */
data class FeedItem(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbUrl: String?,
    val thumb: Bitmap? = null,
    val site: String = "",          // the website this result comes from
    val isAudio: Boolean = false,   // music (SoundCloud…) rather than video
    val category: String = "",
    val recommendationReason: String? = null,
)

private val SEARCH_STOP_WORDS = setOf(
    "a", "an", "and", "are", "as", "at", "audio", "be", "by", "for", "from",
    "full", "hd", "in", "is", "live", "lyrics", "of", "official", "on", "or",
    "remix", "the", "to", "video", "with",
)

internal fun normalizeArabic(value: String): String = value
    .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
    .replace(Regex("[أإآ]"), "ا")
    .replace('ى', 'ي')

/** Drop results whose title/uploader does not match the meaningful words in the user's query. */
fun filterRelevantSearchResults(query: String, items: List<FeedItem>): List<FeedItem> {
    val words = normalizeArabic(query.lowercase(Locale.ROOT))
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .split(' ')
        .filter(String::isNotBlank)
    val keywords = words.distinct().filterNot(SEARCH_STOP_WORDS::contains).ifEmpty { words.distinct() }
    if (keywords.isEmpty()) return items
    val requiredMatches = if (keywords.size <= 2) 1 else (keywords.size + 1) / 2
    return items.filter { item ->
        val resultWords = normalizeArabic((item.title + " " + item.uploader).lowercase(Locale.ROOT))
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .split(' ')
            .filter(String::isNotBlank)
            .toSet()
        keywords.count { it in resultWords } >= requiredMatches
    }
}

/** Direct stream address(es), selected height, and selectable source video heights. */
data class StreamInfo(
    val urls: List<String>,
    val headers: Map<String, String>,
    val hasVideo: Boolean = false,
    val quality: Int? = null,
    val availableQualities: List<Int> = emptyList(),
)

internal data class VideoFormatMetadata(val height: Int?, val hasVideo: Boolean, val url: String)

internal fun availableVideoQualities(formats: List<VideoFormatMetadata>): List<Int> =
    formats.asSequence()
        .filter { it.hasVideo && it.url.startsWith("http") }
        .mapNotNull { it.height?.takeIf { height -> height > 0 } }
        .distinct()
        .sortedDescending()
        .toList()

internal fun playableVideoFormatSelector(qualityHeight: Int?): String =
    if (qualityHeight == null) {
        "b[height<=720][ext=mp4]/b[height<=720]/bv[height<=720][ext=mp4]+ba[ext=m4a]/bv[height<=720]+ba/b"
    } else {
        "bv*[height=$qualityHeight][ext=mp4]+ba[ext=m4a]/bv*[height=$qualityHeight]+ba/b[height=$qualityHeight][ext=mp4]/b[height=$qualityHeight]"
    }

data class FeedState(
    val query: String = "",
    val onlyYouTubeSearch: Boolean = false,
    val loading: Boolean = false,
    val items: List<FeedItem> = emptyList(),
    val message: String = "",
    val searched: Boolean = false,
    // results of every website, searched at the same time
    val siteResults: Map<String, List<FeedItem>> = emptyMap(),
    val siteState: Map<String, Int> = emptyMap(),     // 0 = searching, 1 = done, 2 = failed
    val siteFilter: String? = null,                   // null = all websites together
    val searchedQuery: String = "",                   // what the results on screen were searched for
    val siteLimit: Map<String, Int> = emptyMap(),     // how many results each website was asked for so far
    val siteMore: Map<String, Boolean> = emptyMap(),  // true = this website probably has more ("Show more")
    val loadingMore: Boolean = false,
    // inline preview of one result
    val previewUrl: String? = null,        // result that is being previewed
    val previewStream: StreamInfo? = null,     // direct stream address once resolved
    val previewLoading: Boolean = false,
    val previewFailed: Boolean = false,
)

data class HomeRecommendations(
    val music: List<FeedItem> = emptyList(),
    val videos: List<FeedItem> = emptyList(),
    val musicFailed: Boolean = false,
    val videosFailed: Boolean = false,
    val loading: Boolean = true,
)

/** A website the Search tab can search. [prefix] = searched by the download engine; otherwise by a web search limited to [webDomain]. */
class SiteSpec(val label: String, val prefix: String?, val webDomain: String?, val audio: Boolean)

const val LINK_SITE = "Link"

internal fun searchSitesForMode(
    onlyYouTube: Boolean,
    configuredSites: List<SiteSpec>,
    youtubeSite: SiteSpec,
): List<SiteSpec> = if (onlyYouTube) {
    listOf(youtubeSite)
} else {
    configuredSites.sortedBy { it.label != "YouTube" }
}

/** YouTube results lead the Search list; the remaining websites are interleaved to retain source variety. */
fun interleaveResults(results: Map<String, List<FeedItem>>): List<FeedItem> {
    val lists = SEARCH_SITES.filterNot { it.label == "YouTube" }.map { results[it.label].orEmpty() } +
        listOf(results[LINK_SITE].orEmpty())
    val out = results["YouTube"].orEmpty().toMutableList()
    var i = 0
    while (true) {
        var any = false
        for (l in lists) if (i < l.size) { out += l[i]; any = true }
        if (!any) break
        i++
    }
    return out.distinctBy { it.url }
}

fun interleaveRecommendationResults(
    results: List<List<FeedItem>>,
    limit: Int = 17,
    distinctKey: (FeedItem) -> String = { sourceId(it.url) },
): List<FeedItem> {
    val out = mutableListOf<FeedItem>()
    val seen = mutableSetOf<String>()
    var index = 0
    while (out.size < limit && results.any { index < it.size }) {
        results.forEach { list ->
            val item = list.getOrNull(index) ?: return@forEach
            val key = distinctKey(item).ifBlank { sourceId(item.url) }
            if (seen.add(key)) out += item
        }
        index++
    }
    return out.take(limit)
}

/** Keeps search-based recommendations first and uses regional picks only to fill remaining slots. */
fun prioritizePersonalizedRecommendations(
    personalized: List<FeedItem>,
    regional: List<FeedItem>,
    limit: Int = 22,
): List<FeedItem> {
    if (limit <= 0) return emptyList()
    val out = mutableListOf<FeedItem>()
    val seenIds = mutableSetOf<String>()
    val seenTitles = mutableSetOf<String>()
    for (item in personalized + regional) {
        val mediaType = if (item.isAudio) "audio" else "video"
        val title = item.title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (seenIds.add("$mediaType:${sourceId(item.url)}") &&
            (title.isBlank() || seenTitles.add("$mediaType:$title"))
        ) {
            out += item
            if (out.size == limit) break
        }
    }
    return out
}

/** Interleaves activity matches with related picks at a three-to-one target. */
fun interleavePersonalizedRecommendations(
    personalized: List<FeedItem>,
    related: List<FeedItem>,
    limit: Int = 22,
): List<FeedItem> {
    if (limit <= 0) return emptyList()
    val ordered = mutableListOf<FeedItem>()
    var personalizedIndex = 0
    var relatedIndex = 0
    val relatedLimit = if (personalized.isEmpty()) minOf(related.size, limit)
    else minOf(related.size, personalized.size / 3)
    while (personalizedIndex < personalized.size || relatedIndex < relatedLimit) {
        repeat(3) {
            personalized.getOrNull(personalizedIndex++)?.let(ordered::add)
        }
        if (relatedIndex < relatedLimit) ordered += related[relatedIndex++]
    }
    return prioritizePersonalizedRecommendations(ordered, emptyList(), limit)
}

/** Interleaves three activity matches, one topic-related pick, and one broad non-music pick. */
fun interleaveVideoRecommendationSources(
    activity: List<FeedItem>,
    related: List<FeedItem>,
    general: List<FeedItem>,
    limit: Int = 22,
): List<FeedItem> {
    if (limit <= 0) return emptyList()
    val ordered = mutableListOf<FeedItem>()
    var activityIndex = 0
    var relatedIndex = 0
    var generalIndex = 0
    while (
        activityIndex < activity.size ||
        relatedIndex < related.size ||
        generalIndex < general.size
    ) {
        repeat(3) {
            activity.getOrNull(activityIndex++)?.let(ordered::add)
        }
        related.getOrNull(relatedIndex++)?.let(ordered::add)
        general.getOrNull(generalIndex++)?.let(ordered::add)
    }
    return prioritizePersonalizedRecommendations(ordered, emptyList(), limit)
}

/** Randomly picks the 2nd, 4th, 6th, 8th and 10th result from channel searches. */
fun evenRankedRecommendations(
    results: List<List<FeedItem>>,
    limit: Int = 5,
    random: kotlin.random.Random = kotlin.random.Random.Default,
): List<FeedItem> {
    if (limit <= 0) return emptyList()
    return results.flatMap { items -> items.filterIndexed { index, _ -> index % 2 == 1 } }
        .distinctBy { sourceId(it.url) }
        .shuffled(random)
        .take(limit)
}

object FeedLoader {
    private const val WEB_UA =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val PLAYABLE_STREAM_CACHE_MS = 4 * 60 * 60_000L
    private const val PLAYABLE_STREAM_CACHE_PREF = "playable_stream_cache_v2"
    private const val PLAYABLE_STREAM_CACHE_LIMIT = 100

    private data class CachedPlayableStream(val savedAt: Long, val expiresAt: Long, val info: StreamInfo)

    // searches run in their own scope: a slow website is given up on without waiting for its blocking call to return
    private val searchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playbackPrefetchPermits = Semaphore(2)
    private val playbackPrefetchKeys = ConcurrentHashMap.newKeySet<String>()
    private val playbackPrefetchJobs = ConcurrentHashMap<String, Job>()
    private val playbackPrefetchProcessIds = ConcurrentHashMap<String, String>()
    private val playbackResolutions = ConcurrentHashMap<String, CompletableFuture<StreamInfo?>>()
    private val activePlayableProcesses = ConcurrentHashMap<String, String>()
    private val activePreviewProcesses = ConcurrentHashMap<String, String>()
    private val playableStreamLock = Any()
    private val playableStreamCache = object : LinkedHashMap<String, CachedPlayableStream>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, CachedPlayableStream>?) =
            size > PLAYABLE_STREAM_CACHE_LIMIT
    }
    @Volatile private var cacheContext: Context? = null

    fun isYouTubeSource(pageUrl: String): Boolean {
        val host = hostOf(pageUrl).removePrefix("www.")
        return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    }

    fun initialize(ctx: Context) {
        synchronized(playableStreamLock) {
            if (cacheContext != null) return
            val app = ctx.applicationContext
            cacheContext = app
            val raw = Prefs.str(app, PLAYABLE_STREAM_CACHE_PREF) ?: return
            try {
                val now = System.currentTimeMillis()
                val stored = JSONArray(raw)
                for (i in 0 until stored.length()) {
                    val entry = stored.optJSONObject(i) ?: continue
                    val key = entry.optString("key")
                    val savedAt = entry.optLong("savedAt")
                    val expiresAt = entry.optLong("expiresAt")
                    val urlsJson = entry.optJSONArray("urls") ?: continue
                    val urls = (0 until urlsJson.length()).mapNotNull { urlsJson.optString(it).takeIf(String::isNotBlank) }
                    if (key.isBlank() || savedAt <= 0L || savedAt > now || expiresAt <= now || urls.isEmpty()) continue
                    val headersJson = entry.optJSONObject("headers") ?: JSONObject()
                    val headers = headersJson.keys().asSequence().associateWith { headersJson.optString(it) }
                    val qualitiesJson = entry.optJSONArray("availableQualities")
                    val qualities = qualitiesJson?.let { values ->
                        (0 until values.length()).mapNotNull { values.optInt(it).takeIf { height -> height > 0 } }
                    }.orEmpty()
                    playableStreamCache[key] = CachedPlayableStream(
                        savedAt,
                        expiresAt,
                        StreamInfo(
                            urls = urls,
                            headers = headers,
                            hasVideo = entry.optBoolean("hasVideo"),
                            quality = entry.optInt("quality").takeIf { it > 0 },
                            availableQualities = qualities,
                        ),
                    )
                }
            } catch (e: Exception) {
                Log.w("FeedLoader", "Saved recommendation stream cache could not be read", e)
                Prefs.putStr(app, PLAYABLE_STREAM_CACHE_PREF, null)
            }
        }
    }

    private fun streamCacheExpiry(stream: StreamInfo, now: Long): Long {
        val signedExpiry = stream.urls.mapNotNull { url ->
            Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()?.times(1000L)
        }.minOrNull()
        val safeExpiry = signedExpiry?.minus(5 * 60_000L) ?: (now + PLAYABLE_STREAM_CACHE_MS)
        return minOf(now + PLAYABLE_STREAM_CACHE_MS, safeExpiry)
    }

    private fun persistPlayableStreamCacheLocked() {
        val ctx = cacheContext ?: return
        try {
            val stored = JSONArray()
            playableStreamCache.forEach { (key, cached) ->
                val headers = JSONObject()
                cached.info.headers.forEach { (name, value) -> headers.put(name, value) }
                stored.put(
                    JSONObject()
                        .put("key", key)
                        .put("savedAt", cached.savedAt)
                        .put("expiresAt", cached.expiresAt)
                        .put("urls", JSONArray(cached.info.urls))
                        .put("headers", headers)
                        .put("hasVideo", cached.info.hasVideo)
                        .put("quality", cached.info.quality ?: 0)
                        .put("availableQualities", JSONArray(cached.info.availableQualities)),
                )
            }
            Prefs.putStr(ctx, PLAYABLE_STREAM_CACHE_PREF, stored.toString())
        } catch (e: Exception) {
            Log.w("FeedLoader", "Recommendation stream cache could not be saved", e)
        }
    }

    private fun timeoutMs(spec: SiteSpec): Long = when {
        spec.prefix != null -> 35_000L          // the download engine (YouTube, SoundCloud)
        spec.label == "Dailymotion" || spec.label == "Mixcloud" || spec.label == "Internet Archive" -> 15_000L  // their own search APIs: fast
        else -> 25_000L                         // web search (Instagram, Facebook, Bandcamp and the websites the user added)
    }

    /**
     * One website's results, never waiting longer than that website's time limit.
     * Null = the website failed or timed out (the other websites are not affected).
     */
    suspend fun searchSiteTimed(spec: SiteSpec, query: String, limit: Int): List<FeedItem>? {
        val processId = if (spec.prefix != null) "feed-search-${UUID.randomUUID()}" else null
        val job = searchScope.async {
            try {
                searchSite(spec, query, limit, processId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        return try {
            withTimeoutOrNull(timeoutMs(spec)) { job.await() }
        } finally {
            if (!job.isCompleted) {
                job.cancel()
                processId?.let { YoutubeDL.getInstance().destroyProcessById(it) }
            }
        }
    }

    /** Blocking: one website's results for a video name. */
    fun searchSite(
        spec: SiteSpec,
        query: String,
        limit: Int = DEFAULT_SEARCH_LIMIT,
        processId: String? = null,
    ): List<FeedItem> = when {
        spec.prefix != null -> engineSearch(spec, query, limit, processId)
        spec.label == "Dailymotion" ->
            try { dailymotionSearch(query, limit) } catch (_: Exception) { webSearch(spec, query, limit) }
        spec.label == "Mixcloud" ->
            try { mixcloudSearch(query, limit) } catch (_: Exception) { webSearch(spec, query, limit) }
        spec.label == "Internet Archive" ->
            try { archiveSearch(query, limit) } catch (_: Exception) { webSearch(spec, query, limit) }
        else -> webSearch(spec, query, limit)
    }

    private fun httpText(url: String, timeoutMs: Int): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("User-Agent", WEB_UA)
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        return try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Dailymotion has a public search API: quick and reliable, with titles, channels, durations and pictures. */
    private fun dailymotionSearch(query: String, limit: Int): List<FeedItem> {
        val q = URLEncoder.encode(query, "UTF-8")
        val fields = URLEncoder.encode("id,title,url,duration,thumbnail_360_url,owner.screenname", "UTF-8")
        val text = httpText("https://api.dailymotion.com/videos?search=$q&fields=$fields&limit=${limit.coerceIn(1, 100)}&sort=relevance", 10_000)
        val list = JSONObject(text).optJSONArray("list") ?: return emptyList()
        val items = mutableListOf<FeedItem>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val url = o.optString("url").ifBlank { "https://www.dailymotion.com/video/" + o.optString("id") }
            if (o.optString("id").isBlank()) continue
            items += FeedItem(
                url = url,
                title = o.optString("title").ifBlank { url },
                uploader = o.optString("owner.screenname"),
                durationSec = o.optLong("duration"),
                thumbUrl = o.optString("thumbnail_360_url").ifBlank { null },
                site = "Dailymotion",
                isAudio = false,
            )
        }
        return items.distinctBy { it.url }
    }

    /** Mixcloud's public search API (DJ sets, radio shows, podcasts): no key needed. */
    private fun mixcloudSearch(query: String, limit: Int): List<FeedItem> {
        val q = URLEncoder.encode(query, "UTF-8")
        val text = httpText("https://api.mixcloud.com/search/?q=$q&type=cloudcast&limit=${limit.coerceIn(1, 50)}", 10_000)
        val list = JSONObject(text).optJSONArray("data") ?: return emptyList()
        val items = mutableListOf<FeedItem>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val path = o.optString("url")
            if (!path.startsWith("http")) continue
            items += FeedItem(
                url = path,
                title = o.optString("name").ifBlank { path },
                uploader = o.optJSONObject("user")?.optString("name").orEmpty(),
                durationSec = o.optLong("audio_length"),
                thumbUrl = o.optJSONObject("pictures")?.optString("medium")?.ifBlank { null },
                site = "Mixcloud",
                isAudio = true,
            )
        }
        return items.distinctBy { it.url }
    }

    /** The Internet Archive's public search API: free films, shows, concerts, radio and music. */
    private fun archiveSearch(query: String, limit: Int): List<FeedItem> {
        val clean = query.map { if (it.isLetterOrDigit() || it == ' ') it else ' ' }.joinToString("").trim()
        val q = URLEncoder.encode("($clean) AND mediatype:(movies OR audio)", "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$q&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=mediatype" +
            "&sort%5B%5D=downloads+desc&rows=${limit.coerceIn(1, 50)}&page=1&output=json"
        val docs = JSONObject(httpText(url, 10_000)).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val items = mutableListOf<FeedItem>()
        for (i in 0 until docs.length()) {
            val o = docs.optJSONObject(i) ?: continue
            val id = o.optString("identifier")
            if (id.isBlank()) continue
            val creator = o.opt("creator").let { if (it is JSONArray) it.optString(0) else (it as? String).orEmpty() }
            items += FeedItem(
                url = "https://archive.org/details/$id",
                title = (o.opt("title") as? String).orEmpty().ifBlank { id },
                uploader = creator,
                durationSec = 0L,
                thumbUrl = "https://archive.org/services/img/$id",
                site = "Internet Archive",
                isAudio = o.optString("mediatype") == "audio",
            )
        }
        return items.distinctBy { it.url }
    }

    private fun engineSearch(spec: SiteSpec, query: String, limit: Int, processId: String?): List<FeedItem> {
        val req = YoutubeDLRequest("${spec.prefix}$limit:$query").apply {
            addOption("--flat-playlist")
            addOption("--socket-timeout", "10")
            addOption(
                "--print",
                "%(id)s|||%(title)s|||%(channel,uploader)s|||%(duration)s|||%(webpage_url,url)s|||%(thumbnail)s|||%(categories)j",
            )
        }
        val out: String = YoutubeDL.getInstance().execute(req, processId, null).out ?: ""
        val items = mutableListOf<FeedItem>()
        for (line in out.lines()) {
            val parts = line.split("|||")
            if (parts.size < 7) continue
            val id = parts[0].trim()
            if (id.isEmpty() || id == "NA") continue
            val title = parts.subList(1, parts.size - 5).joinToString("|||")
            val uploader = parts[parts.size - 5].let { if (it == "NA") "" else it }
            val duration = parts[parts.size - 4].trim().toDoubleOrNull()?.toLong() ?: 0L
            var url = parts[parts.size - 3].trim()
            val thumb = parts[parts.size - 2].trim().let { if (it.startsWith("http")) it else null }
            val category = parts.last().trim().takeUnless { it.isBlank() || it == "NA" }.orEmpty()
            if (!url.startsWith("http")) {
                if (spec.label == "YouTube") url = "https://www.youtube.com/watch?v=$id" else continue
            }
            items += FeedItem(
                url = url,
                title = if (title == "NA") id else title,
                uploader = uploader,
                durationSec = duration,
                thumbUrl = if (spec.label == "YouTube") youtubeThumb(id) else thumb,
                site = spec.label,
                isAudio = spec.audio,
                category = category,
            )
        }
        return items.distinctBy { it.url }
    }

    // ---- sites without a search of their own: a web search limited to that site ----
    private fun htmlText(s: String): String = s.replace(Regex("<[^>]*>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun unwrapSearchLink(raw: String): String? {
        val u = raw.replace("&amp;", "&")
        val enc = Regex("[?&]uddg=([^&]+)").find(u)?.groupValues?.get(1)
        return when {
            enc != null -> URLDecoder.decode(enc, "UTF-8")
            u.startsWith("http") -> u
            u.startsWith("//") -> "https:$u"
            else -> null
        }
    }

    private fun isVideoPage(domain: String, url: String): Boolean {
        val u = url.lowercase()
        return when (domain) {
            "tiktok.com" -> u.contains("/video/")
            "instagram.com" -> u.contains("/reel/") || u.contains("/reels/") || u.contains("/p/") || u.contains("/tv/")
            "facebook.com" -> u.contains("/watch") || u.contains("/videos/") || u.contains("/reel/")
            "snapchat.com" -> u.contains("/spotlight/") || u.contains("/t/")
            "dailymotion.com" -> u.contains("/video/")
            "bandcamp.com" -> u.contains("/track/")
            "mixcloud.com" -> Regex("mixcloud\\.com/[^/?#]+/[^/?#]+/?").containsMatchIn(u) && !u.contains("/discover/") && !u.contains("/search/")
            "archive.org" -> u.contains("/details/")
            else -> true
        }
    }

    /** (address, title) pairs from DuckDuckGo's plain-HTML results. */
    private fun duckDuckGo(domain: String, query: String): List<Pair<String, String>> {
        val q = URLEncoder.encode("$query site:$domain", "UTF-8")
        val html = httpText("https://html.duckduckgo.com/html/?q=$q", 9_000)
        val anchor = Regex("<a[^>]+class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>")
        return anchor.findAll(html).mapNotNull { m ->
            val real = unwrapSearchLink(m.groupValues[1]) ?: return@mapNotNull null
            real to htmlText(m.groupValues[2])
        }.toList()
    }

    /** Bing wraps result links in a redirect; the real address is base64 inside the "u" parameter. */
    private fun unwrapBing(raw: String): String? {
        val u = raw.replace("&amp;", "&")
        if (!u.contains("bing.com/ck/")) return if (u.startsWith("http")) u else null
        val enc = Regex("[?&]u=([^&]+)").find(u)?.groupValues?.get(1) ?: return null
        if (!enc.startsWith("a1")) return null
        return try {
            String(Base64.decode(enc.substring(2), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun bing(domain: String, query: String): List<Pair<String, String>> {
        val q = URLEncoder.encode("$query site:$domain", "UTF-8")
        val html = httpText("https://www.bing.com/search?q=$q&setlang=en&count=50", 9_000)
        val anchor = Regex("<li class=\"b_algo\"[\\s\\S]*?<h2[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>")
        return anchor.findAll(html).mapNotNull { m ->
            val real = unwrapBing(m.groupValues[1]) ?: return@mapNotNull null
            real to htmlText(m.groupValues[2])
        }.toList()
    }

    /** Mojeek: an independent search engine that doesn't block phones; result links are plain. */
    private fun mojeek(domain: String, query: String): List<Pair<String, String>> {
        val q = URLEncoder.encode("$query site:$domain", "UTF-8")
        val html = httpText("https://www.mojeek.com/search?q=$q", 9_000)
        val tag = Regex("<a\\s+([^>]*)>([\\s\\S]*?)</a>")
        return tag.findAll(html).mapNotNull { m ->
            val attrs = m.groupValues[1]
            if (!attrs.contains("class=\"title\"")) return@mapNotNull null
            val href = Regex("href=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1)?.replace("&amp;", "&") ?: return@mapNotNull null
            if (!href.startsWith("http")) return@mapNotNull null
            href to htmlText(m.groupValues[2])
        }.toList()
    }

    /**
     * Instagram and Facebook have no public search of their own, so their videos are looked up through
     * two web search engines (the second only when the first one doesn't give enough). It is slower and
     * less complete than a real search: sometimes few or no results come back.
     */
    private fun webSearch(spec: SiteSpec, query: String, limit: Int): List<FeedItem> {
        val domain = spec.webDomain ?: return emptyList()
        // a result counts only when its host is the site itself or one of its sub-domains
        val found = LinkedHashMap<String, FeedItem>()
        fun add(r: Pair<String, String>) {
            val (url, title) = r
            val h = hostOf(url).removePrefix("www.")
            if (!(h == domain || h.endsWith(".$domain")) || found.containsKey(url)) return
            found[url] = FeedItem(url, title.ifBlank { url }, "", 0L, null, null, spec.label, spec.audio)
        }
        var tried = 0
        var failed = 0
        tried++
        try { duckDuckGo(domain, query).forEach(::add) } catch (_: Exception) { failed++ }
        if (found.values.count { isVideoPage(domain, it.url) } < limit) {
            tried++
            try { bing(domain, query).forEach(::add) } catch (_: Exception) { failed++ }
        }
        if (failed == tried && found.isEmpty()) throw IOException("no search engine answered")
        val all = found.values.toList()
        val videos = all.filter { isVideoPage(domain, it.url) }
        return (if (videos.isNotEmpty()) videos else all).take(limit)
    }

    /**
     * Blocking: every (address, title) pair the two web search engines return for [query] limited to [domain].
     * Unlike [webSearch] nothing is cut to a limit first, so the caller can pick the song pages out of all of them.
     * Throws only when neither engine could be reached.
     */
    fun siteLinks(domain: String, query: String): List<Pair<String, String>> {
        val out = LinkedHashMap<String, String>()
        var failed = 0
        try { duckDuckGo(domain, query).forEach { (u, t) -> out.putIfAbsent(u, t) } } catch (_: Exception) { failed++ }
        try { bing(domain, query).forEach { (u, t) -> out.putIfAbsent(u, t) } } catch (_: Exception) { failed++ }
        try { mojeek(domain, query).forEach { (u, t) -> out.putIfAbsent(u, t) } } catch (_: Exception) { failed++ }
        if (failed == 3 && out.isEmpty()) throw IOException("no search engine answered")
        return out.map { it.key to it.value }.filter {
            val h = hostOf(it.first).removePrefix("www.")
            h == domain || h.endsWith(".$domain")
        }
    }

    /**
     * Blocking: ONE address that the main player can stream (picture and sound together, or the sound alone for music).
     * Used to play playlist links without downloading them.
     */
    fun playableStream(
        pageUrl: String,
        audio: Boolean,
        qualityHeight: Int? = null,
        processId: String? = null,
    ): StreamInfo? {
        require(qualityHeight == null || qualityHeight > 0) { "Video quality must be a positive height." }
        val key = playableStreamKey(pageUrl, audio, qualityHeight)
        cachedPlayableStream(key)?.let { return it }
        val mine = CompletableFuture<StreamInfo?>()
        val active = playbackResolutions.putIfAbsent(key, mine)
        if (active != null) {
            return try {
                active.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }

        val resolverProcessId = processId ?: "vv-playback-${UUID.randomUUID()}"
        activePlayableProcesses[key] = resolverProcessId
        try {
            val stream = resolvePlayableStream(pageUrl, audio, qualityHeight, resolverProcessId)
            if (stream != null) synchronized(playableStreamLock) {
                val now = System.currentTimeMillis()
                val expiresAt = streamCacheExpiry(stream, now)
                if (expiresAt > now) {
                    playableStreamCache[key] = CachedPlayableStream(now, expiresAt, stream)
                    persistPlayableStreamCacheLocked()
                }
            }
            mine.complete(stream)
            return stream
        } catch (e: Exception) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            playbackResolutions.remove(key, mine)
            activePlayableProcesses.remove(key, resolverProcessId)
        }
    }

    /** Resolve likely-to-be-played recommendations ahead of the tap, without blocking the Home screen. */
    fun prefetchPlayableStream(pageUrl: String, audio: Boolean, qualityHeight: Int? = null) {
        val key = playableStreamKey(pageUrl, audio, qualityHeight)
        val prefetchKey = "play:$key"
        if (!playbackPrefetchKeys.add(prefetchKey)) return
        schedulePlaybackPrefetch(prefetchKey, waitForPermit = qualityHeight == null) { processId ->
            val stream = cachedPlayableStream(key)
                ?: playableStream(pageUrl, audio, qualityHeight = qualityHeight, processId = processId)
            if (qualityHeight == null) stream?.let { cacheYouTubeSegments(pageUrl, it) }
        }
    }

    fun hasCachedPlayableStream(pageUrl: String, audio: Boolean): Boolean =
        cachedPlayableStream(playableStreamKey(pageUrl, audio, null)) != null

    fun prioritizePlayableStream(pageUrl: String, audio: Boolean) {
        PlayerHolder.prioritizeYouTubePlayback(pageUrl)
        cancelCompetingPlaybackWork(
            keepPrefetchKey = "play:${playableStreamKey(pageUrl, audio, null)}",
            keepPlayableKey = playableStreamKey(pageUrl, audio, null),
        )
    }

    fun prioritizePreviewStream(pageUrl: String) {
        PlayerHolder.prioritizeYouTubePlayback(pageUrl)
        cancelCompetingPlaybackWork(
            keepPrefetchKey = "preview:$pageUrl",
            keepPreviewUrl = pageUrl,
        )
    }

    fun cancelPreviewStream(pageUrl: String) {
        cancelPlaybackPrefetch("preview:$pageUrl")
        PlayerHolder.cancelYouTubeSegmentPrefetch(pageUrl)
        activePreviewProcesses[pageUrl]?.let(::stopPlaybackProcess)
    }

    private fun cancelCompetingPlaybackWork(
        keepPrefetchKey: String,
        keepPlayableKey: String? = null,
        keepPreviewUrl: String? = null,
    ) {
        playbackPrefetchJobs.keys.toList()
            .filterNot { it == keepPrefetchKey }
            .forEach(::cancelPlaybackPrefetch)
        activePlayableProcesses.entries.toList()
            .filterNot { it.key == keepPlayableKey }
            .forEach { stopPlaybackProcess(it.value) }
        activePreviewProcesses.entries.toList()
            .filterNot { it.key == keepPreviewUrl }
            .forEach { stopPlaybackProcess(it.value) }
    }

    private fun schedulePlaybackPrefetch(
        key: String,
        waitForPermit: Boolean,
        resolve: (String) -> Unit,
    ) {
        val processId = "vv-prefetch-${UUID.randomUUID()}"
        val job = playbackScope.launch(start = CoroutineStart.LAZY) {
            var acquired = false
            try {
                if (waitForPermit) {
                    playbackPrefetchPermits.acquire()
                    acquired = true
                } else {
                    acquired = playbackPrefetchPermits.tryAcquire()
                }
                if (acquired) resolve(processId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FeedLoader", "YouTube playback prefetch failed", e)
            } finally {
                if (acquired) playbackPrefetchPermits.release()
                playbackPrefetchJobs.remove(key)
                playbackPrefetchProcessIds.remove(key)
                playbackPrefetchKeys.remove(key)
            }
        }
        playbackPrefetchJobs[key] = job
        playbackPrefetchProcessIds[key] = processId
        job.start()
    }

    private fun cancelPlaybackPrefetch(key: String) {
        playbackPrefetchJobs.remove(key)?.cancel()
        playbackPrefetchProcessIds.remove(key)?.let(::stopPlaybackProcess)
    }

    private fun stopPlaybackProcess(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (e: Exception) {
            Log.w("FeedLoader", "Could not stop competing YouTube prefetch", e)
        }
    }

    private fun cacheYouTubeSegments(pageUrl: String, stream: StreamInfo) {
        val context = cacheContext ?: return
        PlayerHolder.prefetchYouTubeSegments(context, pageUrl, stream)
    }

    private fun cachedPlayableStream(key: String): StreamInfo? = synchronized(playableStreamLock) {
        val cached = playableStreamCache[key] ?: return@synchronized null
        if (cached.expiresAt <= System.currentTimeMillis()) {
            playableStreamCache.remove(key)
            persistPlayableStreamCacheLocked()
            null
        } else {
            cached.info
        }
    }

    private fun playableStreamKey(pageUrl: String, audio: Boolean, qualityHeight: Int?): String =
        when {
            audio -> "audio:$pageUrl"
            qualityHeight == null -> "video:$pageUrl"
            else -> "video:$qualityHeight:$pageUrl"
        }

    private fun resolvePlayableStream(
        pageUrl: String,
        audio: Boolean,
        qualityHeight: Int?,
        processId: String,
    ): StreamInfo? {
        val formatSelector = if (audio) "ba[ext=m4a]/ba" else playableVideoFormatSelector(qualityHeight)
        val req = YoutubeDLRequest(pageUrl).apply {
            addOption("--no-playlist")
            addOption("--socket-timeout", "10")
            addOption("--retries", "2")
            addOption("--extractor-retries", "2")
            addOption("--fragment-retries", "2")
            addOption("--no-check-formats")
            addOption("--no-warnings")
            addOption("-f", formatSelector)
            addOption("-j")
        }
        val out: String = YoutubeDL.getInstance().execute(req, processId, null).out ?: ""
        val line = out.lines().firstOrNull { it.trimStart().startsWith("{") } ?: return null
        val o = JSONObject(line)
        val requestedFormats = o.optJSONArray("requested_formats")
        val selectedFormats = if (requestedFormats != null && requestedFormats.length() > 0) {
            (0 until requestedFormats.length()).mapNotNull(requestedFormats::optJSONObject)
                .sortedBy { it.optString("vcodec") == "none" }
        } else {
            listOf(o)
        }
        val urls = selectedFormats.mapNotNull { it.optString("url").takeIf { url -> url.startsWith("http") } }.distinct()
        if (urls.isEmpty()) return null
        val headers = mutableMapOf<String, String>()
        selectedFormats.forEach { format ->
            val formatHeaders = format.optJSONObject("http_headers") ?: o.optJSONObject("http_headers")
            formatHeaders?.keys()?.forEach { key ->
                if (key !in headers) headers[key] = formatHeaders.optString(key)
            }
        }
        val selectedHeight = selectedFormats.mapNotNull { it.optInt("height").takeIf { height -> height > 0 } }
            .maxOrNull() ?: o.optInt("height").takeIf { it > 0 }
        return StreamInfo(
            urls = urls,
            headers = headers,
            hasVideo = selectedFormats.any { it.optString("vcodec") != "none" } && !audio,
            quality = selectedHeight,
            availableQualities = if (audio) emptyList() else {
                val formats = o.optJSONArray("formats")
                val metadata = formats?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { format ->
                            VideoFormatMetadata(
                                height = format.optInt("height").takeIf { it > 0 },
                                hasVideo = format.optString("vcodec") != "none",
                                url = format.optString("url"),
                            )
                        }
                    }
                }.orEmpty()
                availableVideoQualities(metadata)
            },
        )
    }

    /** Blocking: run on a background thread. A link shows that video (or playlist); any other text searches YouTube. */
    fun search(query: String): List<FeedItem> {
        val link = parseLinks(query).firstOrNull()
        return if (link != null) fromLink(link) else fromName(query)
    }

    /**
     * Blocking: where to stream a small copy of the video from, for the in-card preview. Nothing is downloaded.
     * YouTube serves picture and sound as two separate streams, so up to two addresses come back
     * (picture first, sound second) and the player plays them together.
     */
    private val streamCache = object : LinkedHashMap<String, Pair<Long, StreamInfo>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, StreamInfo>>?) = size > 30
    }
    private val streamResolutions = ConcurrentHashMap<String, CompletableFuture<StreamInfo?>>()
    fun streamInfo(pageUrl: String, processId: String? = null): StreamInfo? {
        cachedStreamInfo(pageUrl)?.let { return it }
        val mine = CompletableFuture<StreamInfo?>()
        val active = streamResolutions.putIfAbsent(pageUrl, mine)
        if (active != null) {
            return try {
                active.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }

        val resolverProcessId = processId ?: "vv-preview-${UUID.randomUUID()}"
        activePreviewProcesses[pageUrl] = resolverProcessId
        try {
            val stream = streamInfoUncached(pageUrl, resolverProcessId)
            if (stream != null) synchronized(streamCache) {
                streamCache[pageUrl] = System.currentTimeMillis() to stream
            }
            mine.complete(stream)
            return stream
        } catch (e: Exception) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            streamResolutions.remove(pageUrl, mine)
            activePreviewProcesses.remove(pageUrl, resolverProcessId)
        }
    }

    private fun cachedStreamInfo(pageUrl: String): StreamInfo? = synchronized(streamCache) {
        val cached = streamCache[pageUrl] ?: return@synchronized null
        if (System.currentTimeMillis() - cached.first >= 20 * 60_000L) {
            streamCache.remove(pageUrl)
            null
        } else {
            cached.second
        }
    }

    /** Resolve the first YouTube previews in the background so a tap can start playback sooner. */
    fun prefetchPreviewStream(pageUrl: String) {
        val key = "preview:$pageUrl"
        if (!playbackPrefetchKeys.add(key)) return
        schedulePlaybackPrefetch(key, waitForPermit = true) { processId ->
            val stream = cachedStreamInfo(pageUrl) ?: streamInfo(pageUrl, processId)
            stream?.let { cacheYouTubeSegments(pageUrl, it) }
        }
    }

    private fun streamInfoUncached(pageUrl: String, processId: String): StreamInfo? {
        val req = YoutubeDLRequest(pageUrl).apply {
            addOption("--no-playlist")
            addOption("--socket-timeout", "10")
            addOption("--no-warnings")
            addOption("--no-check-formats")
            addOption(
                "-f",
                "b[height<=480]/bv*[height<=480][ext=mp4]+ba[ext=m4a]/bv*[height<=480]+ba/b/bv*+ba",
            )
            addOption("-j")
        }
        val out: String = YoutubeDL.getInstance().execute(req, processId, null).out ?: ""
        val line = out.lines().firstOrNull { it.trimStart().startsWith("{") } ?: return null
        val o = JSONObject(line)
        val parts = mutableListOf<JSONObject>()
        val rf = o.optJSONArray("requested_formats")
        if (rf != null && rf.length() > 0) for (i in 0 until rf.length()) parts += rf.getJSONObject(i) else parts += o
        val urls = parts.map { it.optString("url") }.filter { it.startsWith("http") }
        if (urls.isEmpty()) return null
        val h = parts.first().optJSONObject("http_headers") ?: o.optJSONObject("http_headers")
        val headers = mutableMapOf<String, String>()
        h?.keys()?.forEach { k -> headers[k] = h.optString(k) }
        val hasVideo = parts.any { it.optString("vcodec").takeIf(String::isNotBlank)?.let { codec -> codec != "none" } == true }
        return StreamInfo(urls.take(2), headers, hasVideo)
    }

    private fun youtubeThumb(id: String) = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    private fun fromName(query: String): List<FeedItem> {
        val req = YoutubeDLRequest("ytsearch$DEFAULT_SEARCH_LIMIT:$query").apply {
            addOption("--flat-playlist")
            addOption("--socket-timeout", "15")
            addOption("--print", "%(id)s|||%(title)s|||%(channel)s|||%(duration)s")
        }
        val out: String = YoutubeDL.getInstance().execute(req, null, null).out ?: ""
        val items = mutableListOf<FeedItem>()
        for (line in out.lines()) {
            val parts = line.split("|||")
            if (parts.size < 4) continue
            val id = parts[0].trim()
            if (id.isEmpty() || id == "NA") continue
            val title = parts.subList(1, parts.size - 2).joinToString("|||")
            val channel = parts[parts.size - 2].let { if (it == "NA") "" else it }
            val duration = parts.last().trim().toDoubleOrNull()?.toLong() ?: 0L
            items += FeedItem(
                url = "https://www.youtube.com/watch?v=$id",
                title = if (title == "NA") id else title,
                uploader = channel,
                durationSec = duration,
                thumbUrl = youtubeThumb(id),
            )
        }
        return items.distinctBy { it.url }
    }

    private fun fromLink(link: String): List<FeedItem> {
        if (playlistKind(link) == 1) {
            val pl = PlaylistLoader.load(playlistUrl(link))
            return pl.entries.distinctBy { it.url }.map { e ->
                val id = sourceId(e.url)
                val yt = e.url.contains("youtube.com") || e.url.contains("youtu.be")
                FeedItem(e.url, e.title.ifBlank { e.url }, pl.title, 0L, if (yt) youtubeThumb(id) else null)
            }
        }
        val p = PreviewLoader.load(link)
        return listOf(FeedItem(link, p.title, p.uploader, p.durationSec, p.thumbUrl, p.thumb))
    }
}
