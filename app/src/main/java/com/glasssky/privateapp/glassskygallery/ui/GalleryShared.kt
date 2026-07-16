package com.glasssky.privateapp.glassskygallery.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.db.TagGroupEntity
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortDirection
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortField
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortPreference

data class ImportAlbumOption(
    val key: String?,
    val title: String,
    val count: Int,
    val cover: MediaItem?,
)

sealed interface TagManagementTarget {
    data class Group(val group: TagGroupEntity) : TagManagementTarget
    data class Tag(val tag: TagEntity) : TagManagementTarget
}

enum class TagMutationMode(val title: String) {
    Replace("选择分类"),
    Add("增加分类"),
    Remove("减少分类"),
}

fun resolveAlbumItems(snapshot: LibrarySnapshot, route: Route.Album): List<MediaItem> {
    route.itemsOverride?.let { return it }
    route.albumKey?.let { key ->
        return snapshot.mediaForAlbum(key)
    }
    route.searchCriteria?.let { criteria ->
        return snapshot.search(
            anyOf = criteria.anyTags,
            allOf = criteria.allTags,
            excluded = criteria.excludedTags,
        )
    }

    val categoryItems = when (val categoryKey = route.categoryKey) {
        "all-media" -> snapshot.libraryMedia
        "uncategorized" -> snapshot.libraryMedia.filter { snapshot.mediaTags[it.id].isNullOrEmpty() }
        "categorized" -> snapshot.libraryMedia.filter { snapshot.mediaTags[it.id].orEmpty().isNotEmpty() }
        else -> {
            val tagId = categoryKey
                ?.takeIf { it.startsWith("tag:") }
                ?.substringAfter("tag:")
                ?.toLongOrNull()
                ?: return emptyList()
            snapshot.libraryMedia.filter { snapshot.mediaTags[it.id].orEmpty().contains(tagId) }
        }
    }
    return categoryItems.sortedByDescending { it.sortTimestamp }
}

fun sortItems(items: List<MediaItem>, preference: MediaSortPreference): List<MediaItem> {
    val comparator = when (preference.field) {
        MediaSortField.CreatedTime -> compareBy<MediaItem> { it.createdTimestamp }
        MediaSortField.SavedTime -> compareBy<MediaItem> { it.savedTimestamp }
        MediaSortField.ModifiedTime -> compareBy<MediaItem> { it.dateModified }
        MediaSortField.Name -> compareBy<MediaItem> { it.displayName.lowercase() }
        MediaSortField.FileSize -> compareBy<MediaItem> { it.sizeBytes }
    }.thenBy { it.id }
    val resolvedComparator = if (preference.direction == MediaSortDirection.Descending) {
        comparator.reversed()
    } else {
        comparator
    }
    return items.sortedWith(resolvedComparator)
}

fun chunkIntoRows(items: List<MediaItem>, columns: Int): List<List<MediaItem?>> {
    val rows = mutableListOf<List<MediaItem?>>()
    var index = 0
    while (index < items.size) {
        val row = MutableList<MediaItem?>(columns) { null }
        repeat(columns) { column ->
            if (index + column < items.size) {
                row[column] = items[index + column]
            }
        }
        rows += row
        index += columns
    }
    return rows
}

fun List<MediaItem>.padToSize(size: Int): List<MediaItem?> {
    return MutableList(size) { index -> getOrNull(index) }
}

fun toggleSelection(source: Set<Long>, id: Long): Set<Long> {
    return if (source.contains(id)) source - id else source + id
}

fun mediaIdsInRange(items: List<MediaItem>, startIndex: Int, endIndex: Int): Set<Long> {
    if (items.isEmpty()) return emptySet()
    val rangeStart = minOf(startIndex, endIndex).coerceAtLeast(0)
    val rangeEnd = maxOf(startIndex, endIndex).coerceAtMost(items.lastIndex)
    return items.subList(rangeStart, rangeEnd + 1).mapTo(linkedSetOf()) { it.id }
}

fun hasMediaPermissions(context: Context): Boolean {
    return requiredMediaPermissions().all { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}

fun requiredMediaPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

fun defaultZipName(prefix: String): String {
    val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
        .format(java.util.Date())
    return "$prefix-$stamp.zip"
}

fun default7zName(prefix: String): String {
    val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
        .format(java.util.Date())
    return "$prefix-$stamp.7z"
}
