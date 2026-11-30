package com.example.ytsaver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserVideoFitTest {
    @Test
    fun videoSitesAreRecognised() {
        listOf(
            "https://m.youtube.com/watch?v=abc",
            "https://www.youtube.com/watch?v=abc",
            "https://music.youtube.com/watch?v=abc",
            "https://youtu.be/abc",
            "https://www.dailymotion.com/video/x1",
            "https://vimeo.com/123",
        ).forEach { assertTrue(it, isVideoSite(it)) }
    }

    @Test
    fun otherSitesKeepNormalZoomBehaviour() {
        listOf(
            "https://www.google.com/search?q=youtube.com",
            "https://notyoutube.com/",
            "https://open.spotify.com/track/1",
        ).forEach { assertFalse(it, isVideoSite(it)) }
    }
}
