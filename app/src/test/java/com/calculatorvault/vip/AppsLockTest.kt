package com.calculatorvault.vip

import org.junit.Assert.assertEquals
import org.junit.Test

class AppsLockTest {
    @Test
    fun selectingPackageAddsItWithoutChangingOtherSelections() {
        assertEquals(
            setOf("com.example.mail", "com.example.maps"),
            updateSelectedPackages(setOf("com.example.mail"), "com.example.maps", true)
        )
    }

    @Test
    fun unselectingPackageRemovesOnlyThatPackage() {
        assertEquals(
            setOf("com.example.mail"),
            updateSelectedPackages(setOf("com.example.mail", "com.example.maps"), "com.example.maps", false)
        )
    }

    @Test
    fun selectionDoesNotMutateOriginalSet() {
        val original = setOf("com.example.mail")
        updateSelectedPackages(original, "com.example.maps", true)
        assertEquals(setOf("com.example.mail"), original)
    }
}
