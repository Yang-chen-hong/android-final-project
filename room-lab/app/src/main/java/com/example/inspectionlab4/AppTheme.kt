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
    // 默认浅色：Figma 交付稿为浅色主题；若默认「跟随系统」，系统处于深色模式的设备（如本机模拟器）
    // 首次打开会整页变暗，与设计稿不符。用户仍可在设置里切到深色或跟随系统。
    fun observe(context: Context): Flow<ThemeMode> = context.appearanceSettings.data.map { preferences ->
        runCatching { ThemeMode.valueOf(preferences[THEME_KEY] ?: ThemeMode.LIGHT.name) }
            .getOrDefault(ThemeMode.LIGHT)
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
    /** 默认浅色（与 Figma 一致）；深色/跟随系统需用户在设置里显式选择。 */
    var mode by mutableStateOf(ThemeMode.LIGHT)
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
