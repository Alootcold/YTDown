package com.ytdown.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ytdown.app.BuildConfig
import com.ytdown.app.data.model.AppSettings
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.QualityPreference
import com.ytdown.app.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "ytdown_settings")

/**
 * 应用设置持久化（DataStore Preferences）。
 */
class SettingsStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PREDICTIVE_BACK = booleanPreferencesKey("predictive_back_enabled")
        val AUTO_ENGINE_UPDATE = booleanPreferencesKey("auto_engine_update_enabled")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val DEFAULT_FORMAT = stringPreferencesKey("default_format")
        val ENGINE_MANIFEST_URL = stringPreferencesKey("engine_manifest_url")
        val ENGINE_VERSION = stringPreferencesKey("engine_installed_version")
        val LAST_ENGINE_CHECK = longPreferencesKey("last_engine_check_at")
        val PO_TOKEN = stringPreferencesKey("youtube_po_token")

    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { throwable ->
            if (throwable is IOException) emit(emptyPreferences()) else throw throwable
        }
        .map { prefs -> prefs.toSettings() }
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.THEME_MODE] = mode.name }

    suspend fun setPredictiveBackEnabled(enabled: Boolean) =
        edit { it[Keys.PREDICTIVE_BACK] = enabled }

    suspend fun setAutoEngineUpdateEnabled(enabled: Boolean) =
        edit { it[Keys.AUTO_ENGINE_UPDATE] = enabled }

    suspend fun setDefaultQuality(quality: QualityPreference) =
        edit { it[Keys.DEFAULT_QUALITY] = quality.name }

    suspend fun setDefaultFormat(format: DownloadFormat) =
        edit { it[Keys.DEFAULT_FORMAT] = format.name }

    suspend fun setEngineManifestUrl(url: String) =
        edit { it[Keys.ENGINE_MANIFEST_URL] = url }

    suspend fun setEngineInstalledVersion(version: String?) = edit { prefs ->
        if (version == null) prefs.remove(Keys.ENGINE_VERSION) else prefs[Keys.ENGINE_VERSION] = version
    }

    suspend fun setLastEngineCheckAt(timestamp: Long) =
        edit { it[Keys.LAST_ENGINE_CHECK] = timestamp }

    /** 保存 YouTube PO Token（空串 = 不使用）。 */
    suspend fun setPoToken(token: String) =
        edit { it[Keys.PO_TOKEN] = token.trim() }



    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.settingsDataStore.edit { prefs -> block(prefs) }
    }

    private fun Preferences.toSettings(): AppSettings {
        val theme = this[Keys.THEME_MODE]
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: ThemeMode.SYSTEM
        val quality = this[Keys.DEFAULT_QUALITY]
            ?.let { name -> QualityPreference.entries.firstOrNull { it.name == name } }
            ?: QualityPreference.BEST
        val format = this[Keys.DEFAULT_FORMAT]
            ?.let { name -> DownloadFormat.entries.firstOrNull { it.name == name } }
            ?: DownloadFormat.VIDEO_WITH_AUDIO
        return AppSettings(
            themeMode = theme,
            predictiveBackEnabled = this[Keys.PREDICTIVE_BACK] ?: true,
            autoEngineUpdateEnabled = this[Keys.AUTO_ENGINE_UPDATE] ?: true,
            defaultQuality = quality,
            defaultFormat = format,
            engineManifestUrl = this[Keys.ENGINE_MANIFEST_URL] ?: BuildConfig.ENGINE_MANIFEST_URL,
            engineInstalledVersion = this[Keys.ENGINE_VERSION],
            lastEngineCheckAt = this[Keys.LAST_ENGINE_CHECK] ?: 0L,
            poToken = this[Keys.PO_TOKEN] ?: "",

        )
    }
}
