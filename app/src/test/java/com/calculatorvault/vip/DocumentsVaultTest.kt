package com.calculatorvault.vip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentsVaultTest {
    @Test
    fun acceptsCommonDocumentAndMediaMimeTypes() {
        assertTrue(isSupportedDocumentMimeType("application/pdf"))
        assertTrue(isSupportedDocumentMimeType("application/msword"))
        assertTrue(isSupportedDocumentMimeType("application/octet-stream"))
        assertTrue(isSupportedDocumentMimeType("text/plain"))
        assertTrue(isSupportedDocumentMimeType("image/jpeg"))
        assertTrue(isSupportedDocumentMimeType("audio/mpeg"))
        assertTrue(isSupportedDocumentMimeType("video/mp4"))
    }

    @Test
    fun rejectsMissingAndInvalidMimeTypes() {
        assertFalse(isSupportedDocumentMimeType(null))
        assertFalse(isSupportedDocumentMimeType(""))
        assertFalse(isSupportedDocumentMimeType("unknown"))
    }

    @Test
    fun mapsFortyPlusCommonFileExtensionsToMimeTypes() {
        val extensions = listOf(
            "pdf", "doc", "docx", "dotx", "docm", "xls", "xlsx", "xlsm",
            "ppt", "pptx", "ppsx", "rtf", "odt", "ods", "odp", "txt", "log",
            "md", "markdown", "csv", "tsv", "html", "htm", "xml", "json",
            "epub", "mobi", "azw", "azw3", "zip", "rar", "7z", "tar", "gz",
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "mp3", "wav",
            "m4a", "aac", "ogg", "flac", "opus", "wma", "mp4", "mkv", "mov", "webm"
        )
        extensions.forEach { extension ->
            assertTrue("$extension should have a MIME mapping",
                documentMimeType("sample.$extension") != "application/octet-stream")
        }
        assertEquals("application/octet-stream", documentMimeType("sample.unknownext"))
    }
}
