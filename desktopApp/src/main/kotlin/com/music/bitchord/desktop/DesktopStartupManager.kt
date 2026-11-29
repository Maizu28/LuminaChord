package com.music.bitchord.desktop

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

internal data class DesktopStartupState(
    val openOnStartup: Boolean = false,
    val startMinimized: Boolean = false,
    val lastError: String? = null,
)

internal interface DesktopStartupBackend {
    val isSupported: Boolean
    fun currentExecutablePath(): String?
    fun readRegisteredCommand(): String?
    fun writeRegisteredCommand(command: String)
    fun clearRegisteredCommand()
}

internal object WindowsStartupBackend : DesktopStartupBackend {
    override val isSupported: Boolean get() = DesktopPlatform.isWindows

    override fun currentExecutablePath(): String? {
        if (!DesktopPlatform.isWindows) return null
        val processCmd = ProcessHandle.current().info().command().orElse(null)
        if (!processCmd.isNullOrBlank()) {
            val file = runCatching { File(processCmd).canonicalFile }.getOrElse { File(processCmd) }
            val lowerName = file.name.lowercase()
            if (file.isFile &&
                lowerName.endsWith(".exe") &&
                lowerName != "java.exe" &&
                lowerName != "javaw.exe" &&
                lowerName != "jpackage.exe"
            ) {
                return file.absolutePath
            }
        }
        val candidates = listOfNotNull(
            System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let { "$it\\Programs\\LuminaChord\\LuminaChord.exe" },
            System.getenv("ProgramFiles")?.takeIf(String::isNotBlank)?.let { "$it\\LuminaChord\\LuminaChord.exe" },
            System.getenv("ProgramFiles(x86)")?.takeIf(String::isNotBlank)?.let { "$it\\LuminaChord\\LuminaChord.exe" },
        )
        return candidates.firstOrNull { File(it).isFile }
    }

    override fun readRegisteredCommand(): String? {
        if (!DesktopPlatform.isWindows) return null
        return runCatching {
            if (!Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_VALUE_NAME)) {
                null
            } else {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_VALUE_NAME)
            }
        }.getOrNull()
    }

    override fun writeRegisteredCommand(command: String) {
        if (!DesktopPlatform.isWindows) return
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH)
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_VALUE_NAME, command)
        // Clear any Task Manager disabled state override so re-enabling in LuminaChord takes effect.
        runCatching {
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, STARTUP_APPROVED_RUN_PATH, RUN_VALUE_NAME)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, STARTUP_APPROVED_RUN_PATH, RUN_VALUE_NAME)
            }
        }
    }

    override fun clearRegisteredCommand() {
        if (!DesktopPlatform.isWindows) return
        if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_VALUE_NAME)) {
            Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_VALUE_NAME)
        }
    }

    internal const val RUN_REG_PATH = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    internal const val STARTUP_APPROVED_RUN_PATH =
        "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run"
    internal const val RUN_VALUE_NAME = "LuminaChord"
}

