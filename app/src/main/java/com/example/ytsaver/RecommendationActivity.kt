package com.example.ytsaver

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RecommendationSearchChannel { MUSIC, VIDEO }

object RecommendationActivity {
    private const val SEARCH_KEY = "recommendation_searches"
    private const val RECOMMENDATIONS_KEY = "home_recommendations_cache"
    private const val RECOMMENDATIONS_VERSION = 10
    private const val FEEDBACK_KEY = "recommendation_feedback"
    private const val ACTIVITY_CLEARED_AT_KEY = "recommendation_activity_cleared_at"
    private const val MUSIC_SEARCH_PREFIX = "__vibevault_music_search__:"
    private const val VIDEO_SEARCH_PREFIX = "__vibevault_video_search__:"
    private const val LEGACY_MUSIC_SEARCH_SUFFIX = " official music video"
    private const val MAX_SEARCHES = 24
    private const val MAX_FEEDBACK_TOPICS = 16
    private const val MAX_DISMISSED_ITEMS = 200
    private data class StoredSearch(val query: String, val channel: RecommendationSearchChannel?)

    private fun encodeSearch(query: String, channel: RecommendationSearchChannel): String =
        (if (channel == RecommendationSearchChannel.MUSIC) MUSIC_SEARCH_PREFIX else VIDEO_SEARCH_PREFIX) + query

    private fun decodeSearch(value: String): StoredSearch = when {
        value.startsWith(MUSIC_SEARCH_PREFIX) ->
            StoredSearch(value.removePrefix(MUSIC_SEARCH_PREFIX), RecommendationSearchChannel.MUSIC)
        value.startsWith(VIDEO_SEARCH_PREFIX) ->
            StoredSearch(value.removePrefix(VIDEO_SEARCH_PREFIX), RecommendationSearchChannel.VIDEO)
        value.endsWith(LEGACY_MUSIC_SEARCH_SUFFIX, ignoreCase = true) ->
            StoredSearch(value.dropLast(LEGACY_MUSIC_SEARCH_SUFFIX.length), null)
        else -> StoredSearch(value, null)
    }

    fun nonMusicVideoQueries(countryCode: String = Locale.getDefault().country): List<String> {
        val region = countryCode.takeIf { it.matches(Regex("[A-Za-z]{2}")) }?.uppercase(Locale.ROOT) ?: "US"
        val countryArabic = Locale("", region).getDisplayCountry(Locale("ar")).ifBlank { region }
        return listOf(
            "بودكاست عربي حلقات كاملة حوارات وضيوف",
            "برامج حوارية محلية $countryArabic حلقات كاملة",
            "مقاطع يوتيوب قصيرة عربية رائجة كوميديا",
            "اسكتشات كوميدية عربية ومصرية رائجة",
            "مسلسلات عربية كوميدية جميع الحلقات في فيلم واحد",
            "مسلسلات عربية درامية كاملة جميع الحلقات في فيلم واحد",
            "أفلام وثائقية عربية عن التاريخ والمجتمع والثقافة",
            "أخبار عربية اليوم تقارير وتحليلات وبرامج إخبارية",
            "مسرحيات عربية ومصرية كاملة عروض مسرحية",
            "برامج عربية عن الثقافة والسفر والطبخ حلقات كاملة",
        )
    }

    fun activityMusicVideoQueries(topics: List<String>, limit: Int = 3): List<String> =
        topics.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinctBy(::normalize)
            .take(limit.coerceAtLeast(0))
            .map { "songs similar to $it official music videos" }
            .toList()

    fun activityVideoQueries(topics: List<String>): List<String> =
        topics.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinctBy(::normalize)
            .map { "فيديوهات عربية عن $it -music -songs -lyrics -remix -concert -karaoke -nasheed" }
            .toList()

    fun personalizedVideoQueries(topics: List<String>): List<String> =
        topics.map { "$it videos -music -songs -lyrics -remix -concert -karaoke -nasheed" }

    fun relatedVideoQueries(topics: List<String>, generalQueries: List<String>): List<String> =
        if (topics.isEmpty()) {
            generalQueries
        } else {
            topics.flatMap { topic ->
                listOf(
                    "documentaries and interviews about $topic -music -songs -lyrics -remix -concert -karaoke -nasheed",
                    "news analysis podcasts and programs about $topic -music -songs -lyrics -remix -concert -karaoke -nasheed",
                )
            }
        }

