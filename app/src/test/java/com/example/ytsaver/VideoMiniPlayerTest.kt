package com.example.ytsaver

import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoMiniPlayerTest {
    @Test
    fun browserPlaybackSurvivesTransientPiPDetectionGapsButNotRegularBrowserPauses() {
        assertTrue(browserVideoPlayingAfterPoll(reportedPlaying = false, miniMode = true, wasPlaying = true))
        assertFalse(browserVideoPlayingAfterPoll(reportedPlaying = false, miniMode = true, wasPlaying = false))
        assertFalse(browserVideoPlayingAfterPoll(reportedPlaying = false, miniMode = false, wasPlaying = true))
        assertTrue(browserVideoPlayingAfterPoll(reportedPlaying = true, miniMode = false, wasPlaying = false))
    }

    @Test
    fun activeVideoPlaybackIsDetectedFromTheLivePlayerState() {
        assertTrue(isVideoMiniPlayerActive(currentItemIsVideo = true, playerIsPlaying = true, videoTrackEnabled = true))
        assertFalse(isVideoMiniPlayerActive(currentItemIsVideo = true, playerIsPlaying = false, videoTrackEnabled = true))
        assertFalse(isVideoMiniPlayerActive(currentItemIsVideo = false, playerIsPlaying = true, videoTrackEnabled = true))
        assertFalse(isVideoMiniPlayerActive(currentItemIsVideo = true, playerIsPlaying = true, videoTrackEnabled = false))
    }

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

    @Test
    fun miniPlayerDragMovesWithinScreenBounds() {
        assertEquals(
            IntOffset(-120, -80),
            miniVideoOffsetAfterDrag(IntOffset(-100, -60), -20f, -20f, -300, -400),
        )
        assertEquals(
            IntOffset(0, 0),
            miniVideoOffsetAfterDrag(IntOffset(-20, -10), 80f, 60f, -300, -400),
        )
        assertEquals(
            IntOffset(-300, -400),
            miniVideoOffsetAfterDrag(IntOffset(-280, -390), -80f, -60f, -300, -400),
        )
    }

    @Test
    fun onlyACompleteDownwardSwipeDismissesMiniPlayer() {
        assertTrue(shouldDismissMiniVideoOnSwipe(130f, 120f))
        assertFalse(shouldDismissMiniVideoOnSwipe(80f, 120f))
        assertFalse(shouldDismissMiniVideoOnSwipe(-180f, 120f))
    }

    @Test
    fun qualityControlIsAvailableOnlyForStreamedVideoWithAlternates() {
        assertTrue(canAdjustVideoQuality("MP4", false, 3, "https://example.com/video"))
        assertFalse(canAdjustVideoQuality("MP4", false, 0, "file:///video.mp4"))
        assertFalse(canAdjustVideoQuality("MP4", true, 3, "https://example.com/video"))
        assertFalse(canAdjustVideoQuality("MP3", false, 3, "https://example.com/video"))
    }
}
