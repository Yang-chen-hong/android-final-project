package com.example.campusinspection.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.inspectorDataStore by preferencesDataStore(name = "inspector_prefs")

/** 用 Preferences DataStore 记住巡检员姓名，重启后仍能读取。 */
class InspectorPrefs(private val context: Context) {
    private val nameKey = stringPreferencesKey("inspector_name")

    val name: Flow<String> = context.inspectorDataStore.data.map { it[nameKey] ?: "" }

    suspend fun save(name: String) {
        context.inspectorDataStore.edit { it[nameKey] = name }
    }
}
