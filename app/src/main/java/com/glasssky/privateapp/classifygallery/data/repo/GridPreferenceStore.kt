package com.glasssky.privateapp.classifygallery.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "grid_prefs")

class GridPreferenceStore(private val context: Context) {
    private val imageColumnsKey = intPreferencesKey("image_columns")

    val imageColumns: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[imageColumnsKey] ?: 4).coerceIn(2, 8)
    }

    suspend fun updateImageColumns(value: Int) {
        context.dataStore.edit { preferences ->
            preferences[imageColumnsKey] = value.coerceIn(2, 8)
        }
    }
}
