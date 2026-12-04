package com.ytdown.app.data.local

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ytdown.app.data.model.GlassParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

private val Context.glassDataStore: DataStore<Preferences> by preferencesDataStore(name = "ytdown_glass")

/**
 * 玻璃材质参数存储。
 *
 * **内存态 + 磁盘态双层**：
 * - 内存态（[params]）是运行时唯一真相，滑杆拖动时**零延迟**回灌到底栏；
 * - 磁盘态（DataStore）只是持久化副本，冷启动时读回来覆盖内存态。
 *
 * 与 [SettingsStore] 分开存放：调参面板是高频写入的实验性参数，
 * 不该和应用设置混在一张表里互相影响。
 */
class GlassParamsStore(private val context: Context) {

    private object Keys {
        val CORNER_RADIUS = floatPreferencesKey("corner_radius")
        val BLUR_RADIUS = floatPreferencesKey("blur_radius")
        val REFRACTION_HEIGHT = floatPreferencesKey("refraction_height")
        val REFRACTION_AMOUNT = floatPreferencesKey("refraction_amount")
        val CHROMATIC_ABERRATION = floatPreferencesKey("chromatic_aberration")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _params = MutableStateFlow(GlassParams.Default)

    /** 运行时参数（内存态，滑杆拖动即时生效）。 */
    val params: StateFlow<GlassParams> = _params.asStateFlow()

    init {
        scope.launch {
            val restored = context.glassDataStore.data
                .catch { throwable ->
                    if (throwable is IOException) emit(emptyPreferences()) else throw throwable
                }
                .map { prefs -> prefs.toParams() }
                .first()
            _params.value = restored
        }
    }

    /** 更新参数：先改内存态（立即生效），再异步落盘。 */
    fun setParams(params: GlassParams) {
        _params.value = params
        scope.launch { persist(params) }
    }

    /** 恢复官方默认值。 */
    fun reset() {
        setParams(GlassParams.Default)
        scope.launch { context.glassDataStore.edit { prefs -> prefs.clear() } }
    }

    private suspend fun persist(params: GlassParams) {
        context.glassDataStore.edit { prefs ->
            prefs[Keys.CORNER_RADIUS] = params.cornerRadius.value
            prefs[Keys.BLUR_RADIUS] = params.blurRadius.value
            prefs[Keys.REFRACTION_HEIGHT] = params.refractionHeight.value
            prefs[Keys.REFRACTION_AMOUNT] = params.refractionAmount.value
            prefs[Keys.CHROMATIC_ABERRATION] = params.chromaticAberration
        }
    }

    private fun Preferences.toParams(): GlassParams = GlassParams(
        cornerRadius = (this[Keys.CORNER_RADIUS] ?: 27f).dp,
        blurRadius = (this[Keys.BLUR_RADIUS] ?: 10f).dp,
        refractionHeight = (this[Keys.REFRACTION_HEIGHT] ?: 12f).dp,
        refractionAmount = (this[Keys.REFRACTION_AMOUNT] ?: 18f).dp,
        chromaticAberration = this[Keys.CHROMATIC_ABERRATION] ?: 1.0f,
    )
}
