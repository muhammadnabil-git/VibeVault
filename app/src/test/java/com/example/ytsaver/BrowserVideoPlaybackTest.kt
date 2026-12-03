package com.example.ytsaver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserVideoPlaybackTest {
    @Test
    fun detectsYouTubeWatchShortsAndEmbedPagesForAutomaticPlayback() {
        assertTrue(isYouTubeVideoPage("https://www.youtube.com/watch?v=video-id"))
        assertTrue(isYouTubeVideoPage("https://m.youtube.com/shorts/video-id"))
        assertTrue(isYouTubeVideoPage("https://youtube.com/embed/video-id"))
        assertTrue(isYouTubeVideoPage("https://youtu.be/video-id"))
    }

    @Test
    fun doesNotAutoplayNonVideoYouTubePagesOrOtherSitesThroughYouTubePlayer() {
        assertFalse(isYouTubeVideoPage("https://www.youtube.com/results?search_query=music"))
        assertFalse(isYouTubeVideoPage("https://example.com/watch?v=video-id"))
        assertFalse(isYouTubeVideoPage("not a url"))
    }
}
