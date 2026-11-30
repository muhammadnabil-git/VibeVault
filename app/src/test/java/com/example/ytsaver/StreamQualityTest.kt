package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamQualityTest {
    @Test
    fun selectedQualityUsesExactAdvertisedHeight() {
        val selector = playableVideoFormatSelector(480)

        assertEquals(
            "bv*[height=480][ext=mp4]+ba[ext=m4a]/bv*[height=480]+ba/b[height=480][ext=mp4]/b[height=480]",
            selector,
        )
    }

    @Test
    fun exposesDistinctPlayableVideoHeightsInDescendingOrder() {
        val formats = listOf(
            VideoFormatMetadata(720, true, "https://example.com/720.mp4"),
            VideoFormatMetadata(1080, true, "https://example.com/1080.mp4"),
            VideoFormatMetadata(720, true, "https://example.com/720-webm"),
            VideoFormatMetadata(1080, false, "https://example.com/audio-only"),
            VideoFormatMetadata(480, true, "not-a-stream"),
            VideoFormatMetadata(0, true, "https://example.com/unknown.mp4"),
        )

        assertEquals(listOf(1080, 720), availableVideoQualities(formats))
    }
}
