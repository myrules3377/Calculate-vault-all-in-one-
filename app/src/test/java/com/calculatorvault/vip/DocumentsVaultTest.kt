package com.calculatorvault.vip

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentsVaultTest {
    @Test
    fun acceptsCommonDocumentMimeTypes() {
        assertTrue(isSupportedDocumentMimeType("application/pdf"))
        assertTrue(isSupportedDocumentMimeType("application/msword"))
        assertTrue(isSupportedDocumentMimeType("text/plain"))
        assertTrue(isSupportedDocumentMimeType("image/jpeg"))
    }

    @Test
    fun rejectsMissingAndGenericMimeTypes() {
        assertFalse(isSupportedDocumentMimeType(null))
        assertFalse(isSupportedDocumentMimeType(""))
        assertFalse(isSupportedDocumentMimeType("application/octet-stream"))
        assertFalse(isSupportedDocumentMimeType("video/mp4"))
    }
}