    fun musicTrackKey(item: FeedItem): String {
        val uploader = item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
        val artist = TrackArt.artistFromName(item.title) ?: uploader.ifBlank { item.title }
        val title = (TrackArt.titleFromName(item.title) ?: item.title)
            .replace(musicTitleQualifier, " ")
        return normalize("$artist $title").ifBlank { normalize(item.url) }
    }

    fun musicVideoRecommendations(candidates: List<FeedItem>, limit: Int = 20): List<FeedItem> {
        if (limit <= 0) return emptyList()
        return candidates.asSequence()
            .filter(::isMusicVideoRecommendation)
            .distinctBy { sourceId(it.url) }
            .distinctBy(::musicTrackKey)
            .take(limit)
            .map { it.copy(site = "YouTube", isAudio = false) }
            .toList()
    }

    fun isMusicVideoRecommendation(item: FeedItem): Boolean {
        val host = hostOf(item.url).removePrefix("www.")
        return !item.isAudio && (host == "youtube.com" || host == "youtu.be") && isMusicVideoCandidate(item)
    }

    fun hasDifferentTitle(item: FeedItem, searchedTitle: String?): Boolean =
        searchedTitle.isNullOrBlank() || normalize(item.title) != normalize(searchedTitle)

    fun nonMusicVideoRecommendations(candidates: List<FeedItem>, limit: Int = 20): List<FeedItem> {
        if (limit <= 0) return emptyList()
        return candidates.asSequence()
            .filter {
                val host = hostOf(it.url).removePrefix("www.")
                isNonMusicVideo(it) && (host == "youtube.com" || host == "youtu.be")
            }
            .distinctBy { sourceId(it.url) }
            .take(limit)
            .map { it.copy(site = "YouTube", isAudio = false) }
            .toList()
    }

    fun prependMusicRecommendations(existing: List<FeedItem>, additions: List<FeedItem>): List<FeedItem> {
        val prior = musicVideoRecommendations(existing, limit = Int.MAX_VALUE)
        val priorIds = prior.mapTo(mutableSetOf<String>()) { sourceId(it.url) }
        val priorTracks = prior.mapTo(mutableSetOf<String>(), ::musicTrackKey)
        val newItems = musicVideoRecommendations(additions, limit = Int.MAX_VALUE)
            .filterNot { sourceId(it.url) in priorIds || musicTrackKey(it) in priorTracks }
        return diversifyRecommendations(newItems, music = true) + diversifyRecommendations(prior, music = true)
    }

    fun prependVideoRecommendations(existing: List<FeedItem>, additions: List<FeedItem>): List<FeedItem> {
        val prior = nonMusicVideoRecommendations(existing, limit = Int.MAX_VALUE)
        val priorIds = prior.mapTo(mutableSetOf<String>()) { sourceId(it.url) }
        val newItems = nonMusicVideoRecommendations(additions, limit = Int.MAX_VALUE)
            .filterNot { sourceId(it.url) in priorIds }
        return diversifyRecommendations(newItems, music = false) + diversifyRecommendations(prior, music = false)
    }

    fun diversifyRecommendations(
        items: List<FeedItem>,
        music: Boolean,
        maxConsecutiveFromCreator: Int = 2,
    ): List<FeedItem> {
        if (items.size < 2 || maxConsecutiveFromCreator <= 0) return items
        val remaining = items.toMutableList()
        val ordered = mutableListOf<FeedItem>()
        var previousCreator = ""
        var consecutive = 0
        fun creator(item: FeedItem): String {
            val name = if (music) {
                TrackArt.artistFromName(item.title)
                    ?: item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
                        .ifBlank { item.title.substringBefore(" - ").substringBefore(" – ") }
            } else {
                item.uploader.ifBlank { item.title }
            }
            return normalize(name).ifBlank { sourceId(item.url) }
        }
        while (remaining.isNotEmpty()) {
            val nextIndex = remaining.indexOfFirst { item ->
                creator(item) != previousCreator || consecutive < maxConsecutiveFromCreator
            }.takeIf { it >= 0 } ?: 0
            val next = remaining.removeAt(nextIndex)
            val nextCreator = creator(next)
            consecutive = if (nextCreator == previousCreator) consecutive + 1 else 1
            previousCreator = nextCreator
            ordered += next
        }
        return ordered
    }

