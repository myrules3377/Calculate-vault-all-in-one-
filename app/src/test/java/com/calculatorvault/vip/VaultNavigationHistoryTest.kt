package com.calculatorvault.vip

import org.junit.Assert.assertEquals
import org.junit.Test

class VaultNavigationHistoryTest {
    @Test fun opensHomeAfterCalculatorAndReturnsToCalculator() {
        val history = VaultNavigationHistory()

        assertEquals(Page.HOME, history.navigate(Page.HOME))
        assertEquals(listOf(Page.CALCULATOR, Page.HOME), history.snapshot())
        assertEquals(Page.CALCULATOR, history.back())
    }

    @Test fun featureNavigationPreservesBackHistory() {
        val history = VaultNavigationHistory()
        history.navigate(Page.HOME)

        assertEquals(Page.PHOTOS, history.navigate(Page.PHOTOS))
        assertEquals(Page.VIDEOS, history.navigate(Page.VIDEOS))
        assertEquals(Page.PHOTOS, history.back())
        assertEquals(Page.HOME, history.back())
    }

    @Test fun selectingHomeResetsFeatureHistory() {
        val history = VaultNavigationHistory()
        history.navigate(Page.HOME)
        history.navigate(Page.PHOTOS)
        history.navigate(Page.SETTINGS)

        assertEquals(Page.HOME, history.navigate(Page.HOME))
        assertEquals(listOf(Page.CALCULATOR, Page.HOME), history.snapshot())
    }

    @Test fun pinAndCalculatorCannotBeOpenedAsVaultDestinations() {
        val history = VaultNavigationHistory()
        history.navigate(Page.HOME)

        assertEquals(Page.HOME, history.navigate(Page.PIN))
        assertEquals(Page.HOME, history.navigate(Page.CALCULATOR))
        assertEquals(listOf(Page.CALCULATOR, Page.HOME), history.snapshot())
    }

    @Test fun resetAlwaysClearsPrivateNavigationHistory() {
        val history = VaultNavigationHistory()
        history.navigate(Page.HOME)
        history.navigate(Page.SECURITY)
        history.navigate(Page.SETTINGS)

        assertEquals(Page.CALCULATOR, history.reset())
        assertEquals(listOf(Page.CALCULATOR), history.snapshot())
    }
}
