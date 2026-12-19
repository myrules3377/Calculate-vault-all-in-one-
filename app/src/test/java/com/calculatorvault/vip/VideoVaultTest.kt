package com.calculatorvault.vip

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoVaultTest {
    @Test
    fun acceptsVideoMimeTypes() {
        assertTrue(isSupportedVideoMimeType("video/mp4"))
        assertTrue(isSupportedVideoMimeType("video/webm"))
        assertTrue(isSupportedVideoMimeType("VIDEO/3GPP"))
    }

    @Test
    fun rejectsNonVideoAndMissingMimeTypes() {
        assertFalse(isSupportedVideoMimeType("image/jpeg"))
        assertFalse(isSupportedVideoMimeType("application/pdf"))
        assertFalse(isSupportedVideoMimeType(null))
        assertFalse(isSupportedVideoMimeType(""))
    }
}
