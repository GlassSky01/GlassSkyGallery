package com.glasssky.privateapp.glassskygallery.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "grid_prefs")

enum class MediaSortField(val label: String) {
    CreatedTime("创建时间"),
    SavedTime("保存时间"),
    ModifiedTime("修改时间"),
    Name("名称"),
    FileSize("文件大小"),
}

enum class MediaSortDirection {
    Ascending,
    Descending,
}

data class MediaSortPreference(
    val field: MediaSortField = MediaSortField.ModifiedTime,
    val direction: MediaSortDirection = MediaSortDirection.Descending,
)

class GridPreferenceStore(private val context: Context) {
    private val imageColumnsKey = intPreferencesKey("image_columns")
    private val mediaSortFieldKey = stringPreferencesKey("media_sort_field")
    private val mediaSortDirectionKey = stringPreferencesKey("media_sort_direction")
    private val classificationCollapsedGroupIdsKey = stringSetPreferencesKey("classification_collapsed_group_ids")
    private val tagManagementCollapsedGroupIdsKey = stringSetPreferencesKey("tag_management_collapsed_group_ids")

    val imageColumns: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[imageColumnsKey] ?: 4).coerceIn(2, 8)
    }

    val mediaSortPreference: Flow<MediaSortPreference> = context.dataStore.data.map { preferences ->
        MediaSortPreference(
            field = preferences[mediaSortFieldKey]
                ?.let { value -> runCatching { MediaSortField.valueOf(value) }.getOrNull() }
                ?: MediaSortField.ModifiedTime,
            direction = preferences[mediaSortDirectionKey]
                ?.let { value -> runCatching { MediaSortDirection.valueOf(value) }.getOrNull() }
                ?: MediaSortDirection.Descending,
        )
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

    suspend fun updateMediaSortPreference(value: MediaSortPreference) {
        context.dataStore.edit { preferences ->
            preferences[mediaSortFieldKey] = value.field.name
            preferences[mediaSortDirectionKey] = value.direction.name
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
