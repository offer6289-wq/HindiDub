package com.hindidub.app.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlHelperTest {

    @Test
    fun extractsVideoIdFromCommonFormats() {
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("https://youtube.com/shorts/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlHelper.extractVideoId("youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun rejectsInvalidOrNonYouTubeUrls() {
        assertFalse(YouTubeUrlHelper.isValidYouTubeUrl(""))
        assertFalse(YouTubeUrlHelper.isValidYouTubeUrl("https://vimeo.com/123456789"))
        assertFalse(YouTubeUrlHelper.isValidYouTubeUrl("https://youtube.com/watch?v=short"))
        assertNull(YouTubeUrlHelper.normalizeWatchUrl("not a url"))
    }

    @Test
    fun normalizesToCanonicalWatchUrl() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeUrlHelper.normalizeWatchUrl("https://youtu.be/dQw4w9WgXcQ")
        )
        assertTrue(YouTubeUrlHelper.isValidYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
    }
}
