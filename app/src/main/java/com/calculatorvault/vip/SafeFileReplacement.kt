package com.calculatorvault.vip

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Replace a completed temp file without deleting the old destination first. */
internal fun replaceFileSafely(temp: File, destination: File): Boolean {
    if (!temp.isFile) return false
    val parent = destination.parentFile ?: return false
    if (!parent.exists() && !parent.mkdirs()) return false
    if (temp.parentFile?.canonicalFile != parent.canonicalFile) return false
    return try {
        try {
            Files.move(temp.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    } catch (_: Exception) {
        false
    }
}