    fun mixRecommendationFreshness(
        recent: List<FeedItem>,
        evergreen: List<FeedItem>,
        limit: Int = 20,
        recentBeforeEvergreen: Int = 3,
    ): List<FeedItem> {
        if (limit <= 0) return emptyList()
        val recentItems = recent.distinctBy { sourceId(it.url) }
        val recentIds = recentItems.mapTo(mutableSetOf()) { sourceId(it.url) }
        val evergreenItems = evergreen.distinctBy { sourceId(it.url) }
            .filterNot { sourceId(it.url) in recentIds }
        if (evergreenItems.isEmpty()) return recentItems.take(limit)
        val stride = recentBeforeEvergreen.coerceAtLeast(1)
        val mixed = mutableListOf<FeedItem>()
        var recentIndex = 0
        var evergreenIndex = 0
        while (mixed.size < limit && (recentIndex < recentItems.size || evergreenIndex < evergreenItems.size)) {
            repeat(stride) {
                if (mixed.size < limit && recentIndex < recentItems.size) mixed += recentItems[recentIndex++]
            }
            if (mixed.size < limit && evergreenIndex < evergreenItems.size) mixed += evergreenItems[evergreenIndex++]
        }
        return mixed
    }

    private val musicTitleQualifier = Regex(
        """(?i)\b(?:official\s+(?:music\s+video|video(?:\s+clip)?|music\s+clip|clip|mv|audio)|music\s+video(?:\s+clip)?|video\s+clip|live\s+(?:concert|performance|show|at)\b.*|(?:full\s+)?concert(?:\s+film)?|full\s+show|lyrics?|lyric\s+video)\b.*$|(?:فيديو كليب رسمي|كليب رسمي|الفيديو الرسمي|فيديو موسيقي رسمي|الفيديو الموسيقي الرسمي|(?:حفلة|حفلات|حفل)(?: كاملة| غنائية| موسيقية| مباشرة)?|مباشر)\b.*""",
    )
    private val nonVideoMusicTitle = Regex(
        """(?i)\b(?:audio|lyrics?|lyric\s+video|cover(?:\s+version)?|reaction|fan[- ]made|concerts?|live|performances?|karaoke|nasheeds?|instrumentals?|remixes?)\b""",
    )
    private val arabicAudioOnlyMusicTerms = listOf(
        "كلمات", "فيديو كلمات", "صوت رسمي", "صوت فقط", "نسخة صوتية", "ريمكس", "حفلة", "حفلات", "حفل",
        "مباشر", "مهرجان", "نشيد", "اناشيد", "كواليس",
    )

    fun isMusicVideoCandidate(item: FeedItem): Boolean {
        val title = item.title.lowercase(Locale.ROOT)
        val normalized = normalizeArabic(title)
        return title.isNotBlank() && !item.isAudio && hasMusicEvidence(item) && !isNonMusicVideo(item) &&
            !nonVideoMusicTitle.containsMatchIn(title) &&
            arabicAudioOnlyMusicTerms.none { normalized.contains(it) }
    }

