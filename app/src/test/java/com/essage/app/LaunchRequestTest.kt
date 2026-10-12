package com.essage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
