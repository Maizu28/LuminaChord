package com.music.bitchord.desktop

import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopStartupTest {

    private class FakeStartupBackend(
        override val isSupported: Boolean = true,
        var exePath: String? = "C:\\Users\\test\\AppData\\Local\\Programs\\LuminaChord\\LuminaChord.exe",
        var registryValue: String? = null,
    ) : DesktopStartupBackend {
        override fun currentExecutablePath(): String? = exePath
        override fun readRegisteredCommand(): String? = registryValue
        override fun writeRegisteredCommand(command: String) {
            registryValue = command
        }

        override fun clearRegisteredCommand() {
            registryValue = null
        }
    }

    private fun isolatedPersistence(tag: String): DesktopPersistence =
        DesktopPersistence(Preferences.userRoot().node("com.music.bitchord.test.startup.$tag.${UUID.randomUUID()}"))

    @Test
    fun buildAndParseStartupCommandHandlesQuotesAndFlags() {
        val exe = "C:\\Program Files\\LuminaChord\\LuminaChord.exe"
        assertEquals(
            "\"$exe\"",
            DesktopStartupController.buildStartupCommand(exe, startMinimized = false),
        )
        assertEquals(
            "\"$exe\" --minimized",
            DesktopStartupController.buildStartupCommand(exe, startMinimized = true),
        )
        assertTrue(DesktopStartupController.commandHasMinimizedFlag("\"$exe\" --minimized"))
        assertTrue(DesktopStartupController.commandHasMinimizedFlag("\"$exe\" -m"))
        assertFalse(DesktopStartupController.commandHasMinimizedFlag("\"$exe\""))
        assertTrue(DesktopStartupController.hasMinimizedArg(arrayOf("--minimized")))
        assertTrue(DesktopStartupController.hasMinimizedArg(arrayOf("--foo", "-m")))
        assertFalse(DesktopStartupController.hasMinimizedArg(emptyArray()))
    }

    @Test
    fun togglingStartupAndMinimizedSynchronizesRegistryCommand() {
        val persistence = isolatedPersistence("toggle")
        try {
            val backend = FakeStartupBackend()
            val controller = DesktopStartupController(persistence, backend)

            assertFalse(controller.state.value.openOnStartup)
            assertFalse(controller.state.value.startMinimized)
            assertNull(backend.registryValue)

            // Enable auto-startup without minimized
            controller.setOpenOnStartup(true)
            assertTrue(controller.state.value.openOnStartup)
            assertEquals("\"${backend.exePath}\"", backend.registryValue)

            // Enable minimized while startup is on -> updates registry value immediately
            controller.setStartMinimized(true)
            assertTrue(controller.state.value.startMinimized)
            assertEquals("\"${backend.exePath}\" --minimized", backend.registryValue)

            // Disable startup -> deletes registry entry, preserves startMinimized preference
            controller.setOpenOnStartup(false)
            assertFalse(controller.state.value.openOnStartup)
            assertTrue(controller.state.value.startMinimized)
            assertNull(backend.registryValue)

            // Re-enable startup -> restores --minimized command
            controller.setOpenOnStartup(true)
            assertEquals("\"${backend.exePath}\" --minimized", backend.registryValue)
        } finally {
            runCatching { persistence.preferences.removeNode() }
        }
    }

    @Test
    fun reconcileUpdatesRegistryWhenExecutablePathMoves() {
        val persistence = isolatedPersistence("reconcile")
        try {
            persistence.saveBoolean(DesktopStartupController.KEY_OPEN_ON_STARTUP, true)
            persistence.saveBoolean(DesktopStartupController.KEY_START_MINIMIZED, true)
            val backend = FakeStartupBackend(
                exePath = "D:\\Apps\\LuminaChord-v1.10.1.exe",
                registryValue = "\"C:\\OldPath\\LuminaChord.exe\" --minimized",
            )
            val controller = DesktopStartupController(persistence, backend)
            controller.reconcileOnLaunch()
            assertEquals("\"D:\\Apps\\LuminaChord-v1.10.1.exe\" --minimized", backend.registryValue)
        } finally {
            runCatching { persistence.preferences.removeNode() }
        }
    }
}