    private val musicRelatedTitle = Regex(
        """(?i)\b(?:music|musicians?|songs?|songwriters?|lyrics?|karaoke|concerts?|albums?|singles?|singers?|singing|soundtracks?|remixes?|mashups?|nasheeds?|nashids?|instrumentals?|music bands?|vevo|record labels?|composers?|orchestras?|discograph(?:y|ies)|vocalists?|rappers?|hip[- ]hop|official audio|music videos?|lyric videos?|visualizers?|live performance|cover songs?|song covers?|cover versions?|tracklists?|music channels?|acoustic versions?|guitar lessons?|piano lessons?|drum lessons?|violin lessons?|music festivals?|music charts?|studio sessions?|live sessions?|song covers?|playlist|playlists?)\b""",
    )
    private val nonMusicVideoEvidence = Regex(
        """(?i)\b(?:podcasts?|talk shows?|interviews?|debates?|news|reports?|documentaries?|films?|movies?|shorts?|trailers?|episodes?|series|tv shows?|television|programs?|courses?|lectures?|classes?|tutorials?|how[- ]to|guides?|reviews?|explainers?|press conferences?|football|soccer|basketball|league|leagues|clubs?|teams?|players?|championships?|tournaments?|matches?|sports?|analysis|commentary|highlights?|quran|recitations?|sermons?|khutbah|prayers?|tafsir|comedy|dramas?|plays?|theaters?|theatres?|sketches?|stand[- ]up|gaming|gameplay|walkthroughs?|speedruns?|travel|vlogs?|cooking|recipes?|history|science|technology|wildlife|nature|animals?|education|educational|experiments?|crafts?|diy|fitness|workouts?|documentary|politics|weather|traffic|automotive|cars?|vehicles?|real estate|architecture|gardening|business|finance|law|health|medicine|parenting|stories|storytelling|audiobooks?)\b""",
    )
    private val explicitMusicSearch = Regex(
        """(?i)\b(?:music|songs?|artists?|singers?|musicians?|bands?|albums?|tracks?|lyrics?|rappers?|discograph(?:y|ies)|music videos?|vevo|concerts?|soundtracks?|karaoke|remixes?|singing|composers?|orchestras?)\b""",
    )
    private val officialVideoTitle = Regex("""(?i)\bofficial videos?\b""")
    private val nonMusicOfficialVideoContext = Regex(
        """(?i)\b(?:podcasts?|documentaries?|films?|movies?|episodes?|series|shows?|programs?|courses?|lectures?|quran|recitations?|football|soccer|leagues?|clubs?|teams?|players?|championships?|tournaments?|matches?|sports?|analysis|commentary|news|interviews?|lessons?)\b""",
    )
    private val musicTopicChannel = Regex("""(?i)\s-\sTopic\b""")
    private val arabicMusicTerms = listOf(
        "موسيقى", "موسيقي", "اغنية", "اغاني", "نشيد", "اناشيد", "انشودة",
        "حفلة", "حفلات", "مطرب", "مطربة", "مغني", "مغنية", "غناء", "طرب", "البوم",
        "مهرجان", "مهرجانات", "كلمات الاغنية", "كلمات اغاني", "فيديو كليب", "كليب", "ريمكس",
        "موسيقى تصويرية", "اغاني كاملة", "اغنية كاملة", "توزيع موسيقي", "الحان", "مغني الراب",
    )
    private val arabicNonMusicVideoTerms = listOf(
        "بودكاست", "برنامج", "برامج", "مقابلة", "مقابلات", "حوار", "اخبار", "تقرير", "وثائقي",
        "فيلم", "افلام", "افلام قصيرة", "مسلسل", "مسلسلات", "حلقة", "حلقات", "حلقات كاملة",
        "دراما", "درامي", "درامية", "دورة", "تعليم", "محاضرة",
        "محاضرات", "درس", "شرح", "كرة القدم", "كرة السلة", "دوري", "بطولة", "مباراة",
        "رياضة", "تعليق", "تحليل", "تلاوة", "القران", "قرآن", "سورة", "خطبة", "كوميديا",
        "مسرحية", "مسرحيات", "مسرح", "العاب", "لعبة", "تاريخ", "علوم", "تكنولوجيا", "طبخ", "وصفة", "سفر",
        "مقطع", "مقاطع", "قصيرة",
        "رائج", "رائجة", "ترند", "اسكتش", "مضحك", "مضحكة",
        "طبيعة", "حياة برية", "مراجعة", "تجربة", "لياقة", "تمارين", "قصة", "قصص",
        "اقتصاد", "اقتصادي", "اقتصادية", "الدحيح",
    )
    private val arabicWeakNonMusicVideoTerms =
        setOf("مقطع", "مقاطع", "قصيرة", "رائج", "رائجة", "ترند", "مضحك", "مضحكة")
    private val arabicStrongNonMusicVideoTerms =
        arabicNonMusicVideoTerms.filterNot { it in arabicWeakNonMusicVideoTerms }
    private val arabicMusicSearchTerms = listOf(
        "موسيقى", "موسيقي", "اغنية", "اغاني", "نشيد", "اناشيد", "انشودة", "حفلة", "حفلات",
        "مطرب", "مطربة", "مغني", "مغنية", "فنان", "فنانة", "فنانين", "البوم", "كلمات الاغنية",
        "كلمات اغاني", "فيديو كليب", "كليب",
    )

