package com.codegeasse1.hikariadblock.desktop.data

import com.codegeasse1.hikariadblock.desktop.engine.DesktopFilterEngine
import com.codegeasse1.hikariadblock.desktop.model.PersistentState
import com.codegeasse1.hikariadblock.desktop.model.SettingsBackup
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists Hikari AdBlock Desktop configuration, filter lists, custom rules,
 * domain lists, and lifetime counters as human-readable JSON in the OS app-data folder.
 */
class DesktopStore(
    val dataDir: File
) {
    private val stateFile = File(dataDir, "state.json")
    val filterCacheDir = File(dataDir, "filters")

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        dataDir.mkdirs()
        filterCacheDir.mkdirs()
    }

    fun loadState(): PersistentState {
        if (!stateFile.exists()) {
            return PersistentState(filterLists = DesktopFilterEngine.DEFAULT_FILTER_LISTS)
        }
        return try {
            val raw = stateFile.readText()
            val parsed = json.decodeFromString<PersistentState>(raw)
            val lists = if (parsed.filterLists.isEmpty()) {
                DesktopFilterEngine.DEFAULT_FILTER_LISTS
            } else {
                parsed.filterLists
            }
            // Migrate v1.0.x settings on Windows to zero-admin WINDOWS_PROXY + Spanish
            val isLegacy = !raw.contains("\"schemaVersion\"") || parsed.settings.schemaVersion < 2
            val migratedSettings = if (isLegacy) {
                parsed.settings.copy(
                    schemaVersion = 2,
                    protectionMode = com.codegeasse1.hikariadblock.desktop.model.ProtectionMode.WINDOWS_PROXY,
                    language = com.codegeasse1.hikariadblock.desktop.model.AppLanguage.ES
                )
            } else {
                parsed.settings
            }
            val result = parsed.copy(settings = migratedSettings, filterLists = lists)
            if (isLegacy) saveState(result)
            result
        } catch (_: Exception) {
            PersistentState(filterLists = DesktopFilterEngine.DEFAULT_FILTER_LISTS)
        }
    }

    @Synchronized
    fun saveState(state: PersistentState) {
        try {
            val tmp = File(dataDir, "state.json.tmp")
            tmp.writeText(json.encodeToString(state))
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun exportBackupJson(state: PersistentState): String {
        val backup = SettingsBackup(
            settings = state.settings,
            filterLists = state.filterLists,
            customRules = state.customRules,
            whitelist = state.whitelist,
            blocklist = state.blocklist
        )
        return json.encodeToString(backup)
    }

    fun parseBackupJson(rawJson: String): Result<SettingsBackup> {
        return try {
            Result.success(json.decodeFromString<SettingsBackup>(rawJson))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
