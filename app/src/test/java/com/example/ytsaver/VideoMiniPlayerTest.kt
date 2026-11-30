package com.example.ytsaver

import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
}
