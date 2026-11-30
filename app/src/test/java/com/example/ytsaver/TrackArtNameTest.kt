package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackArtNameTest {
    @Test fun artistIsTheTextBeforeTheDash() =
        assertEquals("Tamer Ashour", TrackArt.artistFromName("Tamer Ashour - Gada3.mp3"))

    @Test fun onlyTheFirstArtistIsUsed() =
        assertEquals("Artist A", TrackArt.artistFromName("Artist A, Artist B - Song.mp3"))

    @Test fun featuredArtistIsDropped() =
        assertEquals("Artist", TrackArt.artistFromName("Artist feat. Guest - Song.mp3"))

    @Test fun noDashMeansNoArtist() =
        assertNull(TrackArt.artistFromName("Just a title.mp3"))

    @Test fun youtubeArtworkOffersAHighResolutionSource() =
        assertEquals(
            "https://i.ytimg.com/vi/abcdefghijk/maxresdefault.jpg",
            TrackArt.youtubeMaxResThumbUrl("https://www.youtube.com/watch?v=abcdefghijk"),
        )

    @Test fun quranCoverIsReservedForAudioOnlyRecordings() {
        val audio = HistoryItem("Surah Al-Baqarah.mp3", "MP3", 0, 0, 0, "", "audio", "")
        val video = HistoryItem(
            "Surah Al-Baqarah.mp4",
            "MP4",
            0,
            0,
            0,
            "",
            "video",
            "https://www.youtube.com/watch?v=abcdefghijk",
        )

        assertTrue(TrackArt.usesQuranCover(audio))
        assertTrue(TrackArt.usesQuranCover(audio.copy(name = "Recording.mp3", uploader = "Quran Recitation")))
        assertFalse(TrackArt.usesQuranCover(video))
    }

    @Test fun arabicArtistAndTitleAreExtractedFromEmDashFilename() {
        assertEquals("عمرو دياب", TrackArt.artistFromName("عمرو دياب — تملي معاك.mp3"))
        assertEquals("تملي معاك", TrackArt.titleFromName("عمرو دياب — تملي معاك.mp3"))
    }

    @Test fun anghamiSongIdMapsToItsKalimatLyricsPage() =
        assertEquals(
            "https://kalimat.anghami.com/lyrics/12345",
            PlayerReadingLinks.anghamiLyricsUrl("https://play.anghami.com/song/12345"),
        )

    @Test fun invalidAnghamiSongUrlDoesNotCreateALyricsLink() =
        assertNull(PlayerReadingLinks.anghamiLyricsUrl("https://play.anghami.com/album/12345"))

    @Test fun kalimatSearchResultIsOpenedAsItsCanonicalLyricsPage() =
        assertEquals(
            "https://kalimat.anghami.com/lyrics/12345",
            PlayerReadingLinks.anghamiLyricsPageUrl("https://kalimat.anghami.com/lyrics/12345?utm_source=search"),
        )

    @Test fun firstMatchingKalimatLyricsPageIsSelected() =
        assertEquals(
            "https://kalimat.anghami.com/lyrics/67890",
            PlayerReadingLinks.firstAnghamiLyricsPage(
                listOf(
                    "https://kalimat.anghami.com/" to "Anghami",
                    "https://kalimat.anghami.com/lyrics/67890" to "Song lyrics",
                    "https://kalimat.anghami.com/lyrics/12345" to "Other lyrics",
                ),
            ),
        )

    @Test fun nonKalimatOrNonLyricsSearchResultIsRejected() {
        assertNull(PlayerReadingLinks.anghamiLyricsPageUrl("https://example.com/lyrics/12345"))
        assertNull(PlayerReadingLinks.anghamiLyricsPageUrl("https://kalimat.anghami.com/"))
    }

    @Test fun musixmatchSearchResultIsOpenedAsItsCanonicalLyricsPage() =
        assertEquals(
            "https://www.musixmatch.com/lyrics/Nordo/Ya-Denya",
            PlayerReadingLinks.musixmatchLyricsPageUrl("https://musixmatch.com/lyrics/Nordo/Ya-Denya?utm_source=search"),
        )

    @Test fun nonLyricsMusixmatchPageIsRejected() {
        assertNull(PlayerReadingLinks.musixmatchLyricsPageUrl("https://www.musixmatch.com/artist/Nordo"))
        assertNull(PlayerReadingLinks.musixmatchLyricsPageUrl("https://example.com/lyrics/Nordo/Ya-Denya"))
    }

    @Test fun geniusSearchResultIsOpenedAsItsCanonicalLyricsPage() =
        assertEquals(
            "https://genius.com/Adele-skyfall-lyrics",
            PlayerReadingLinks.geniusLyricsPageUrl("https://www.genius.com/Adele-skyfall-lyrics?utm_source=search"),
        )

    @Test fun nonLyricsGeniusSearchResultIsRejected() {
        assertNull(PlayerReadingLinks.geniusLyricsPageUrl("https://genius.com/search?q=Skyfall"))
        assertNull(PlayerReadingLinks.geniusLyricsPageUrl("https://example.com/Adele-skyfall-lyrics"))
    }

    @Test fun lyricsFallbackOpensGoogleLuckyChoiceDirectly() {
        val url = PlayerReadingLinks.googleLuckyLyricsUrl("Skyfall", "Adele")
        assertTrue(url.startsWith("https://www.google.com/search?btnI=I&q="))
    }

    @Test fun youtubeVideoLinkPreservesPlaybackTimestamp() =
        assertEquals(
            "https://www.youtube.com/watch?v=abcdefghijk&t=123s",
            PlayerReadingLinks.youtubeVideoAtTimeUrl("https://youtu.be/abcdefghijk?feature=shared", 123_456L),
        )

    @Test fun youtubeVideoLinkRejectsNonYouTubeSources() =
        assertNull(PlayerReadingLinks.youtubeVideoAtTimeUrl("https://example.com/watch?v=abcdefghijk", 1_000L))

    @Test fun quranVideosShowVersesInsteadOfTheYouTubeButtonOnlineOrOffline() {
        val online = HistoryItem(
            "Surah Al-Baqarah.mp4",
            "MP4",
            0,
            0,
            0,
            "Online",
            "https://stream.example/video",
            "https://www.youtube.com/watch?v=abcdefghijk",
            uploader = "Qari Mishary",
        )
        val offline = online.copy(location = "Downloads", uri = "file:///quran.mp4")
        val onlineAudio = online.copy(name = "Surah Al-Baqarah.mp3", format = "MP3")
        val offlineAudio = onlineAudio.copy(location = "Downloads", uri = "file:///quran.mp3")
        val regularVideo = online.copy(
            name = "Documentary.mp4",
            uploader = "Documentary Channel",
        )
        val musicRecommendationVideo = regularVideo.copy(isMusicRecommendation = true)

        assertTrue(MediaClassification.isQuranRecitation(online.name, online.sourceUrl, online.uploader))
        assertTrue(MediaClassification.isQuranRecitation(offline.name, offline.sourceUrl, offline.uploader))
        assertTrue(MediaClassification.isQuranRecitation(onlineAudio.name, onlineAudio.sourceUrl, onlineAudio.uploader))
        assertTrue(MediaClassification.isQuranRecitation(offlineAudio.name, offlineAudio.sourceUrl, offlineAudio.uploader))
        assertFalse(PlayerReadingLinks.shouldShowYouTubeButton(online))
        assertFalse(PlayerReadingLinks.shouldShowYouTubeButton(offline))
        assertFalse(PlayerReadingLinks.shouldShowYouTubeButton(onlineAudio))
        assertFalse(PlayerReadingLinks.shouldShowYouTubeButton(offlineAudio))
        assertTrue(PlayerReadingLinks.shouldShowYouTubeButton(regularVideo))
        assertFalse(PlayerReadingLinks.shouldShowYouTubeButton(musicRecommendationVideo))
    }

    @Test fun arabicLyricsAreDetected() {
        assertTrue(PlayerReadingLinks.containsArabic("عمرو دياب"))
        assertFalse(PlayerReadingLinks.containsArabic("Adele Skyfall"))
    }

    @Test fun quranArabicSurahTitleOpensItsTextPage() =
        assertEquals("https://surahquran.com/55.html", PlayerReadingLinks.surahQuranUrl("سورة الرحمن"))

    @Test fun quranEnglishTitleOpensItsTextPage() =
        assertEquals("https://surahquran.com/36.html", PlayerReadingLinks.surahQuranUrl("Surah Yaseen recitation"))

    @Test fun quranVersesDistinguishSurahMuhammadFromTheReciter() {
        val index = "https://surahquran.com/fahras.html"

        assertEquals(index, PlayerReadingLinks.surahQuranUrl("الشيخ محمد", "الشيخ محمد"))
        assertEquals(index, PlayerReadingLinks.surahQuranUrl("القرآن الكريم بصوت الشيخ محمد", "الشيخ محمد"))
        assertEquals(index, PlayerReadingLinks.surahQuranUrl("محمد"))
        assertEquals(
            "https://surahquran.com/47.html",
            PlayerReadingLinks.surahQuranUrl("الشيخ محمد - سورة محمد", "الشيخ محمد"),
        )
        assertEquals(
            "https://surahquran.com/2.html",
            PlayerReadingLinks.surahQuranUrl("Surah Al-Baqarah - Sheikh Muhammad", "Sheikh Muhammad"),
        )
    }

    @Test fun numberedQuranTrackOpensItsTextPage() =
        assertEquals("https://surahquran.com/2.html", PlayerReadingLinks.surahQuranUrl("Surah 2 recitation"))

    @Test fun unspecifiedQuranSurahOpensTheIndex() =
        assertEquals("https://surahquran.com/fahras.html", PlayerReadingLinks.surahQuranUrl("Quran recitation"))
}
