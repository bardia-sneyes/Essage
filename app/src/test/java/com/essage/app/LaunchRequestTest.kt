package com.essage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchRequestTest {
    @Test
    fun prefersResolvedConcreteType() {
        assertEquals("image/png", LaunchRequest.mediaType("image/png", "image/*"))
    }

    @Test
    fun fallsBackToIntentType() {
        assertEquals("video/3gpp", LaunchRequest.mediaType(null, "video/3gpp"))
    }

    @Test
    fun guessesFromWildcardFamily() {
        assertEquals("image/jpeg", LaunchRequest.mediaType(null, "image/*"))
        assertEquals("video/mp4", LaunchRequest.mediaType(null, "video/*"))
    }

    @Test
    fun dropsNonMedia() {
        assertNull(LaunchRequest.mediaType("application/pdf", "*/*"))
        assertNull(LaunchRequest.mediaType(null, null))
    }

    @Test
    fun acceptsOtherAppsContentUris() {
        assertTrue(LaunchRequest.isShareable("content", "com.android.providers.media.documents", "com.essage.app"))
        assertTrue(LaunchRequest.isShareable("CONTENT", "media", "com.essage.app"))
    }

    @Test
    fun rejectsFileUrisAndMissingParts() {
        assertFalse(LaunchRequest.isShareable("file", null, "com.essage.app"))
        assertFalse(LaunchRequest.isShareable("file", "com.example", "com.essage.app"))
        assertFalse(LaunchRequest.isShareable(null, "media", "com.essage.app"))
        assertFalse(LaunchRequest.isShareable("content", null, "com.essage.app"))
    }

    @Test
    fun rejectsEssagesOwnProviders() {
        assertFalse(LaunchRequest.isShareable("content", "com.essage.app.files", "com.essage.app"))
        assertFalse(LaunchRequest.isShareable("content", "com.essage.app", "com.essage.app"))
        assertFalse(LaunchRequest.isShareable("content", "0@com.essage.app.files", "com.essage.app"))
        assertTrue(LaunchRequest.isShareable("content", "com.essage.appx", "com.essage.app"))
    }
}