    fun searches(ctx: Context): List<String> = runCatching {
        val values = JSONArray(Prefs.str(ctx.applicationContext, SEARCH_KEY) ?: "[]")
        (0 until values.length()).mapNotNull { values.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())

    fun recordSearch(ctx: Context, query: String) {
        val entry = decodeSearch(query)
        val value = entry.query.trim().take(160)
        if (value.isBlank() || parseLinks(value).isNotEmpty()) return
        val normalized = normalize(value)
        val stored = entry.channel?.let { encodeSearch(value, it) } ?: value
        val updated = listOf(stored) + searches(ctx)
            .filterNot { normalize(decodeSearch(it).query) == normalized }
        Prefs.putStr(ctx.applicationContext, SEARCH_KEY, JSONArray(updated.take(MAX_SEARCHES)).toString())
    }

    fun feedbackTopic(item: FeedItem, channel: RecommendationSearchChannel): String =
        (if (channel == RecommendationSearchChannel.MUSIC) {
            TrackArt.artistFromName(item.title)
                ?: item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
                    .ifBlank { TrackArt.titleFromName(item.title) }
        } else {
            item.uploader.substringBefore(" • ").trim().ifBlank { item.title }
        }).trim()

    @Synchronized
    fun recordMoreLikeThis(ctx: Context, item: FeedItem, channel: RecommendationSearchChannel) {
        val topic = feedbackTopic(item, channel).take(160)
        if (topic.isBlank()) return
        val data = readFeedback(ctx)
        val key = if (channel == RecommendationSearchChannel.MUSIC) "moreLikeMusic" else "moreLikeVideo"
        val current = readFeedbackArray(data, key)
        val normalized = normalize(topic)
        data.put(key, JSONArray((listOf(topic) + current.filterNot { normalize(it) == normalized }).take(MAX_FEEDBACK_TOPICS)))
        Prefs.putStr(ctx.applicationContext, FEEDBACK_KEY, data.toString())
    }

    @Synchronized
    fun moreLikeTopics(ctx: Context, channel: RecommendationSearchChannel): List<String> {
        val key = if (channel == RecommendationSearchChannel.MUSIC) "moreLikeMusic" else "moreLikeVideo"
        return readFeedbackArray(readFeedback(ctx), key)
    }

    @Synchronized
    fun recordNotInterested(ctx: Context, item: FeedItem, channel: RecommendationSearchChannel) {
        val data = readFeedback(ctx)
        val key = if (channel == RecommendationSearchChannel.MUSIC) "notInterestedMusic" else "notInterestedVideo"
        val source = sourceId(item.url)
        val updated = (listOf(source) + readFeedbackArray(data, key).filterNot { it == source }).take(MAX_DISMISSED_ITEMS)
        data.put(key, JSONArray(updated))
        Prefs.putStr(ctx.applicationContext, FEEDBACK_KEY, data.toString())
    }

    @Synchronized
    fun notInterestedKeys(ctx: Context, channel: RecommendationSearchChannel): Set<String> {
        val key = if (channel == RecommendationSearchChannel.MUSIC) "notInterestedMusic" else "notInterestedVideo"
        return readFeedbackArray(readFeedback(ctx), key).toSet()
    }

    fun recommendationActivitySince(ctx: Context): Long =
        Prefs.str(ctx.applicationContext, ACTIVITY_CLEARED_AT_KEY)?.toLongOrNull() ?: 0L

    @Synchronized
    fun clearRecommendationActivity(ctx: Context): Long {
        val clearedAt = System.currentTimeMillis()
        Prefs.putStr(ctx.applicationContext, SEARCH_KEY, null)
        Prefs.putStr(ctx.applicationContext, FEEDBACK_KEY, null)
        Prefs.putStr(ctx.applicationContext, ACTIVITY_CLEARED_AT_KEY, clearedAt.toString())
        Prefs.putStr(ctx.applicationContext, RECOMMENDATIONS_KEY, null)
        return clearedAt
    }

    private fun readFeedback(ctx: Context): JSONObject = runCatching {
        JSONObject(Prefs.str(ctx.applicationContext, FEEDBACK_KEY) ?: "{}")
    }.getOrDefault(JSONObject())

    private fun readFeedbackArray(data: JSONObject, key: String): List<String> =
        data.optJSONArray(key)?.let { values ->
            (0 until values.length()).mapNotNull { values.optString(it).takeIf(String::isNotBlank) }
        }.orEmpty()

    fun cachedRecommendations(ctx: Context): HomeRecommendations? {
        return runCatching {
            val raw = Prefs.str(ctx.applicationContext, RECOMMENDATIONS_KEY) ?: return@runCatching null
            val cached = JSONObject(raw)
            if (cached.optInt("version") != RECOMMENDATIONS_VERSION) return@runCatching null
            val music = musicVideoRecommendations(
                parseFeedItems(cached.optJSONArray("music")),
                limit = Int.MAX_VALUE,
            ).filterNot { sourceId(it.url) in notInterestedKeys(ctx, RecommendationSearchChannel.MUSIC) }
            val videos = nonMusicVideoRecommendations(
                parseFeedItems(cached.optJSONArray("videos")),
                limit = Int.MAX_VALUE,
            ).filterNot { sourceId(it.url) in notInterestedKeys(ctx, RecommendationSearchChannel.VIDEO) }
            if (music.isEmpty() && videos.isEmpty()) return@runCatching null
            HomeRecommendations(
                music = music,
                videos = videos,
                musicFailed = cached.optBoolean("musicFailed"),
                videosFailed = cached.optBoolean("videosFailed"),
                loading = false,
            )
        }.getOrNull()
    }

    fun saveRecommendations(ctx: Context, recommendations: HomeRecommendations) {
        val music = musicVideoRecommendations(recommendations.music, limit = Int.MAX_VALUE)
        val videos = nonMusicVideoRecommendations(recommendations.videos, limit = Int.MAX_VALUE)
        val cached = JSONObject()
            .put("version", RECOMMENDATIONS_VERSION)
            .put("music", JSONArray().apply { music.forEach { put(feedItemJson(it)) } })
            .put("videos", JSONArray().apply { videos.forEach { put(feedItemJson(it)) } })
            .put("musicFailed", recommendations.musicFailed)
            .put("videosFailed", recommendations.videosFailed)
        Prefs.putStr(ctx.applicationContext, RECOMMENDATIONS_KEY, cached.toString())
    }

    private fun parseFeedItems(values: JSONArray?): List<FeedItem> =
        values?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val url = item.optString("url").takeIf(String::isNotBlank) ?: return@mapNotNull null
                FeedItem(
                    url = url,
                    title = item.optString("title"),
                    uploader = item.optString("uploader"),
                    durationSec = item.optLong("durationSec"),
                    thumbUrl = item.optString("thumbUrl").takeIf(String::isNotBlank),
                    site = item.optString("site"),
                    isAudio = item.optBoolean("isAudio"),
                    category = item.optString("category"),
                    recommendationReason = item.optString("recommendationReason").takeIf(String::isNotBlank),
                )
            }
        }.orEmpty()

    private fun feedItemJson(item: FeedItem) = JSONObject()
        .put("url", item.url)
        .put("title", item.title)
        .put("uploader", item.uploader)
        .put("durationSec", item.durationSec)
        .put("thumbUrl", item.thumbUrl)
        .put("site", item.site)
        .put("isAudio", item.isAudio)
        .put("category", item.category)
        .put("recommendationReason", item.recommendationReason)

    fun isMusicRelatedText(value: String): Boolean {
        val metadata = value.lowercase(Locale.ROOT)
        if ("music.youtube.com" in metadata ||
            musicRelatedTitle.containsMatchIn(metadata) ||
            musicTopicChannel.containsMatchIn(metadata) ||
            (officialVideoTitle.containsMatchIn(metadata) &&
                !nonMusicOfficialVideoContext.containsMatchIn(metadata))
        ) return true
        val arabicMetadata = normalizeArabic(metadata)
        return arabicMusicTerms.any { arabicMetadata.contains(it) }
    }

    fun isNonMusicVideo(item: FeedItem): Boolean {
        if (item.isAudio) return false
        val metadata = "${item.title} ${item.uploader} ${item.url} ${item.category}"
        val normalized = normalizeArabic(metadata.lowercase(Locale.ROOT))
        if (nonMusicVideoEvidence.containsMatchIn(metadata) ||
            arabicStrongNonMusicVideoTerms.any { normalized.contains(it) }
        ) return true
        return !hasMusicEvidence(item)
    }

    private fun hasMusicEvidence(item: FeedItem): Boolean {
        val metadata = "${item.title} ${item.uploader} ${item.url} ${item.category}"
        val normalized = normalizeArabic(metadata.lowercase(Locale.ROOT))
        if ("music.youtube.com" in metadata.lowercase(Locale.ROOT) ||
            musicRelatedTitle.containsMatchIn(metadata) ||
            musicTopicChannel.containsMatchIn(item.uploader) ||
            arabicMusicTerms.any(normalized::contains)
        ) return true

        val artist = TrackArt.artistFromName(item.title) ?: return false
        val uploader = item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
        val trackTitle = TrackArt.titleFromName(item.title)
            .replace(musicTitleQualifier, " ")
            .replace("(", " ")
            .replace(")", " ")
            .replace("[", " ")
            .replace("]", " ")
            .replace("{", " ")
            .replace("}", " ")
            .trim()
        return uploader.isNotBlank() &&
            normalize(uploader) == normalize(artist) &&
            trackTitle.isNotBlank() &&
            officialVideoTitle.containsMatchIn(item.title) &&
            !nonMusicOfficialVideoContext.containsMatchIn(metadata)
    }

    fun classifySearch(
        query: String,
        results: List<FeedItem> = emptyList(),
    ): RecommendationSearchChannel {
        val normalizedQuery = normalizeArabic(query.lowercase(Locale.ROOT))
        if (nonMusicVideoEvidence.containsMatchIn(query) ||
            arabicStrongNonMusicVideoTerms.any(normalizedQuery::contains)
        ) return RecommendationSearchChannel.VIDEO
        if (isMusicSearchIntent(query)) return RecommendationSearchChannel.MUSIC
        if (arabicNonMusicVideoTerms.any(normalizedQuery::contains)) {
            return RecommendationSearchChannel.VIDEO
        }

        val queryKey = normalize(query)
        val artistMatch = queryKey.isNotBlank() && results.any { item ->
            val uploader = item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
            val matchesArtist = matchesArtistSearchName(query, uploader) ||
                matchesArtistSearchName(query, TrackArt.artistFromName(item.title).orEmpty())
            matchesArtist && hasMusicEvidence(item) && !isNonMusicVideo(item)
        }
        return if (artistMatch) {
            RecommendationSearchChannel.MUSIC
        } else {
            RecommendationSearchChannel.VIDEO
        }
    }

    fun searchedMusicTopics(query: String, results: List<FeedItem>, limit: Int = 3): List<String> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val normalizedQuery = normalizeArabic(query.lowercase(Locale.ROOT))
        if (nonMusicVideoEvidence.containsMatchIn(query) ||
            arabicStrongNonMusicVideoTerms.any(normalizedQuery::contains)
        ) return emptyList()

        return filterRelevantSearchResults(query, results.filter(::isSearchMusicCandidate))
            .asSequence()
            .map { item ->
                val artist = TrackArt.artistFromName(item.title)
                    ?: item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
                val title = TrackArt.titleFromName(item.title)
                    .replace(musicTitleQualifier, " ")
                    .trim()
                    .trimEnd('(', '[', '{', ':')
                    .trim()
                listOf(artist, title)
                    .filter(String::isNotBlank)
                    .distinctBy(::normalize)
                    .joinToString(" ")
            }
            .filter(String::isNotBlank)
            .distinctBy(::normalize)
            .take(limit)
            .toList()
    }

    private fun isSearchMusicCandidate(item: FeedItem): Boolean {
        if (!isMusicVideoCandidate(item)) return false
        val metadata = "${item.title} ${item.uploader} ${item.url}"
        val normalized = normalizeArabic(metadata.lowercase(Locale.ROOT))
        return musicRelatedTitle.containsMatchIn(metadata) ||
            musicTopicChannel.containsMatchIn(item.uploader) ||
            arabicMusicTerms.any(normalized::contains) ||
            (TrackArt.artistFromName(item.title) != null &&
                item.category.equals("Music", ignoreCase = true))
    }

    fun persistedSearchQuery(query: String, channel: RecommendationSearchChannel): String =
        encodeSearch(query.trim().take(160), channel)

    private fun isMusicSearchIntent(query: String): Boolean {
        val normalized = normalizeArabic(query.lowercase(Locale.ROOT))
        return "music.youtube.com" in query.lowercase(Locale.ROOT) ||
            musicTopicChannel.containsMatchIn(query) ||
            explicitMusicSearch.containsMatchIn(query) ||
            arabicMusicSearchTerms.any(normalized::contains)
    }

    fun recentUploadQueries(queries: List<String>, days: Int = 180, nowMillis: Long = System.currentTimeMillis()): List<String> {
        if (days <= 0) return queries
        val cutoffTime = nowMillis - days.toLong() * 24 * 60 * 60 * 1000
        val cutoff = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(cutoffTime))
        return queries.map { "$it after:$cutoff" }
    }

    fun musicVideoTopics(
        searches: List<String>,
        history: List<HistoryItem>,
        playedUris: List<String>,
        limit: Int = 10,
    ): List<String> {
        if (limit <= 0) return emptyList()
        val byUri = history.associateBy { it.uri }
        fun isMusicActivity(item: HistoryItem) =
            (item.format == "MP3" || item.format == "MP4") &&
                isMusicRelatedText("${item.name} ${item.uploader} ${item.sourceUrl}")

        fun trackTopic(item: HistoryItem): String {
            val name = item.name.substringAfterLast('/').substringBeforeLast('.').trim()
            val artist = item.uploader.substringBefore(" • ").removeSuffix(" - Topic").trim()
                .ifBlank { TrackArt.artistFromName(name).orEmpty() }
            val title = TrackArt.titleFromName(name).replace(musicTitleQualifier, " ").trim()
            return listOf(artist, title).filter(String::isNotBlank).distinctBy(::normalize).joinToString(" ")
        }

        val searchTopics = searches.asSequence()
            .map(::decodeSearch)
            .filter { entry ->
                entry.query.isNotBlank() &&
                    (entry.channel ?: classifySearch(entry.query)) == RecommendationSearchChannel.MUSIC
            }
            .map { it.query.replace(musicTitleQualifier, " ").trim() }
            .filter(String::isNotBlank)
            .toList()
        val playedTopics = playedUris.mapNotNull(byUri::get)
            .filter(::isMusicActivity)
            .map(::trackTopic)
        val savedTopics = history.asSequence()
            .filter(::isMusicActivity)
            .sortedByDescending { it.timeMillis }
            .map(::trackTopic)
            .toList()
        return (searchTopics + playedTopics + savedTopics)
            .filter(String::isNotBlank)
            .distinctBy(::normalize)
            .take(limit)
    }

    fun topics(
        searches: List<String>,
        history: List<HistoryItem>,
        playedUris: List<String>,
        audio: Boolean,
        limit: Int = 9,
    ): List<String> {
        val format = if (audio) "MP3" else "MP4"
        val byUri = history.associateBy { it.uri }
        fun isMusic(item: HistoryItem) =
            isMusicRelatedText("${item.name} ${item.uploader} ${item.sourceUrl}")

        fun topic(item: HistoryItem): String {
            if (!audio) return prettyName(item.name)
            val artist = TrackArt.artistFromName(item.name)
            val title = TrackArt.titleFromName(item.name)
            return listOfNotNull(artist, title).joinToString(" ").ifBlank { prettyName(item.name) }
        }

        val searchTopics = searches.map(::decodeSearch)
            .filter { entry ->
                entry.query.isNotBlank() &&
                    (audio || (entry.channel ?: classifySearch(entry.query)) != RecommendationSearchChannel.MUSIC)
            }
            .map { it.query.trim() }
        val playedTopics = playedUris.mapNotNull(byUri::get)
            .filter { !audio || it.format == format }
            .filter { audio || !isMusic(it) }
            .map(::topic)
        val savedTopics = history.asSequence()
            .filter { !audio || it.format == format }
            .filter { audio || !isMusic(it) }
            .sortedByDescending { it.timeMillis }
            .map(::topic)
            .toList()
        val groups = listOf(searchTopics, playedTopics, savedTopics)

        val results = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var index = 0
        while (groups.any { index < it.size } && results.size < limit) {
            groups.forEach { group ->
                group.getOrNull(index)?.let { value ->
                    if (value.isNotBlank() && seen.add(normalize(value))) results += value
                }
            }
            index++
        }
        return results.take(limit)
    }

    private fun matchesArtistSearchName(query: String, candidate: String): Boolean =
        query.split(Regex("""(?i)\s+(?:and|و)\s+|[&,،/]+"""))
            .any { matchesSearchName(it, candidate) }

    private fun matchesSearchName(query: String, candidate: String): Boolean {
        val queryWords = normalize(query).split(' ').filter(String::isNotBlank)
        val candidateWords = normalize(candidate).split(' ').filter(String::isNotBlank).toSet()
        return queryWords.isNotEmpty() && queryWords.all(candidateWords::contains)
    }

    private fun normalize(value: String) =
        normalizeArabic(value.lowercase(Locale.ROOT)).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
