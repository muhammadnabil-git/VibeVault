package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendationVideoPlayerTest {
    @Test
    fun missingOrUnknownPreferenceDefaultsToInternalBrowser() {
        assertEquals(
            RecommendationVideoPlayer.INTERNAL_BROWSER,
            RecommendationVideoPlayer.fromValue(null),
        )
        assertEquals(
            RecommendationVideoPlayer.INTERNAL_BROWSER,
            RecommendationVideoPlayer.fromValue("unknown"),
        )
    }

    @Test
    fun retiredExternalYoutubeOptionFallsBackToInternalBrowser() {
        assertEquals(
            RecommendationVideoPlayer.INTERNAL_BROWSER,
            RecommendationVideoPlayer.fromValue("external_youtube"),
        )
        assertEquals(2, RecommendationVideoPlayer.values().size)
    }

    @Test
    fun savedPlayerOptionsRoundTrip() {
        RecommendationVideoPlayer.values().forEach { player ->
            assertEquals(player, RecommendationVideoPlayer.fromValue(player.value))
        }
    }
}
