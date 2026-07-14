package com.glasssky.privateapp.glassskygallery.data.model

import android.net.Uri
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.db.TagGroupEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class MediaKind {
    Image,
    Video,
}

const val AllItemsAlbumKey = "__all_items__"

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val albumKey: String,
    val albumName: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateTaken: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val kind: MediaKind,
    val logicalPath: String,
) {
    val createdTimestamp: Long = dateTaken.takeIf { it > 0L } ?: dateAdded.takeIf { it > 0L } ?: dateModified
    val savedTimestamp: Long = dateAdded.takeIf { it > 0L } ?: createdTimestamp
    val sortTimestamp: Long = dateModified.takeIf { it > 0L } ?: createdTimestamp
    val dayKey: LocalDate = Instant.ofEpochMilli(sortTimestamp.coerceAtLeast(0L))
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
}

data class AlbumSummary(
    val key: String,
    val title: String,
    val count: Int,
    val cover: MediaItem?,
)

data class CategorySummary(
    val key: String,
    val title: String,
    val count: Int,
    val cover: MediaItem?,
    val tag: TagEntity?,
    val isUncategorized: Boolean = false,
    val isCategorized: Boolean = false,
    val isAllMedia: Boolean = false,
)

data class TagGroupSection(
    val group: TagGroupEntity,
    val tags: List<TagEntity>,
)

data class LibrarySnapshot(
    val deviceMedia: List<MediaItem> = emptyList(),
    val libraryMedia: List<MediaItem> = emptyList(),
    val tagGroups: List<TagGroupEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val mediaTags: Map<Long, Set<Long>> = emptyMap(),
    val albumCoverMediaIds: Map<String, Long> = emptyMap(),
    val imageGridColumns: Int = 4,
) {
    private val deviceMediaById = deviceMedia.associateBy { it.id }
    private val libraryMediaById = libraryMedia.associateBy { it.id }
    private val allMediaById = (deviceMedia + libraryMedia).associateBy { it.id }
    private val tagsById = tags.associateBy { it.id }
    private val groupsById = tagGroups.associateBy { it.id }

    fun tagsOf(mediaId: Long): List<TagEntity> {
        return mediaTags[mediaId].orEmpty()
            .mapNotNull(tagsById::get)
            .sortedWith(compareBy<TagEntity> { it.sortOrder }.thenBy { it.id })
    }

    fun tagUsageCount(tagId: Long): Int = mediaTags.values.count { it.contains(tagId) }

    fun groupOf(tag: TagEntity): TagGroupEntity? = groupsById[tag.groupId]

    fun groupedTags(): List<TagGroupSection> {
        return tagGroups
            .sortedWith(compareBy<TagGroupEntity> { it.sortOrder }.thenBy { it.id })
            .map { group ->
            TagGroupSection(
                group = group,
                tags = tags
                    .filter { it.groupId == group.id }
                    .sortedWith(compareBy<TagEntity> { it.sortOrder }.thenBy { it.id }),
            )
        }
    }

    fun albums(): List<AlbumSummary> {
        val itemsByAlbum = deviceMedia.groupBy { it.albumKey }
        val albumItems = itemsByAlbum
            .map { (key, items) ->
                val cover = deviceMediaById[albumCoverMediaIds[key]] ?: items.maxByOrNull { it.sortTimestamp }
                AlbumSummary(
                    key = key,
                    title = items.firstOrNull()?.albumName ?: "未命名图集",
                    count = items.size,
                    cover = cover,
                )
            }
            .sortedWith(
                compareByDescending<AlbumSummary> { album ->
                    itemsByAlbum[album.key]?.maxOfOrNull { it.sortTimestamp } ?: 0L
                }.thenBy { it.key },
            )
        val allItemsAlbum = AlbumSummary(
            key = AllItemsAlbumKey,
            title = "所有项目",
            count = deviceMedia.size,
            cover = deviceMedia.maxByOrNull { it.sortTimestamp },
        )
        return listOf(allItemsAlbum) + albumItems
    }

    fun categories(): List<CategorySummary> {
        val uncategorizedItems = libraryMedia.filter { mediaTags[it.id].isNullOrEmpty() }
        val categorizedItems = libraryMedia.filter { mediaTags[it.id].orEmpty().isNotEmpty() }
        val allItemsCategory = CategorySummary(
            key = "all-media",
            title = "全部图片",
            count = libraryMedia.size,
            cover = libraryMedia.maxByOrNull { it.sortTimestamp },
            tag = null,
            isAllMedia = true,
        )
        val categoryItems = tags.map { tag ->
            val items = libraryMedia.filter { mediaTags[it.id].orEmpty().contains(tag.id) }
            CategorySummary(
                key = "tag:${tag.id}",
                title = tag.name,
                count = items.size,
                cover = items.maxByOrNull { it.sortTimestamp },
                tag = tag,
            )
        }
        return listOf(
            allItemsCategory,
            CategorySummary(
                key = "uncategorized",
                title = "未分类",
                count = uncategorizedItems.size,
                cover = uncategorizedItems.maxByOrNull { it.sortTimestamp },
                tag = null,
                isUncategorized = true,
            ),
            CategorySummary(
                key = "categorized",
                title = "已分类",
                count = categorizedItems.size,
                cover = categorizedItems.maxByOrNull { it.sortTimestamp },
                tag = null,
                isCategorized = true,
            ),
        ) + categoryItems.sortedWith(compareByChinese(CategorySummary::title))
    }

    fun mediaForAlbum(albumKey: String): List<MediaItem> {
        if (albumKey == AllItemsAlbumKey) {
            return deviceMedia.sortedByDescending { it.sortTimestamp }
        }
        return deviceMedia.filter { it.albumKey == albumKey }.sortedByDescending { it.sortTimestamp }
    }

    fun mediaForCategory(category: CategorySummary): List<MediaItem> {
        return when {
            category.isAllMedia -> libraryMedia
            category.isUncategorized -> libraryMedia.filter { mediaTags[it.id].isNullOrEmpty() }
            category.isCategorized -> libraryMedia.filter { mediaTags[it.id].orEmpty().isNotEmpty() }
            category.tag != null -> libraryMedia.filter { mediaTags[it.id].orEmpty().contains(category.tag.id) }
            else -> emptyList()
        }.sortedByDescending { it.sortTimestamp }
    }

    fun search(anyOf: Set<Long>, allOf: Set<Long>, excluded: Set<Long>): List<MediaItem> {
        if (anyOf.isEmpty() && allOf.isEmpty() && excluded.isEmpty()) return emptyList()
        return libraryMedia.filter { item ->
            val itemTags = mediaTags[item.id].orEmpty()
            val anyMatch = anyOf.isEmpty() || itemTags.any(anyOf::contains)
            val allMatch = allOf.isEmpty() || allOf.all(itemTags::contains)
            val excludedMatch = itemTags.none(excluded::contains)
            anyMatch && allMatch && excludedMatch
        }.sortedByDescending { it.sortTimestamp }
    }

    fun mediaById(mediaId: Long): MediaItem? = allMediaById[mediaId]
}
