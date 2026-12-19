package com.calculatorvault.vip

/**
 * Small, deterministic navigation history for the private area.
 * PIN is intentionally not pushed into this history: leaving the PIN
 * screen always returns to the calculator, while a successful unlock
 * creates a fresh Calculator -> Home history.
 */
internal class VaultNavigationHistory(initialRoutes: List<Page> = listOf(Page.CALCULATOR)) {
    private val routes = mutableListOf<Page>().apply {
        addAll(initialRoutes.filter { it != Page.PIN }.ifEmpty { listOf(Page.CALCULATOR) })
    }

    val current: Page
        get() = routes.last()

    fun navigate(destination: Page): Page {
        if (destination == Page.CALCULATOR || destination == Page.PIN) return current
        if (destination == Page.HOME) {
            routes.clear()
            routes.add(Page.CALCULATOR)
            routes.add(Page.HOME)
        } else if (current != destination) {
            routes.add(destination)
        }
        return current
    }

    fun back(): Page {
        if (routes.size > 1) routes.removeAt(routes.lastIndex)
        return current
    }

    fun reset(): Page {
        routes.clear()
        routes.add(Page.CALCULATOR)
        return current
    }

    fun snapshot(): List<Page> = routes.toList()
}
