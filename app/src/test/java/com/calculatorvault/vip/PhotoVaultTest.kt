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
    fun largePhotosAreSampledToMemorySafeDimensions() {
        assertTrue(calculatePhotoSampleSize(12000, 8000, 2048) >= 4)
        assertTrue(calculatePhotoSampleSize(4000, 3000, 640) >= 4)
        assertTrue(calculatePhotoSampleSize(800, 600, 2048) == 1)
    }

    @Test
    fun invalidPhotoDimensionsUseSafeDefaultSample() {
        assertTrue(calculatePhotoSampleSize(0, 4000, 640) == 1)
        assertTrue(calculatePhotoSampleSize(4000, 0, 640) == 1)
    }

    @Test
    fun rejectsNonImageAndMissingMimeTypes() {
        assertFalse(isSupportedPhotoMimeType("video/mp4"))
        assertFalse(isSupportedPhotoMimeType("application/pdf"))
        assertFalse(isSupportedPhotoMimeType(null))
        assertFalse(isSupportedPhotoMimeType(""))
    }
}
