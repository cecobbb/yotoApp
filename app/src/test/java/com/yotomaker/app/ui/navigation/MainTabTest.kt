package com.yotomaker.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class MainTabTest {

    @Test
    fun `MainTab entries expose expected routes and Bulgarian labels in order`() {
        val actual = MainTab.entries.map { it.name to (it.route to it.label) }
        val expected = listOf(
            "CLONE" to ("clone" to "Копирай"),
            "VAULT" to ("vault" to "Библиотека"),
            "CREATE" to ("create" to "Създай"),
            "INSPECTOR" to ("inspector" to "Инспектор"),
        )
        assertEquals(expected, actual)
    }
}
