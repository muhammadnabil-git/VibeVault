package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoMiniPlayerTest {
    @Test
    fun miniPlayerOnlyStartsForAnActiveVideo() {
        assertNull(
            videoMiniSourceAfterHome(
                playerVideoPlaying = false,
                searchPreviewPlaying = false,
                browserVideoPlaying = false,
                browserOpen = false,
            ),
        )
    }

    @Test
    fun homeSelectsTheCurrentlyApplicableVideoSurface() {
        assertEquals(
            VideoMiniSource.BROWSER,
            videoMiniSourceAfterHome(
                playerVideoPlaying = true,
                searchPreviewPlaying = true,
                browserVideoPlaying = true,
                browserOpen = true,
            ),
        )
        assertEquals(
            VideoMiniSource.SEARCH_PREVIEW,
            videoMiniSourceAfterHome(
                playerVideoPlaying = true,
                searchPreviewPlaying = true,
                browserVideoPlaying = false,
                browserOpen = false,
            ),
        )
        assertEquals(
            VideoMiniSource.PLAYER,
            videoMiniSourceAfterHome(
                playerVideoPlaying = true,
                searchPreviewPlaying = false,
                browserVideoPlaying = false,
                browserOpen = false,
            ),
        )
        assertNull(
            videoMiniSourceAfterHome(
                playerVideoPlaying = false,
                searchPreviewPlaying = false,
                browserVideoPlaying = true,
                browserOpen = false,
            ),
        )
    }
}
