package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedFilesTest {
    @Test
    fun addsExtensionFromType() {
        assertEquals("IMG_1.jpg", SharedFiles.fileName("IMG_1", "image/jpeg"))
        assertEquals("attachment.mp4", SharedFiles.fileName(null, "video/mp4"))
        assertEquals("contact.vcf", SharedFiles.fileName("contact", "text/x-vcard"))
    }

    @Test
    fun keepsExistingExtension() {
        assertEquals("photo.jpg", SharedFiles.fileName("photo.jpg", "image/jpeg"))
        assertEquals("image.jpeg", SharedFiles.fileName("image.jpeg", "image/jpeg"))
    }

    @Test
    fun stripsPathsAndUnsafeCharacters() {
        assertEquals("my_photo.png", SharedFiles.fileName("../../my photo.png", "image/png"))
        assertEquals("attachment", SharedFiles.fileName("///", "application/x-unknown"))
    }

    @Test
    fun ignoresTypeParameters() {
        assertEquals("card.vcf", SharedFiles.fileName("card", "text/x-vcard; charset=utf-8"))
    }
}
