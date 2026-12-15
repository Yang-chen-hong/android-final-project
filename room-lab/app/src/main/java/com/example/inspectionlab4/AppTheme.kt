package com.example.inspectionlab4

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 主题模式：与 Figma `SettingsSheet.tsx` 的三个选项一致。 */
enum class ThemeMode { LIGHT, DARK, SYSTEM }

private val Context.appearanceSettings by preferencesDataStore(name = "appearance_settings")
private val THEME_KEY = stringPreferencesKey("theme_mode")

object ThemeStore {
    fun observe(context: Context): Flow<ThemeMode> = context.appearanceSettings.data.map { preferences ->
        runCatching { ThemeMode.valueOf(preferences[THEME_KEY] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    suspend fun save(context: Context, mode: ThemeMode) {
        context.appearanceSettings.edit { preferences -> preferences[THEME_KEY] = mode.name }
    }
}

/**
 * 全局外观状态。
 *
 * [AppColors] 的所有取值都是基于 [dark] 的 getter，因此读它们的组合会在切换主题时自动重组。
 */
object AppTheme {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
        internal set
    var systemDark by mutableStateOf(false)
        internal set

    val dark: Boolean
        get() = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> systemDark
        }
}
