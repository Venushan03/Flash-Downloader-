package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.venushanPrefs: DataStore<Preferences> by preferencesDataStore(name = "venushan_settings")

data class AppSettings(
    val darkMode: Boolean = true,
    val maxSegments: Int = 8,
    val maxConcurrentDownloads: Int = 3,
    val turboMode: Boolean = true,
    val speedLimitKbps: Int = 0, // 0 = Unlimited
    val ovenBellEnabled: Boolean = true,
    val clipboardAutoDetect: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val autoComputeSha256: Boolean = true,
    val exportToPublicDownloads: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val MAX_SEGMENTS = intPreferencesKey("max_segments")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val TURBO_MODE = booleanPreferencesKey("turbo_mode")
        val SPEED_LIMIT_KBPS = intPreferencesKey("speed_limit_kbps")
        val OVEN_BELL = booleanPreferencesKey("oven_bell")
        val CLIPBOARD_DETECT = booleanPreferencesKey("clipboard_detect")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val AUTO_SHA256 = booleanPreferencesKey("auto_sha256")
        val EXPORT_DOWNLOADS = booleanPreferencesKey("export_downloads")
    }

    val settingsFlow: Flow<AppSettings> = context.venushanPrefs.data.map { prefs ->
        AppSettings(
            darkMode = prefs[Keys.DARK_MODE] ?: true,
            maxSegments = prefs[Keys.MAX_SEGMENTS] ?: 8,
            maxConcurrentDownloads = prefs[Keys.MAX_CONCURRENT] ?: 3,
            turboMode = prefs[Keys.TURBO_MODE] ?: true,
            speedLimitKbps = prefs[Keys.SPEED_LIMIT_KBPS] ?: 0,
            ovenBellEnabled = prefs[Keys.OVEN_BELL] ?: true,
            clipboardAutoDetect = prefs[Keys.CLIPBOARD_DETECT] ?: true,
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: false,
            autoComputeSha256 = prefs[Keys.AUTO_SHA256] ?: true,
            exportToPublicDownloads = prefs[Keys.EXPORT_DOWNLOADS] ?: true
        )
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setMaxSegments(count: Int) {
        context.venushanPrefs.edit { it[Keys.MAX_SEGMENTS] = count.coerceIn(1, 32) }
    }

    suspend fun setMaxConcurrent(count: Int) {
        context.venushanPrefs.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 6) }
    }

    suspend fun setTurboMode(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.TURBO_MODE] = enabled }
    }

    suspend fun setSpeedLimitKbps(kbps: Int) {
        context.venushanPrefs.edit { it[Keys.SPEED_LIMIT_KBPS] = kbps.coerceAtLeast(0) }
    }

    suspend fun setOvenBellEnabled(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.OVEN_BELL] = enabled }
    }

    suspend fun setClipboardAutoDetect(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.CLIPBOARD_DETECT] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setAutoSha256(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.AUTO_SHA256] = enabled }
    }

    suspend fun setExportToPublicDownloads(enabled: Boolean) {
        context.venushanPrefs.edit { it[Keys.EXPORT_DOWNLOADS] = enabled }
    }
}
