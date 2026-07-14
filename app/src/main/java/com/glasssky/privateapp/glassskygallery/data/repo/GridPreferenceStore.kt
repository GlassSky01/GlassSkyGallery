package com.glasssky.privateapp.glassskygallery.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "grid_prefs")

class GridPreferenceStore(private val context: Context) {
    private val imageColumnsKey = intPreferencesKey("image_columns")
    private val classificationCollapsedGroupIdsKey = stringSetPreferencesKey("classification_collapsed_group_ids")
    private val tagManagementCollapsedGroupIdsKey = stringSetPreferencesKey("tag_management_collapsed_group_ids")

    val imageColumns: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[imageColumnsKey] ?: 4).coerceIn(2, 8)
    }

    val classificationCollapsedGroupIds: Flow<Set<Long>> = context.dataStore.data.map { preferences ->
        preferences[classificationCollapsedGroupIdsKey].orEmpty().mapNotNullTo(linkedSetOf(), String::toLongOrNull)
    }

    val tagManagementCollapsedGroupIds: Flow<Set<Long>> = context.dataStore.data.map { preferences ->
        preferences[tagManagementCollapsedGroupIdsKey].orEmpty().mapNotNullTo(linkedSetOf(), String::toLongOrNull)
    }

    suspend fun updateImageColumns(value: Int) {
        context.dataStore.edit { preferences ->
            preferences[imageColumnsKey] = value.coerceIn(2, 8)
        }
    }

    suspend fun updateClassificationCollapsedGroupIds(groupIds: Set<Long>) {
        context.dataStore.edit { preferences ->
            preferences[classificationCollapsedGroupIdsKey] = groupIds.mapTo(linkedSetOf(), Long::toString)
        }
    }

    suspend fun updateTagManagementCollapsedGroupIds(groupIds: Set<Long>) {
        context.dataStore.edit { preferences ->
            preferences[tagManagementCollapsedGroupIdsKey] = groupIds.mapTo(linkedSetOf(), Long::toString)
        }
    }
}
