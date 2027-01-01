package com.taskmind.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {

    private val screen: String by lazy {
        val rel = "ui/settings/SettingsScreen.kt"
        val override = System.getProperty("taskmind.sourceRoot")?.let { File(it, rel) }
        val file = override?.takeIf { it.isFile }
            ?: generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
                .flatMap { sequenceOf(File(it, "src/main/java/com/taskmind/$rel"), File(it, "app/src/main/java/com/taskmind/$rel")) }
                .first { it.isFile }
        file.readText()
    }

    @Test
    fun `every block a search can open is on the settings screen, and every block can be found`() {
        val onScreen = Regex("anchor\\(\"([a-z_]+)\"\\)").findAll(screen).map { it.groupValues[1] }.toSet()
        assertEquals(onScreen, SettingsCatalog.entries.map { it.anchor }.toSet())
    }

    @Test
    fun `every result names a page that shows its block`() {
        SettingsCatalog.entries.forEach { entry ->
            val start = screen.indexOf("SettingsPage.${entry.page} ->")
            assertTrue("no page ${entry.page}", start >= 0)
            val next = screen.indexOf("SettingsPage.", start + 13).takeIf { it >= 0 } ?: screen.length
            assertTrue("${entry.title} is not on ${entry.page}", screen.substring(start, next).contains("anchor(\"${entry.anchor}\")"))
        }
    }

    @Test
    fun `plain words find the setting`() {
        fun first(q: String) = SettingsCatalog.search(q).first().title
        assertEquals("Swipe on a task", first("swipe"))
        assertEquals("Lock the app", first("fingerprint"))
        assertEquals("AI provider and key", first("api key"))
        assertEquals("Export and restore", first("JSON"))
        assertEquals("Colour, text size and theme", first("dark"))
        assertEquals(emptyList<SettingsCatalog.Entry>(), SettingsCatalog.search("zzz"))
        assertEquals(emptyList<SettingsCatalog.Entry>(), SettingsCatalog.search("  "))
    }
}
