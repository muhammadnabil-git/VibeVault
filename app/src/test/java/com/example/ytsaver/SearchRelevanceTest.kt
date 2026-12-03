package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRelevanceTest {
    @Test
    fun keepsMatchingTitlesAndChannelsAndDropsUnrelatedResults() {
        val matching = FeedItem(
            url = "https://youtube.com/watch?v=matching",
            title = "Blank Space (Taylor's Version)",
            uploader = "Taylor Swift",
            durationSec = 0L,
            thumbUrl = null,
        )
        val unrelated = FeedItem(
            url = "https://youtube.com/watch?v=unrelated",
            title = "Today's weather report",
            uploader = "World News",
            durationSec = 0L,
            thumbUrl = null,
        )

        assertEquals(
            listOf(matching),
            filterRelevantSearchResults("Taylor Swift Blank Space", listOf(matching, unrelated)),
        )
    }

    @Test
    fun ignoresCommonWordsWhenMatchingQueries() {
        val result = FeedItem(
            url = "https://youtube.com/watch?v=weeknd",
            title = "Blinding Lights",
            uploader = "The Weeknd",
            durationSec = 0L,
            thumbUrl = null,
        )

        assertEquals(listOf(result), filterRelevantSearchResults("The Weeknd Blinding Lights", listOf(result)))
    }

    @Test
    fun matchesArabicSearchAcrossAlifAndDiacriticVariants() {
        val result = FeedItem(
            url = "https://youtube.com/watch?v=assala",
            title = "أَصَالَة - بنت أكابر",
            uploader = "روتانا",
            durationSec = 0L,
            thumbUrl = null,
        )

        assertEquals(listOf(result), filterRelevantSearchResults("اصالة", listOf(result)))
    }

    @Test
    fun youtubeSearchOverridesConfiguredSitesButAllKeepsThem() {
        val youtube = SiteSpec("YouTube", "ytsearch", null, false)
        val soundCloud = SiteSpec("SoundCloud", "scsearch", null, true)
        val configured = listOf(soundCloud)

        assertEquals(listOf(youtube), searchSitesForMode(true, configured, youtube))
        assertEquals(listOf(soundCloud), searchSitesForMode(false, configured, youtube))
    }
}
