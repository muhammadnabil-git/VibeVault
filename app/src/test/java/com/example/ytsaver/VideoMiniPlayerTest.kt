package com.example.ytsaver

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoMiniPlayerTest {
    @Test
    fun browserPlaybackOnlySurvivesTransientPiPDetectionGapsDuringTransitionGrace() {
        assertTrue(
            browserVideoPlayingAfterPoll(
                reportedPlaying = false,
                miniMode = true,
                wasPlaying = true,
                transitionGraceActive = true,
            ),
        )
        assertFalse(
            browserVideoPlayingAfterPoll(
                reportedPlaying = false,
                miniMode = true,
                wasPlaying = true,
                transitionGraceActive = false,
            ),
        )
        assertFalse(
            browserVideoPlayingAfterPoll(
                reportedPlaying = false,
                miniMode = true,
                wasPlaying = false,
                transitionGraceActive = true,
            ),
        )
        assertFalse(
            browserVideoPlayingAfterPoll(
                reportedPlaying = false,
                miniMode = false,
                wasPlaying = true,
                transitionGraceActive = true,
            ),
        )
        assertTrue(
            browserVideoPlayingAfterPoll(
                reportedPlaying = true,
                miniMode = false,
                wasPlaying = false,
                transitionGraceActive = false,
            ),
        )
    }

    @Test
    fun nativeBrowserHandoffPreservesPiPTransitionButNotAnExplicitPause() {
        assertTrue(shouldHandoffBrowserVideo(videoPlaying = false, miniMode = true, userPaused = false))
        assertTrue(shouldHandoffBrowserVideo(videoPlaying = true, miniMode = false, userPaused = false))
        assertFalse(shouldHandoffBrowserVideo(videoPlaying = false, miniMode = false, userPaused = false))
        assertFalse(shouldHandoffBrowserVideo(videoPlaying = false, miniMode = true, userPaused = true))
    }

    @Test
    fun removingTheTaskStopsVideoButKeepsPlayingAudioInBackground() {
        assertTrue(shouldStopPlaybackOnTaskRemoved(isPlaying = true, currentItemIsVideo = true))
        assertFalse(shouldStopPlaybackOnTaskRemoved(isPlaying = true, currentItemIsVideo = false))
        assertTrue(shouldStopPlaybackOnTaskRemoved(isPlaying = false, currentItemIsVideo = false))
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
    fun browserMustHandoffBeforeSystemCanAutoEnterPictureInPicture() {
        assertFalse(shouldAutoEnterVideoPip(VideoMiniSource.BROWSER))
        assertTrue(shouldAutoEnterVideoPip(VideoMiniSource.PLAYER))
        assertTrue(shouldAutoEnterVideoPip(VideoMiniSource.SEARCH_PREVIEW))
        assertFalse(shouldAutoEnterVideoPip(null))
    }

    @Test
    fun backFirstReturnsToHomeThenEntersSystemPictureInPicture() {
        assertEquals(VideoBackAction.GO_HOME, videoBackAction(isHomeRoot = false))
        assertEquals(VideoBackAction.ENTER_PIP, videoBackAction(isHomeRoot = true))
    }

    @Test
    fun endedVideoShowsReplayInsteadOfPlayPause() {
        assertEquals(PipPrimaryAction.REPLAY, pipPrimaryAction(isPlaying = false, isEnded = true))
        assertEquals(PipPrimaryAction.PAUSE, pipPrimaryAction(isPlaying = true, isEnded = false))
        assertEquals(PipPrimaryAction.PLAY, pipPrimaryAction(isPlaying = false, isEnded = false))
    }

    @Test
    fun miniPlayerDragMovesWithinScreenBounds() {
        assertEquals(
            Offset(-120f, -80f),
            miniVideoOffsetAfterDrag(Offset(-100f, -60f), -20f, -20f, -300f, -400f),
        )
        assertEquals(
            Offset(0f, 0f),
            miniVideoOffsetAfterDrag(Offset(-20f, -10f), 80f, 60f, -300f, -400f),
        )
        assertEquals(
            Offset(-300f, -400f),
            miniVideoOffsetAfterDrag(Offset(-280f, -390f), -80f, -60f, -300f, -400f),
        )
        assertEquals(
            Offset(-12.4f, -8.6f),
            miniVideoOffsetAfterDrag(Offset(-10f, -7f), -2.4f, -1.6f, -300f, -400f),
        )
    }

    @Test
    fun resizingKeepsAspectRatioAndStaysInsideBounds() {
        val (width, height) = miniVideoSizeAfterResize(
            width = 232f,
            height = 132f,
            dragX = 80f,
            dragY = 20f,
            minWidth = 160f,
            maxWidth = 400f,
            maxHeight = 300f,
        )
        assertEquals(312f, width, 0.01f)
        assertEquals(312f * (132f / 232f), height, 0.01f)

        val (boundedWidth, boundedHeight) = miniVideoSizeAfterResize(
            width = 232f,
            height = 132f,
            dragX = 500f,
            dragY = 500f,
            minWidth = 160f,
            maxWidth = 400f,
            maxHeight = 180f,
        )
        assertTrue(boundedWidth <= 400f)
        assertTrue(boundedHeight <= 180f)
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