internal class DesktopStartupController(
    private val persistence: DesktopPersistence,
    private val backend: DesktopStartupBackend,
) {
    private val lock = Any()
    private val _state = MutableStateFlow(DesktopStartupState())
    val state: StateFlow<DesktopStartupState> = _state.asStateFlow()

    init {
        reconcileOnLaunch()
    }

    fun reconcileOnLaunch() = synchronized(lock) {
        val persistedOpenRaw = persistence.preferences.get(KEY_OPEN_ON_STARTUP, null)
        val persistedMinRaw = persistence.preferences.get(KEY_START_MINIMIZED, null)
        var openOnStartup = persistedOpenRaw?.toBooleanStrictOrNull() ?: false
        var startMinimized = persistedMinRaw?.toBooleanStrictOrNull() ?: false

        if (backend.isSupported) {
            val registered = backend.readRegisteredCommand()
            if (persistedOpenRaw == null && !registered.isNullOrBlank()) {
                openOnStartup = true
                persistence.saveBoolean(KEY_OPEN_ON_STARTUP, true)
                if (persistedMinRaw == null) {
                    startMinimized = commandHasMinimizedFlag(registered)
                    persistence.saveBoolean(KEY_START_MINIMIZED, startMinimized)
                }
                flushPrefs()
            } else if (openOnStartup) {
                val exePath = backend.currentExecutablePath()
                if (exePath != null) {
                    val expected = buildStartupCommand(exePath, startMinimized)
                    if (registered != expected) {
                        runCatching { backend.writeRegisteredCommand(expected) }
                            .onFailure { DesktopTrackLog.log("DesktopStartupManager: reconcile failed: ${it.message}") }
                    }
                }
            }
        }

        _state.value = DesktopStartupState(
            openOnStartup = openOnStartup,
            startMinimized = startMinimized,
            lastError = null,
        )
    }

    fun setOpenOnStartup(enabled: Boolean) = synchronized(lock) {
        persistence.saveBoolean(KEY_OPEN_ON_STARTUP, enabled)
        flushPrefs()
        val keepMinimized = _state.value.startMinimized
        val error = applyRegistryState(openOnStartup = enabled, startMinimized = keepMinimized)
        _state.value = DesktopStartupState(
            openOnStartup = enabled,
            startMinimized = keepMinimized,
            lastError = error,
        )
    }

    fun setStartMinimized(enabled: Boolean) = synchronized(lock) {
        persistence.saveBoolean(KEY_START_MINIMIZED, enabled)
        flushPrefs()
        val openOnStartup = _state.value.openOnStartup
        val error = if (openOnStartup) {
            applyRegistryState(openOnStartup = true, startMinimized = enabled)
        } else {
            null
        }
        _state.value = DesktopStartupState(
            openOnStartup = openOnStartup,
            startMinimized = enabled,
            lastError = error,
        )
    }

    private fun applyRegistryState(openOnStartup: Boolean, startMinimized: Boolean): String? {
        if (!backend.isSupported) return null
        return if (openOnStartup) {
            val exePath = backend.currentExecutablePath()
            if (exePath == null) {
                DesktopTrackLog.log("DesktopStartupManager: no packaged LuminaChord.exe path resolved")
                "LuminaChord.exe tidak ditemukan; pengaturan disimpan dan akan aktif pada build terpasang (.exe)."
            } else {
                val command = buildStartupCommand(exePath, startMinimized)
                runCatching { backend.writeRegisteredCommand(command) }
                    .fold(
                        onSuccess = {
                            DesktopTrackLog.log("DesktopStartupManager: registered startup command -> $command")
                            null
                        },
                        onFailure = { err ->
                            DesktopTrackLog.log("DesktopStartupManager: failed to register startup: ${err.message}")
                            "Gagal menulis pengaturan startup Windows: ${err.message ?: "unknown error"}"
                        },
                    )
            }
        } else {
            runCatching { backend.clearRegisteredCommand() }
                .fold(
                    onSuccess = {
                        DesktopTrackLog.log("DesktopStartupManager: cleared Windows startup entry")
                        null
                    },
                    onFailure = { err ->
                        DesktopTrackLog.log("DesktopStartupManager: failed to clear startup: ${err.message}")
                        "Gagal menghapus entri startup Windows: ${err.message ?: "unknown error"}"
                    },
                )
        }
    }

    private fun flushPrefs() {
        runCatching { persistence.preferences.flush() }
    }

    companion object {
        const val KEY_OPEN_ON_STARTUP = "startup_open_on_boot"
        const val KEY_START_MINIMIZED = "startup_minimized"
        const val ARG_MINIMIZED = "--minimized"
        private val MINIMIZED_FLAG_REGEX = Regex("""(?:^|\s)(--minimized|-m)(?:\s|$)""", RegexOption.IGNORE_CASE)

        fun buildStartupCommand(executablePath: String, startMinimized: Boolean): String {
            val cleanPath = executablePath.trim().trim('"')
            return if (startMinimized) "\"$cleanPath\" $ARG_MINIMIZED" else "\"$cleanPath\""
        }

        fun commandHasMinimizedFlag(command: String?): Boolean {
            if (command.isNullOrBlank()) return false
            return MINIMIZED_FLAG_REGEX.containsMatchIn(command)
        }

        fun hasMinimizedArg(args: Array<String>): Boolean =
            args.any { it.equals(ARG_MINIMIZED, ignoreCase = true) || it.equals("-m", ignoreCase = true) }
    }
}

/** Manages "Starts up" behavior (Windows login Run registry entry + background launch flag). */
internal object DesktopStartupManager {
    private val controller by lazy {
        DesktopStartupController(
            persistence = DesktopPersistence(),
            backend = WindowsStartupBackend,
        )
    }

    val state: StateFlow<DesktopStartupState> get() = controller.state

    fun reconcileOnLaunch() = controller.reconcileOnLaunch()

    fun setOpenOnStartup(enabled: Boolean) = controller.setOpenOnStartup(enabled)

    fun setStartMinimized(enabled: Boolean) = controller.setStartMinimized(enabled)

    fun hasMinimizedArg(args: Array<String>): Boolean = DesktopStartupController.hasMinimizedArg(args)
}
