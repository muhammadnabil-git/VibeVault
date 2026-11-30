package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNavigationTest {
    @Test
    fun googleRedirectNoticeUnwrapsHttpsLyricsLinks() {
        assertEquals(
            "https://genius.com/Nordo-3arbouch-lyrics",
            googleRedirectTarget("https://www.google.com/url?q=https://genius.com/Nordo-3arbouch-lyrics"),
        )
        assertEquals(
            "https://genius.com/Nordo-3arbouch-lyrics",
            googleRedirectTarget("https://www.google.com/url?q=https%3A%2F%2Fgenius.com%2FNordo-3arbouch-lyrics"),
        )
        assertEquals(
            "https://genius.com/Nordo-3arbouch-lyrics",
            googleRedirectTarget("https://www.google.com/url?sa=t&url=https%3A%2F%2Fgenius.com%2FNordo-3arbouch-lyrics"),
        )
    }

    @Test
    fun googleRedirectUnwrapperRejectsUntrustedOrNonWebTargets() {
        assertNull(googleRedirectTarget("https://example.com/url?q=https://genius.com/song-lyrics"))
        assertNull(googleRedirectTarget("https://www.google.com/url?q=javascript%3Aalert(1)"))
    }

    @Test
    fun sslErrorPageOverlayOnlyMatchesTheMainDocumentUrl() {
        assertTrue(
            isSameMainFrameUrl(
                "https://genius.com/Nordo-ya-denya-lyrics",
                "https://GENIUS.com:443/Nordo-ya-denya-lyrics/",
            ),
        )
        assertFalse(
            isSameMainFrameUrl(
                "https://genius.com/Nordo-ya-denya-lyrics",
                "https://genius.com/assets/app.js",
            ),
        )
    }
}
