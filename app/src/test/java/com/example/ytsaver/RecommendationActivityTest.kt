package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationActivityTest {
    @Test
    fun arabicVideoQueriesCoverRequestedNonMusicFormats() {
        val queries = RecommendationActivity.nonMusicVideoQueries("EG")

        assertEquals(10, queries.size)
        assertTrue(queries.all { Regex("[\\u0600-\\u06FF]").containsMatchIn(it) })
        assertTrue(queries.any { it.contains("بودكاست عربي") })
        assertTrue(queries.any { it.contains("برامج حوارية محلية مصر") })
        assertTrue(queries.any { it.contains("مقاطع يوتيوب قصيرة عربية") })
        assertTrue(queries.any { it.contains("مسلسلات عربية كوميدية") })
        assertTrue(queries.any { it.contains("مسلسلات عربية درامية") })
        assertTrue(queries.any { it.contains("أفلام وثائقية عربية") })
        assertTrue(queries.any { it.contains("أخبار عربية") })
        assertTrue(queries.any { it.contains("مسرحيات عربية") })
    }

    @Test
    fun recommendedVideosExcludeMusicRelatedItemsButKeepOtherMedia() {
        assertFalse(RecommendationActivity.isNonMusicVideo(videoCandidate("music", "Artist Official Music Video")))
        assertFalse(RecommendationActivity.isNonMusicVideo(videoCandidate("nasheed", "نشيد إسلامي")))
        assertFalse(
            RecommendationActivity.isNonMusicVideo(videoCandidate("audio", "Podcast").copy(isAudio = true)),
        )
        assertFalse(RecommendationActivity.isNonMusicVideo(videoCandidate("official", "Adele - Skyfall Official Music Video")))
        assertFalse(
            RecommendationActivity.isNonMusicVideo(
                videoCandidate("plain-song", "Adele - Skyfall", uploader = "Adele", category = "Music"),
            ),
        )
        assertFalse(RecommendationActivity.isNonMusicVideo(videoCandidate("topic-channel", "Adele - Skyfall", uploader = "Adele - Topic")))
        assertFalse(
            videoCandidate("music-host", "Adele - Skyfall")
                .copy(url = "https://music.youtube.com/watch?v=abcdefghijk")
                .let(RecommendationActivity::isNonMusicVideo),
        )
        assertFalse(RecommendationActivity.isNonMusicVideo(videoCandidate("music-category", "Untitled video", category = "Music")))
        assertTrue(RecommendationActivity.isNonMusicVideo(videoCandidate("football", "Official video of the local football league")))
        assertTrue(RecommendationActivity.isNonMusicVideo(videoCandidate("sports-category", "League analysis", category = "Sports")))
        assertTrue(RecommendationActivity.isNonMusicVideo(videoCandidate("series", "Band of Brothers episode")))
        assertTrue(
            RecommendationActivity.isNonMusicVideo(
                videoCandidate("arabic-sports", "تحليل عربي لدوري أبطال أوروبا والبطولات العالمية"),
            ),
        )

        listOf(
            videoCandidate("podcast", "Trending podcast episode"),
            videoCandidate("short", "Popular comedy short"),
            videoCandidate("arabic-trending-short", "مقطع كوميدي قصير رائج"),
            videoCandidate("arabic-drama", "مسلسل دراما مصرية الحلقة كاملة"),
            videoCandidate("arabic-short-film", "فيلم قصير كوميدي مصري"),
            videoCandidate("arabic-play", "مسرحية مصرية كاملة"),
            videoCandidate("quran", "Beautiful Quran recitation"),
            videoCandidate("film", "Full documentary film"),
            videoCandidate("course", "Educational course"),
        ).forEach { assertTrue(RecommendationActivity.isNonMusicVideo(it)) }
    }

    @Test
    fun searchesAreRoutedByIntentBeforeUsingResultEvidence() {
        val musicResult = videoCandidate("music-result", "Adele - Hello (Official Music Video)", "Adele")
        val officialVideoResult = videoCandidate("official-result", "Adele - Hello (Official Video)", "Adele")
        val documentary = videoCandidate("documentary", "Adele: The Story", "Documentary Channel")

        assertEquals(
            RecommendationSearchChannel.MUSIC,
            RecommendationActivity.classifySearch("Adele", listOf(musicResult)),
        )
        assertEquals(
            RecommendationSearchChannel.MUSIC,
            RecommendationActivity.classifySearch("Adele", listOf(officialVideoResult)),
        )
        assertEquals(
            RecommendationSearchChannel.MUSIC,
            RecommendationActivity.classifySearch(
                "Adele",
                listOf(videoCandidate("artist-result", "Adele - Hello", "Adele", category = "Music")),
            ),
        )
        assertEquals(
            RecommendationSearchChannel.MUSIC,
            RecommendationActivity.classifySearch("Adele artist"),
        )
        assertEquals(
            RecommendationSearchChannel.VIDEO,
            RecommendationActivity.classifySearch("Adele documentary", listOf(musicResult)),
        )
        assertEquals(
            RecommendationSearchChannel.VIDEO,
            RecommendationActivity.classifySearch("wildlife", listOf(documentary)),
        )
    }

    @Test
    fun arabicArtistSearchesNormalizeAlifVariantsAndRouteByMusicEvidence() {
        val assala = videoCandidate(
            "assala",
            "أصالة - بنت أكابر (فيديو كليب رسمي)",
            "روتانا",
        )
        val angam = videoCandidate(
            "angham",
            "أنغام - سيبك إنت (فيديو كليب رسمي)",
            "روتانا",
        )

        assertEquals(RecommendationSearchChannel.MUSIC, RecommendationActivity.classifySearch("اصالة", listOf(assala)))
        assertEquals(RecommendationSearchChannel.MUSIC, RecommendationActivity.classifySearch("أصالة", listOf(assala)))
        assertEquals(RecommendationSearchChannel.MUSIC, RecommendationActivity.classifySearch("انغام", listOf(angam)))
        assertEquals(RecommendationSearchChannel.MUSIC, RecommendationActivity.classifySearch("أنغام", listOf(angam)))
        assertEquals(
            RecommendationSearchChannel.MUSIC,
            RecommendationActivity.classifySearch("اصالة & انغام", listOf(assala, angam)),
        )
    }

    @Test
    fun videoClassifiedSearchCanStillExtractRelevantMusicTopics() {
        val song = videoCandidate("song-result", "Adele - Hello (Official Music Video)", "Adele")
        val unrelatedSong = videoCandidate("unrelated-song", "Radiohead - Creep (Official Music Video)", "Radiohead")

        assertEquals(
            listOf("Adele Hello"),
            RecommendationActivity.searchedMusicTopics("Hello", listOf(song, unrelatedSong)),
        )
        assertEquals(
            RecommendationSearchChannel.VIDEO,
            RecommendationActivity.classifySearch("Hello", listOf(song)),
        )
    }

    @Test
    fun videoSearchMusicDiscoveryRejectsNonMusicIntentAndUnverifiedResults() {
        val song = videoCandidate("song-result", "Adele - Hello (Official Music Video)", "Adele")
        val documentary = videoCandidate("documentary", "Adele: The Story", "Documentary Channel")
        val unrelatedMusicCategory = videoCandidate("music-category", "Aurora sounds 1", "Nature Sounds", category = "Music")

        assertTrue(RecommendationActivity.searchedMusicTopics("Adele documentary", listOf(song)).isEmpty())
        assertTrue(RecommendationActivity.searchedMusicTopics("Adele", listOf(documentary)).isEmpty())
        assertTrue(RecommendationActivity.searchedMusicTopics("Aurora", listOf(unrelatedMusicCategory)).isEmpty())
    }

    @Test
    fun matchingUploaderAloneDoesNotMakeAChannelAnArtist() {
        val officialPageVideo = videoCandidate("page-video", "AJ+ Official Video", "AJ+")

        assertEquals(
            RecommendationSearchChannel.VIDEO,
            RecommendationActivity.classifySearch("AJ+", listOf(officialPageVideo)),
        )
        assertFalse(RecommendationActivity.isMusicVideoCandidate(officialPageVideo))
        assertTrue(RecommendationActivity.isNonMusicVideo(officialPageVideo))
    }

    @Test
    fun arabicEducationAndEconomicsChannelsNeverEnterMusicRecommendations() {
        val searches = listOf(
            "المخبر الاقتصادي" to videoCandidate("economist", "المخبر الاقتصادي", "المخبر الاقتصادي"),
            "الدحيح" to videoCandidate("dahih", "الدحيح", "الدحيح"),
        )

        searches.forEach { (query, item) ->
            assertEquals(RecommendationSearchChannel.VIDEO, RecommendationActivity.classifySearch(query, listOf(item)))
            assertFalse(RecommendationActivity.isMusicVideoCandidate(item))
            assertTrue(RecommendationActivity.isNonMusicVideo(item))
        }
    }

    @Test
    fun unrelatedMusicResultsDoNotRouteAnUnclassifiedTopicToMusic() {
        val musicResults = (1..3).map { index ->
            videoCandidate("music-$index", "Aurora sounds $index", "Nature Sounds", category = "Music")
        }

        assertEquals(
            RecommendationSearchChannel.VIDEO,
            RecommendationActivity.classifySearch("Aurora", musicResults),
        )
    }

    @Test
    fun legacyInferredArtistSearchesDoNotKeepArabicProgramsInMusicTopics() {
        val legacySearches = listOf(
            "المخبر الاقتصادي official music video",
            "الدحيح official music video",
        )

        assertTrue(
            RecommendationActivity.musicVideoTopics(
                searches = legacySearches,
                history = emptyList(),
                playedUris = emptyList(),
            ).isEmpty(),
        )
        assertEquals(
            listOf("المخبر الاقتصادي", "الدحيح"),
            RecommendationActivity.topics(
                searches = legacySearches,
                history = emptyList(),
                playedUris = emptyList(),
                audio = false,
            ),
        )
    }

    @Test
    fun ambiguousArtistTitleNeedsPositiveMusicEvidence() {
        val ambiguous = videoCandidate("ambiguous", "Artist - Title", "Artist")
        val identifiedMusic = ambiguous.copy(category = "Music")

        assertFalse(RecommendationActivity.isMusicVideoCandidate(ambiguous))
        assertTrue(RecommendationActivity.isMusicVideoCandidate(identifiedMusic))
    }

    @Test
    fun recentUploadQueriesApplyTheYouTubeDateFilter() {
        val queries = RecommendationActivity.recentUploadQueries(
            listOf("Arabic podcast", "official music video"),
            days = 30,
            nowMillis = 1_767_225_600_000L,
        )

        assertEquals(2, queries.size)
        assertTrue(queries.all { Regex("""after:\d{4}-\d{2}-\d{2}$""").containsMatchIn(it) })
        assertTrue(queries.first().startsWith("Arabic podcast "))
    }

    @Test
    fun personalizedAndRelatedVideoQueriesUseActivityTopics() {
        val general = listOf("Trending documentaries", "Popular podcasts")

        assertEquals(
            listOf("Wildlife documentary videos -music -songs -lyrics -remix -concert -karaoke -nasheed"),
            RecommendationActivity.personalizedVideoQueries(listOf("Wildlife documentary")),
        )
        assertEquals(
            listOf(
                "documentaries and interviews about Wildlife documentary -music -songs -lyrics -remix -concert -karaoke -nasheed",
                "news analysis podcasts and programs about Wildlife documentary -music -songs -lyrics -remix -concert -karaoke -nasheed",
            ),
            RecommendationActivity.relatedVideoQueries(listOf("Wildlife documentary"), general),
        )
        assertEquals(general, RecommendationActivity.relatedVideoQueries(emptyList(), general))
    }

    @Test
    fun activityCreatesAdditionalQueriesForBothRecommendationSections() {
        assertEquals(
            listOf("songs similar to Artist One Song One official music videos"),
            RecommendationActivity.activityMusicVideoQueries(
                listOf("Artist One Song One", "Artist One Song One"),
                limit = 3,
            ),
        )
        assertEquals(
            listOf("فيديوهات عربية عن Wildlife documentary -music -songs -lyrics -remix -concert -karaoke -nasheed"),
            RecommendationActivity.activityVideoQueries(listOf("Wildlife documentary")),
        )
    }

    @Test
    fun personalizedVideosAreInterleavedAtThreeToOneRatio() {
        val personalized = (1..6).map { recommendation("personal-$it", "personalized") }
        val related = (1..3).map { recommendation("related-$it", "related") }

        assertEquals(
            listOf("personal-1", "personal-2", "personal-3", "related-1", "personal-4", "personal-5", "personal-6", "related-2"),
            interleavePersonalizedRecommendations(personalized, related).map { it.title },
        )
        assertEquals(related, interleavePersonalizedRecommendations(emptyList(), related))
    }

    @Test
    fun videoRecommendationsMixActivityRelatedAndGeneralSources() {
        val activity = (1..6).map { recommendation("activity-$it", "activity") }
        val related = (1..6).map { recommendation("related-$it", "related") }
        val general = (1..6).map { recommendation("general-$it", "general") }

        val mixed = interleaveVideoRecommendationSources(activity, related, general)

        assertEquals(
            listOf("activity-1", "activity-2", "activity-3", "related-1", "general-1"),
            mixed.take(5).map { it.title },
        )
        assertEquals(6, mixed.count { it.site == "activity" })
        assertEquals(6, mixed.count { it.site == "related" })
        assertEquals(6, mixed.count { it.site == "general" })
    }

    @Test
    fun personalizedResultsStayAheadOfRegionalFallbacks() {
        val regional = (1..9).map { recommendation("regional-$it", "regional") }
        val personalized = (1..3).map { recommendation("personalized-$it", "personalized") }

        val ranked = prioritizePersonalizedRecommendations(personalized, regional)

        assertEquals(
            listOf(
                "personalized-1", "personalized-2", "personalized-3",
                "regional-1", "regional-2", "regional-3", "regional-4",
                "regional-5", "regional-6", "regional-7", "regional-8", "regional-9",
            ),
            ranked.map { it.title },
        )
    }

    @Test
    fun recommendationSectionsReturnAtMostTwentySevenVideos() {
        val personalized = (1..30).map { recommendation("personalized-$it", "personalized") }

        assertEquals(
            27,
            interleaveVideoRecommendationSources(personalized, emptyList(), emptyList(), limit = 27).size,
        )
    }

    @Test
    fun channelExtrasSelectEvenRankedResultsAndRandomizeTheirOrder() {
        val results = (1..10).map { recommendation("channel-$it", "channel") }

        val selected = evenRankedRecommendations(listOf(results), random = kotlin.random.Random(1))

        assertEquals(setOf("channel-2", "channel-4", "channel-6", "channel-8", "channel-10"), selected.map { it.title }.toSet())
        assertNotEquals(listOf("channel-2", "channel-4", "channel-6", "channel-8", "channel-10"), selected.map { it.title })
        assertEquals(5, selected.size)
    }

    @Test
    fun channelExtrasDeduplicateAndRespectTheRequestedLimit() {
        val first = (1..10).map { recommendation("channel-$it", "channel") }
        val duplicate = recommendation("channel-2", "duplicate channel")

        val selected = evenRankedRecommendations(listOf(first, listOf(duplicate)), limit = 3, random = kotlin.random.Random(1))

        assertEquals(3, selected.size)
        assertEquals(3, selected.map { sourceId(it.url) }.distinct().size)
        assertTrue(selected.all { it.title in setOf("channel-2", "channel-4", "channel-6", "channel-8", "channel-10") })
    }

    @Test
    fun videoRecommendationsDeduplicateByVideo() {
        val regional = listOf(recommendation("abcdefghijk", "regional"))
        val personalized = listOf(
            FeedItem("https://youtu.be/abcdefghijk?feature=shared", "duplicate", "", 0L, null),
            recommendation("personalized-1", "personalized"),
        )

        val ranked = prioritizePersonalizedRecommendations(personalized, regional)

        assertEquals(listOf("duplicate", "personalized-1"), ranked.map { it.title })
    }

    @Test
    fun musicRecommendationsContainOnlyUniqueRegularYoutubeVideos() {
        val firstSong = videoCandidate("abcdefghijk", "Artist One - Song One Official Music Video", "Artist One")
        val duplicateSong = videoCandidate(
            "mnopqrstuvw",
            "Artist One - Song One Official Video",
            "Artist One",
            category = "Music",
        )
        val secondSong = videoCandidate("lmnopqrstuv", "Artist Two - Song Two", "Artist Two", category = "Music")
        val audio = videoCandidate("zyxwvutsrqp", "Artist Three - Song Three Official Audio")
        val audioFlag = videoCandidate("123456789ae", "Artist Seven - Song Seven").copy(isAudio = true)
        val lyrics = videoCandidate("123456789ab", "Artist Four - Song Four Lyric Video")
        val concert = videoCandidate("123456789ac", "Artist Five - Song Five Live Concert")
        val otherSite = videoCandidate("123456789ad", "Artist Six - Song Six").copy(url = "https://example.com/watch")
        val youtubeMusic = firstSong.copy(url = "https://music.youtube.com/watch?v=abcdefghijk")

        val recommendations = RecommendationActivity.musicVideoRecommendations(
            listOf(firstSong, duplicateSong, secondSong, audio, audioFlag, lyrics, concert, otherSite, youtubeMusic),
        )

        assertEquals(listOf(firstSong.url, secondSong.url), recommendations.map { it.url })
        assertTrue(recommendations.all { !it.isAudio && it.site == "YouTube" })
        assertTrue(recommendations.all(RecommendationActivity::isMusicVideoRecommendation))
    }

    @Test
    fun musicVideoTopicsUseSongMetadataAndExcludeNonMusicAudio() {
        val song = audio("Artist One - Song One.mp3", "song")
            .copy(sourceUrl = "https://music.youtube.com/watch?v=abcdefghijk", uploader = "Artist One")
        val podcast = audio("Podcast Show Episode.mp3", "podcast")
            .copy(sourceUrl = "https://youtube.com/watch?v=123456789ab", uploader = "Podcast Host")
        val musicVideo = video("Artist Two - Song Two Official Music Video.mp4", "music-video")
            .copy(sourceUrl = "https://youtube.com/watch?v=zyxwvutsrqp", uploader = "Artist Two")

        val topics = RecommendationActivity.musicVideoTopics(
            searches = listOf(
                RecommendationActivity.persistedSearchQuery("Artist One Song One", RecommendationSearchChannel.MUSIC),
                "Arabic podcast",
            ),
            history = listOf(song, podcast, musicVideo),
            playedUris = listOf(song.uri, podcast.uri, musicVideo.uri),
        )

        assertEquals(listOf("Artist One Song One", "Artist Two Song Two"), topics)
    }

    @Test
    fun artistSearchesRemainMusicTopicsForLaterRefreshes() {
        assertEquals(
            listOf("Adele"),
            RecommendationActivity.musicVideoTopics(
                searches = listOf(
                    RecommendationActivity.persistedSearchQuery("Adele", RecommendationSearchChannel.MUSIC),
                ),
                history = emptyList(),
                playedUris = emptyList(),
            ),
        )
    }

    @Test
    fun persistedVideoSearchStaysInVideoTopics() {
        val storedSearch = RecommendationActivity.persistedSearchQuery("AJ+", RecommendationSearchChannel.VIDEO)

        assertTrue(
            RecommendationActivity.musicVideoTopics(
                searches = listOf(storedSearch),
                history = emptyList(),
                playedUris = emptyList(),
            ).isEmpty(),
        )
        assertEquals(
            listOf("AJ+"),
            RecommendationActivity.topics(
                searches = listOf(storedSearch),
                history = emptyList(),
                playedUris = emptyList(),
                audio = false,
            ),
        )
    }

    @Test
    fun musicVideoRecommendationsRespectTwentyItemLimit() {
        val candidates = (1..25).map { index ->
            videoCandidate("video-$index", "Artist $index - Song $index Official Music Video", "Artist $index")
        }

        assertEquals(20, RecommendationActivity.musicVideoRecommendations(candidates, limit = 20).size)
    }

    @Test
    fun nonMusicRecommendationsAreUniqueYouTubeVideosCappedAtTwenty() {
        val podcasts = (1..25).map { index -> videoCandidate("podcast-$index", "بودكاست عربي حلقة $index") }
        val results = RecommendationActivity.nonMusicVideoRecommendations(
            podcasts + listOf(
                podcasts.first(),
                videoCandidate("music-video", "Artist - Song Official Music Video"),
                videoCandidate("other-site", "بودكاست عربي").copy(url = "https://example.com/watch"),
            ),
        )

        assertEquals(20, results.size)
        assertEquals(20, results.map { sourceId(it.url) }.distinct().size)
        assertTrue(results.all { !it.isAudio && it.site == "YouTube" && RecommendationActivity.isNonMusicVideo(it) })
    }

    @Test
    fun newMusicRecommendationsArePrependedWithoutReplacingExistingTracks() {
        val existing = (1..20).map { index ->
            videoCandidate("music-$index", "Artist $index - Song $index Official Music Video", "Artist $index")
        }
        val addition = videoCandidate("new-music", "Artist 21 - Song 21 Official Music Video", "Artist 21")
        val duplicateTrack = existing.first().copy(url = "https://www.youtube.com/watch?v=zyxwvutsrqp")

        val ordered = RecommendationActivity.prependMusicRecommendations(
            existing,
            listOf(addition, duplicateTrack),
        )

        assertEquals(listOf(addition.url) + existing.map { it.url }, ordered.map { it.url })
    }

    @Test
    fun newVideoRecommendationsArePrependedAndPreserveMoreThanTwentyExistingItems() {
        val existing = (1..20).map { index -> videoCandidate("podcast-$index", "بودكاست عربي حلقة $index") }
        val addition = videoCandidate("podcast-21", "بودكاست عربي حلقة 21")

        val ordered = RecommendationActivity.prependVideoRecommendations(existing, listOf(addition))

        assertEquals(21, ordered.size)
        assertEquals(listOf(addition.url) + existing.map { it.url }, ordered.map { it.url })
    }

    @Test
    fun recommendationAdditionsAvoidLongCreatorRuns() {
        val items = listOf(
            videoCandidate("artist-a-1", "Artist A - Song 1", "Artist A"),
            videoCandidate("artist-a-2", "Artist A - Song 2", "Artist A"),
            videoCandidate("artist-a-3", "Artist A - Song 3", "Artist A"),
            videoCandidate("artist-b-1", "Artist B - Song 1", "Artist B"),
        )

        val mixed = RecommendationActivity.diversifyRecommendations(
            items,
            music = true,
            maxConsecutiveFromCreator = 1,
        )

        assertEquals(
            listOf("Artist A", "Artist B", "Artist A"),
            mixed.take(3).map { it.uploader },
        )
    }

    @Test
    fun pullRefreshKeepsMostResultsRecentAndAddsSomeEvergreenRecommendations() {
        val recent = (1..6).map { videoCandidate("recent-$it", "recent $it") }
        val evergreen = (1..3).map { videoCandidate("evergreen-$it", "evergreen $it") }

        val mixed = RecommendationActivity.mixRecommendationFreshness(recent, evergreen, limit = 8)

        assertEquals(
            listOf("recent 1", "recent 2", "recent 3", "evergreen 1", "recent 4", "recent 5", "recent 6", "evergreen 2"),
            mixed.map { it.title },
        )
    }

    @Test
    fun relatedRecommendationTitlesMustDifferFromTheSearchedTitle() {
        val result = videoCandidate("abcdefghijk", "Wildlife Documentary!")

        assertFalse(RecommendationActivity.hasDifferentTitle(result, "wildlife-documentary"))
        assertTrue(RecommendationActivity.hasDifferentTitle(result, "Wildlife Channel"))
    }

    @Test
    fun combinesSearchesPlayedFilesAndSavedFiles() {
        val savedAudio = audio("Downloaded Artist - Downloaded Song.mp3", "saved-audio")
        val playedAudio = audio("Played Artist - Played Song.mp3", "played-audio")
        val savedVideo = video("Downloaded Channel - Video.mp4", "saved-video")
        val playedVideo = video("Played Channel - Clip.mp4", "played-video")

        val audioTopics = RecommendationActivity.topics(
            searches = listOf("Searched Artist"),
            history = listOf(savedAudio, playedAudio, savedVideo, playedVideo),
            playedUris = listOf(playedAudio.uri, playedVideo.uri),
            audio = true,
        )
        val videoTopics = RecommendationActivity.topics(
            searches = listOf("Searched Topic"),
            history = listOf(savedAudio, playedAudio, savedVideo, playedVideo),
            playedUris = listOf(playedAudio.uri, playedVideo.uri),
            audio = false,
        )

        assertTrue(audioTopics.contains("Searched Artist"))
        assertTrue(audioTopics.contains("Played Artist Played Song"))
        assertTrue(audioTopics.contains("Downloaded Artist Downloaded Song"))
        assertTrue(videoTopics.contains("Searched Topic"))
        assertTrue(videoTopics.contains("Played Channel - Clip"))
        assertTrue(videoTopics.contains("Downloaded Channel - Video"))
        assertEquals(
            listOf("Searched Topic", "Played Channel - Clip", "Downloaded Channel - Video"),
            videoTopics.take(3),
        )
    }

    @Test
    fun videoTopicsFollowSafeSearchesAndNonMusicDownloadsButSkipSongs() {
        val podcast = audio("Science podcast episode 10.mp3", "podcast-audio")
            .copy(sourceUrl = "https://example.org/podcast")
        val song = audio("Artist - Song Title.mp3", "song-audio")

        val topics = RecommendationActivity.topics(
            searches = listOf("Wildlife documentary", "Taylor Swift music video"),
            history = listOf(podcast, song),
            playedUris = emptyList(),
            audio = false,
        )

        assertTrue(topics.contains("Wildlife documentary"))
        assertTrue(topics.contains("Science podcast episode 10"))
        assertFalse(topics.contains("Taylor Swift music video"))
        assertFalse(topics.any { it.contains("Song Title") })
    }

    @Test
    fun videoTopicsIncludeRecentSearchesPlaybackAndDownloads() {
        val savedVideo = video("Downloaded Channel - Video.mp4", "saved-video")
        val playedVideo = video("Played Channel - Clip.mp4", "played-video")
        val recentSearches = listOf("Search One", "Search Two", "Search Three", "Search Four", "Search Five")

        val topics = RecommendationActivity.topics(
            searches = recentSearches,
            history = listOf(savedVideo, playedVideo),
            playedUris = listOf(playedVideo.uri),
            audio = false,
            limit = 5,
        )

        assertEquals(
            listOf(
                "Search One",
                "Played Channel - Clip",
                "Downloaded Channel - Video",
                "Search Two",
                "Search Three",
            ),
            topics,
        )
    }

    private fun audio(name: String, uri: String) = HistoryItem(name, "MP3", 0, 0, 1, "", uri, "")

    private fun video(name: String, uri: String) = HistoryItem(name, "MP4", 0, 0, 1, "", uri, "")

    private fun recommendation(id: String, site: String): FeedItem {
        val query = if (Regex("^[A-Za-z0-9_-]{11}$").matches(id)) "v=$id" else "video=$id"
        return FeedItem("https://www.youtube.com/watch?$query", id, "", 0L, null, site = site)
    }

    private fun videoCandidate(id: String, title: String, uploader: String = "", category: String = "") =
        FeedItem("https://www.youtube.com/watch?v=$id", title, uploader, 0L, null, category = category)
}
