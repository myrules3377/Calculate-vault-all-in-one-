package com.calculatorvault.vip

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoVaultTest {
    @Test
    fun acceptsImageMimeTypes() {
        assertTrue(isSupportedPhotoMimeType("image/jpeg"))
        assertTrue(isSupportedPhotoMimeType("image/png"))
        assertTrue(isSupportedPhotoMimeType("IMAGE/WEBP"))
    }

    @Test
    fun rejectsNonImageAndMissingMimeTypes() {
        assertFalse(isSupportedPhotoMimeType("video/mp4"))
        assertFalse(isSupportedPhotoMimeType("application/pdf"))
        assertFalse(isSupportedPhotoMimeType(null))
        assertFalse(isSupportedPhotoMimeType(""))
    }
}
