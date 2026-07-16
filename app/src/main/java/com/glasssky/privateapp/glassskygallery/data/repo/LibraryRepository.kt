package com.glasssky.privateapp.glassskygallery.data.repo

import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.glasssky.privateapp.glassskygallery.data.db.AlbumCoverEntity
import com.glasssky.privateapp.glassskygallery.data.db.LibraryDao
import com.glasssky.privateapp.glassskygallery.data.db.MediaMetadataEntity
import com.glasssky.privateapp.glassskygallery.data.db.MediaTagCrossRef
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.db.TagGroupEntity
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.model.MediaKind
import com.glasssky.privateapp.glassskygallery.data.model.compareByChinese
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.nio.file.attribute.FileTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.Deflater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.json.JSONArray
import org.json.JSONObject

data class MediaDeduplicationGroup(
    val retained: MediaItem,
    val duplicates: List<MediaItem>,
    val mergedTagIds: Set<Long>,
)

data class MediaDeduplicationPlan(
    val groups: List<MediaDeduplicationGroup> = emptyList(),
) {
    val duplicateItems: List<MediaItem>
        get() = groups.flatMap { it.duplicates }
}

class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
    private val preferences: GridPreferenceStore,
) {
    companion object {
        const val libraryRootFolderName = "GlassSkyGallery"
        private const val libraryRootRelativePath = "Pictures/$libraryRootFolderName/"
        private const val legacyLibraryRootFolderName = "Classify" + "Gallery"
        private const val legacyLibraryRootRelativePath = "Pictures/$legacyLibraryRootFolderName/"
        private val libraryRootRelativePaths = listOf(
            libraryRootRelativePath,
            legacyLibraryRootRelativePath,
        )
        private const val intakeAlbumName = "收件箱"
        private const val defaultTagGroupName = "默认"
    }

    private val refreshSignal = MutableStateFlow(0)

    val mediaSortPreference: Flow<MediaSortPreference> = preferences.mediaSortPreference

    val snapshot: Flow<LibrarySnapshot> = refreshSignal
        .flatMapLatest {
            val deviceMedia = scanDeviceMedia()
            val libraryMedia = scanLibraryMedia()
            combine(
                dao.observeTagGroups(),
                dao.observeTags(),
                dao.observeMediaTags(),
                combine(
                    dao.observeAlbumCovers(),
                    preferences.imageColumns,
                    dao.observeMediaMetadata(),
                ) { albumCovers, imageColumns, mediaMetadata ->
                    Triple(albumCovers, imageColumns, mediaMetadata)
                },
            ) { tagGroups, tags, mediaTags, libraryState ->
                val (albumCovers, imageColumns, mediaMetadata) = libraryState
                val mediaTagMap = mediaTags.groupBy { it.mediaId }.mapValues { entry ->
                    entry.value.map { it.tagId }.toSet()
                }
                val albumCoverMap = albumCovers.associate { it.albumKey to it.mediaId }
                val metadataById = mediaMetadata.associateBy { it.mediaId }
                val resolvedLibraryMedia = libraryMedia.map { item ->
                    metadataById[item.id]?.let { metadata ->
                        item.copy(
                            dateTaken = metadata.dateTaken,
                            dateAdded = metadata.dateAdded,
                            dateModified = metadata.dateModified,
                        )
                    } ?: item
                }
                LibrarySnapshot(
                    deviceMedia = deviceMedia.sortedWith(
                        compareByDescending<MediaItem> { it.sortTimestamp }
                            .thenByDescending { it.id },
                    ),
                    libraryMedia = resolvedLibraryMedia.sortedWith(
                        compareByDescending<MediaItem> { it.sortTimestamp }
                            .thenByDescending { it.id },
                    ),
                    tagGroups = ensureDefaultGroup(tagGroups),
                    tags = tags,
                    mediaTags = mediaTagMap,
                    albumCoverMediaIds = albumCoverMap,
                    imageGridColumns = imageColumns,
                )
            }
        }
        .flowOn(Dispatchers.IO)

    suspend fun refresh() = withContext(Dispatchers.IO) {
        ensureDefaultGroupId()
        val validLibraryIds = scanLibraryMedia().map { it.id }
        if (validLibraryIds.isEmpty()) {
            dao.deleteAllMediaTags()
            dao.deleteAllMediaMetadata()
        } else {
            dao.deleteTagsForMissingMedia(validLibraryIds)
            dao.deleteMetadataForMissingMedia(validLibraryIds)
        }
        val validDeviceIds = scanDeviceMedia().map { it.id }
        if (validDeviceIds.isEmpty()) {
            dao.deleteAllAlbumCovers()
        } else {
            dao.deleteAlbumCoversForMissingMedia(validDeviceIds)
        }
        refreshSignal.value += 1
    }

    suspend fun findDuplicateMedia(items: List<MediaItem>): MediaDeduplicationPlan = withContext(Dispatchers.IO) {
        val distinctItems = items.distinctBy { it.id }
        val tagIdsByMedia = dao.getAllMediaTags()
            .groupBy { it.mediaId }
            .mapValues { (_, refs) -> refs.mapTo(mutableSetOf()) { it.tagId } }
        val hashCache = mutableMapOf<Uri, String?>()
        val groups = mutableListOf<MediaDeduplicationGroup>()
        distinctItems.groupBy { it.sizeBytes }.values.forEach { sameSizeItems ->
            if (sameSizeItems.size < 2) return@forEach
            val parents = IntArray(sameSizeItems.size) { it }
            fun find(index: Int): Int {
                var current = index
                while (parents[current] != current) {
                    parents[current] = parents[parents[current]]
                    current = parents[current]
                }
                return current
            }
            fun union(first: Int, second: Int) {
                val firstRoot = find(first)
                val secondRoot = find(second)
                if (firstRoot != secondRoot) parents[secondRoot] = firstRoot
            }
            for (firstIndex in 0 until sameSizeItems.lastIndex) {
                val first = sameSizeItems[firstIndex]
                for (secondIndex in firstIndex + 1 until sameSizeItems.size) {
                    coroutineContext.ensureActive()
                    val second = sameSizeItems[secondIndex]
                    if (!dimensionsMatch(first, second)) continue
                    val duplicate = if (sameFileName(first.displayName, second.displayName)) {
                        true
                    } else {
                        val firstHash = cachedContentSha256(first.uri, hashCache)
                        val secondHash = cachedContentSha256(second.uri, hashCache)
                        firstHash != null && firstHash == secondHash
                    }
                    if (duplicate) union(firstIndex, secondIndex)
                }
            }
            sameSizeItems.indices
                .groupBy { index -> find(index) }
                .values
                .map { indices -> indices.map(sameSizeItems::get) }
                .filter { duplicateItems -> duplicateItems.size > 1 }
                .forEach { duplicateItems ->
                    val retained = duplicateItems.minBy { it.id }
                    groups += MediaDeduplicationGroup(
                        retained = retained,
                        duplicates = duplicateItems.filterNot { it.id == retained.id },
                        mergedTagIds = duplicateItems.flatMapTo(mutableSetOf()) { item ->
                            tagIdsByMedia[item.id].orEmpty()
                        },
                    )
                }
        }
        MediaDeduplicationPlan(groups)
    }

    suspend fun applyDuplicateMediaPlan(
        plan: MediaDeduplicationPlan,
        filesAlreadyDeleted: Boolean,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val duplicateCount = plan.duplicateItems.size
        val total = (plan.groups.size + if (filesAlreadyDeleted) 0 else duplicateCount + 1).coerceAtLeast(1)
        var completed = 0
        onProgress(completed, total)
        val coverByMediaId = dao.getAllAlbumCovers().groupBy { it.mediaId }
        plan.groups.forEach { group ->
            if (group.mergedTagIds.isNotEmpty()) {
                dao.replaceTagsForMedia(group.retained.id, group.mergedTagIds)
            }
            group.duplicates.forEach { duplicate ->
                coverByMediaId[duplicate.id].orEmpty().forEach { cover ->
                    dao.upsertAlbumCover(cover.copy(mediaId = group.retained.id))
                }
            }
            completed += 1
            onProgress(completed, total)
        }
        if (!filesAlreadyDeleted) {
            plan.duplicateItems.forEach { item ->
                coroutineContext.ensureActive()
                context.contentResolver.delete(item.uri, null, null)
                completed += 1
                onProgress(completed, total)
            }
        }
        refresh()
        onProgress(total, total)
    }

    suspend fun updateImageColumns(value: Int) {
        preferences.updateImageColumns(value)
    }

    suspend fun updateMediaSortPreference(value: MediaSortPreference) {
        preferences.updateMediaSortPreference(value)
    }

    suspend fun createTag(name: String, groupId: Long): Result<Long> = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("标签名称不能为空"))
        }
        val resolvedGroupId = dao.getTagGroup(groupId)?.id ?: ensureDefaultGroupId()
        val id = dao.insertTag(TagEntity(name = cleanName, groupId = resolvedGroupId, sortOrder = dao.nextTagSortOrder(resolvedGroupId)))
        refresh()
        if (id == -1L) {
            Result.failure(IllegalStateException("标签已存在"))
        } else {
            Result.success(id)
        }
    }

    suspend fun createTagGroup(name: String): Result<Long> = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("标签组名称不能为空"))
        }
        val id = dao.insertTagGroup(TagGroupEntity(name = cleanName, sortOrder = dao.nextTagGroupSortOrder()))
        refresh()
        if (id == -1L) {
            Result.failure(IllegalStateException("标签组已存在"))
        } else {
            Result.success(id)
        }
    }

    suspend fun renameTag(tagId: Long, name: String) = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "标签名称不能为空" }
        dao.renameTag(tagId, cleanName)
        refresh()
    }

    suspend fun moveTagToGroup(tagId: Long, groupId: Long) = withContext(Dispatchers.IO) {
        val targetGroup = dao.getTagGroup(groupId) ?: throw IllegalArgumentException("标签组不存在")
        dao.moveTagToGroup(tagId, targetGroup.id, dao.nextTagSortOrder(targetGroup.id))
        refresh()
    }

    suspend fun reorderTagGroups(groupIds: List<Long>) = withContext(Dispatchers.IO) {
        dao.reorderTagGroups(groupIds)
        refresh()
    }

    suspend fun moveAndReorderTag(tagId: Long, targetGroupId: Long, orderedTagIds: List<Long>) = withContext(Dispatchers.IO) {
        requireNotNull(dao.getTagGroup(targetGroupId)) { "标签组不存在" }
        dao.moveAndReorderTag(tagId, targetGroupId, orderedTagIds)
        refresh()
    }
    suspend fun deleteTag(tagId: Long) = withContext(Dispatchers.IO) {
        dao.deleteTag(tagId)
        refresh()
    }

    suspend fun renameTagGroup(groupId: Long, name: String) = withContext(Dispatchers.IO) {
        val group = dao.getTagGroup(groupId) ?: throw IllegalArgumentException("标签组不存在")
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "标签组名称不能为空" }
        require(!group.isDefault) { "默认组不能重命名" }
        dao.renameTagGroup(groupId, cleanName)
        refresh()
    }

    suspend fun deleteTagGroup(groupId: Long) = withContext(Dispatchers.IO) {
        val group = dao.getTagGroup(groupId) ?: throw IllegalArgumentException("标签组不存在")
        require(!group.isDefault) { "默认组不能删除" }
        dao.deleteTagGroup(groupId)
        refresh()
    }

    suspend fun saveTagsForMedia(mediaId: Long, tagIds: Set<Long>) = withContext(Dispatchers.IO) {
        dao.replaceTagsForMedia(mediaId, tagIds)
        refresh()
    }

    suspend fun saveTagsForMediaIds(
        mediaIds: List<Long>,
        tagIds: Set<Long>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        onProgress(0, 2)
        dao.replaceTagsForMediaIds(mediaIds, tagIds)
        onProgress(1, 2)
        refresh()
        onProgress(2, 2)
    }

    suspend fun addTagsForMediaIds(
        mediaIds: List<Long>,
        tagIds: Set<Long>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        onProgress(0, 2)
        if (tagIds.isEmpty()) {
            onProgress(2, 2)
            return@withContext
        }
        appendTagsToMediaIds(mediaIds, tagIds)
        onProgress(1, 2)
        refresh()
        onProgress(2, 2)
    }

    suspend fun removeTagsForMediaIds(
        mediaIds: List<Long>,
        tagIds: Set<Long>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        onProgress(0, 2)
        if (mediaIds.isEmpty() || tagIds.isEmpty()) {
            onProgress(2, 2)
            return@withContext
        }
        dao.removeTagsFromMediaIds(mediaIds, tagIds)
        onProgress(1, 2)
        refresh()
        onProgress(2, 2)
    }

    suspend fun setAlbumCover(albumKey: String, mediaId: Long) = withContext(Dispatchers.IO) {
        dao.upsertAlbumCover(AlbumCoverEntity(albumKey = albumKey, mediaId = mediaId))
        refresh()
    }

    suspend fun importIntoLibrary(
        items: List<MediaItem>,
        tagIds: Set<Long>,
        targetAlbumName: String = intakeAlbumName,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext

        val candidatesBySize = scanLibraryMedia()
            .groupByTo(mutableMapOf(), MediaItem::sizeBytes)
            .mapValuesTo(mutableMapOf()) { (_, candidates) -> candidates.toMutableList() }
        val hashCache = mutableMapOf<Uri, String?>()
        val resolvedMediaIds = linkedSetOf<Long>()
        val targetRelativePath = libraryAlbumRelativePath(targetAlbumName)

        try {
            items.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                val existing = findContentDuplicate(item, candidatesBySize[item.sizeBytes].orEmpty(), hashCache)
                if (existing != null) {
                    resolvedMediaIds += existing.id
                } else {
                    val newId = copyUri(
                        sourceUri = item.uri,
                        targetRelativePath = targetRelativePath,
                        displayName = item.displayName,
                        mimeType = item.mimeType,
                        dateTaken = item.dateTaken,
                        dateAdded = item.dateAdded,
                        dateModified = item.dateModified,
                        copyTagIds = emptySet(),
                    )
                    val imported = item.copy(id = newId, albumKey = targetAlbumName, albumName = targetAlbumName)
                    candidatesBySize.getOrPut(imported.sizeBytes) { mutableListOf() }.add(imported)
                    resolvedMediaIds += newId
                }
                onProgress(index + 1, items.size)
            }
        } finally {
            withContext(NonCancellable) {
                if (tagIds.isNotEmpty()) {
                    appendTagsToMediaIds(resolvedMediaIds.toList(), tagIds)
                }
                refresh()
            }
        }
    }

    suspend fun copyMediaToAlbum(
        items: List<MediaItem>,
        targetAlbumName: String,
        preserveTimestamps: Boolean = true,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val targetRelativePath = systemAlbumRelativePath(targetAlbumName)
        val copyTimestamp = System.currentTimeMillis()
        val totalSteps = items.size + 1
        onProgress(0, totalSteps)
        try {
            items.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                val dateTaken = if (preserveTimestamps) item.dateTaken else copyTimestamp
                val dateAdded = if (preserveTimestamps) item.dateAdded else copyTimestamp
                val dateModified = if (preserveTimestamps) item.dateModified else copyTimestamp
                copyUri(
                    sourceUri = item.uri,
                    targetRelativePath = targetRelativePath,
                    displayName = item.displayName,
                    mimeType = item.mimeType,
                    dateTaken = dateTaken,
                    dateAdded = dateAdded,
                    dateModified = dateModified,
                    copyTagIds = emptySet(),
                )
                onProgress(index + 1, totalSteps)
            }
        } finally {
            withContext(NonCancellable) { refresh() }
        }
        onProgress(totalSteps, totalSteps)
    }

    suspend fun exportLibraryPackage(targetUri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        onProgress(2, 100)
        val state = readCurrentLibraryState()
        onProgress(35, 100)
        context.contentResolver.openOutputStream(targetUri)?.use { output ->
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                coroutineContext.ensureActive()
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(buildMigrationManifest(state).toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                state.media.forEachIndexed { index, item ->
                    coroutineContext.ensureActive()
                    zip.putNextEntry(mediaZipEntry(migrationArchivePath(item), item))
                    context.contentResolver.openInputStream(item.uri)?.use { input ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            zip.write(buffer, 0, count)
                        }
                    } ?: throw IOException("无法读取 ${item.displayName}")
                    zip.closeEntry()
                    onProgress(35 + ((index + 1) * 60 / state.media.size.coerceAtLeast(1)), 100)
                }
            }
        } ?: throw IOException("无法创建迁移包")
        onProgress(100, 100)
    }

    suspend fun importLibraryPackage(sourceUri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        onProgress(2, 100)
        val groupIdCache = mutableMapOf<String, Long>()
        val tagIdCache = mutableMapOf<String, Long>()
        val importedArchiveIds = mutableMapOf<String, Long>()
        val existingLibrary = scanLibraryMedia()
        onProgress(10, 100)
        val candidatesBySize = existingLibrary
            .groupByTo(mutableMapOf(), MediaItem::sizeBytes)
            .mapValuesTo(mutableMapOf()) { (_, candidates) -> candidates.toMutableList() }
        val hashCache = mutableMapOf<Uri, String?>()
        var manifest: MigrationManifest? = null
        var processedMedia = 0

        context.contentResolver.openInputStream(sourceUri)?.use { source ->
            ZipInputStream(BufferedInputStream(source)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        if (entry.name == "manifest.json") {
                            manifest = parseMigrationManifest(zip.readBytes().toString(Charsets.UTF_8))
                            onProgress(15, 100)
                        } else {
                            val currentManifest = manifest
                                ?: throw IOException("迁移包缺少 manifest.json")
                            val manifestEntry = currentManifest.media.firstOrNull { it.archivePath == entry.name }
                                ?: throw IOException("迁移包中存在未登记的媒体：${entry.name}")
                            val mediaEntry = if (manifestEntry.dateModified > 0L || entry.time <= 0L) {
                                manifestEntry
                            } else {
                                manifestEntry.copy(dateModified = entry.time)
                            }
                            val candidateItems = candidatesBySize[mediaEntry.sizeBytes]
                                .orEmpty()
                                .filter { candidate -> dimensionsMatch(candidate, mediaEntry.width, mediaEntry.height) }
                            val tagIds = resolveMigrationTagIds(
                                mediaEntry.tags,
                                groupIdCache,
                                tagIdCache,
                            )
                            val nameDuplicate = candidateItems.firstOrNull { candidate ->
                                sameFileName(candidate.displayName, mediaEntry.displayName)
                            }
                            val resolvedMediaId = if (nameDuplicate != null) {
                                drainZipEntryCancellable(zip)
                                appendTagsToMediaIds(listOf(nameDuplicate.id), tagIds)
                                nameDuplicate.id
                            } else {
                                val imported = importMigrationMediaEntry(
                                    zip = zip,
                                    mediaEntry = mediaEntry,
                                    calculateSha256 = candidateItems.isNotEmpty(),
                                )
                                var hashDuplicate: MediaItem? = null
                                val importedHash = imported.sha256
                                if (importedHash != null) {
                                    for (candidate in candidateItems) {
                                        if (cachedContentSha256(candidate.uri, hashCache) == importedHash) {
                                            hashDuplicate = candidate
                                            break
                                        }
                                    }
                                }
                                if (hashDuplicate != null) {
                                    appendTagsToMediaIds(listOf(hashDuplicate.id), tagIds)
                                    context.contentResolver.delete(imported.item.uri, null, null)
                                    hashDuplicate.id
                                } else {
                                    if (tagIds.isNotEmpty()) {
                                        dao.replaceTagsForMedia(imported.item.id, tagIds)
                                    }
                                    imported.sha256?.let { hash -> hashCache[imported.item.uri] = hash }
                                    candidatesBySize.getOrPut(imported.item.sizeBytes) { mutableListOf() }.add(imported.item)
                                    imported.item.id
                                }
                            }
                            importedArchiveIds[entry.name] = resolvedMediaId
                            processedMedia += 1
                            onProgress(35 + (processedMedia * 60 / currentManifest.media.size.coerceAtLeast(1)), 100)
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: throw IOException("无法读取迁移包")

        val parsedManifest = manifest ?: throw IOException("迁移包中没有 manifest.json")
        parsedManifest.tagGroups.sortedBy { it.sortOrder }.forEach { ensureTagGroupId(it.name, groupIdCache, it.isDefault, it.sortOrder) }
        parsedManifest.tags.sortedBy { it.sortOrder }.forEach { ensureTagId(it.name, it.groupName, groupIdCache, tagIdCache, it.sortOrder) }
        parsedManifest.albumCovers.forEach { cover ->
            importedArchiveIds[cover.archivePath]?.let { mediaId ->
                dao.upsertAlbumCover(AlbumCoverEntity(albumKey = cover.albumKey, mediaId = mediaId))
            }
        }
        refresh()
        onProgress(100, 100)
    }

    suspend fun compressMediaTo7z(items: List<MediaItem>, targetUri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        val folderName = archiveBaseName(targetUri)
        context.contentResolver.openFileDescriptor(targetUri, "rw")?.use { descriptor ->
            FileOutputStream(descriptor.fileDescriptor).channel.use { channel ->
                channel.truncate(0)
                SevenZOutputFile(channel).use { sevenZ ->
                    sevenZ.setContentCompression(SevenZMethod.COPY)
                    sevenZ.putArchiveEntry(SevenZArchiveEntry().apply {
                        name = "$folderName/"
                        isDirectory = true
                    })
                    sevenZ.closeArchiveEntry()
                    val usedNames = mutableSetOf<String>()
                items.forEachIndexed { index, item ->
                        coroutineContext.ensureActive()
                        val fileName = uniqueArchiveFileName(item.displayName, usedNames)
                        val entry = SevenZArchiveEntry().apply {
                            name = "$folderName/$fileName"
                            size = item.sizeBytes
                            if (item.createdTimestamp > 0L) creationTime = FileTime.fromMillis(item.createdTimestamp)
                            if (item.savedTimestamp > 0L) accessTime = FileTime.fromMillis(item.savedTimestamp)
                            if (item.dateModified > 0L) lastModifiedTime = FileTime.fromMillis(item.dateModified)
                        }
                        sevenZ.putArchiveEntry(entry)
                    context.contentResolver.openInputStream(item.uri)?.use { input ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                sevenZ.write(buffer, 0, count)
                            }
                    } ?: throw IOException("无法读取 ${item.displayName}")
                        sevenZ.closeArchiveEntry()
                    onProgress(index + 1, items.size)
                }
                }
            }
        } ?: throw IOException("无法创建压缩包")
    }

    private fun archiveBaseName(targetUri: Uri): String {
        val displayName = context.contentResolver.query(
            targetUri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        return displayName.orEmpty().substringBeforeLast('.').ifBlank { "所选原图" }
    }

    private fun uniqueArchiveFileName(displayName: String, usedNames: MutableSet<String>): String {
        if (usedNames.add(displayName)) return displayName
        val dotIndex = displayName.lastIndexOf('.')
        val base = if (dotIndex > 0) displayName.substring(0, dotIndex) else displayName
        val extension = if (dotIndex > 0) displayName.substring(dotIndex) else ""
        var suffix = 2
        while (!usedNames.add("$base ($suffix)$extension")) suffix += 1
        return "$base ($suffix)$extension"
    }

    suspend fun renameMedia(item: MediaItem, newName: String) = withContext(Dispatchers.IO) {
        val cleanName = sanitizeFileName(newName, item.mimeType)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
        }
        context.contentResolver.update(item.uri, values, null, null)
        refresh()
    }

    suspend fun deleteMedia(
        items: List<MediaItem>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val total = items.size.coerceAtLeast(1) + 1
        onProgress(0, total)
        items.forEachIndexed { index, item ->
            context.contentResolver.delete(item.uri, null, null)
            onProgress(index + 1, total)
        }
        refresh()
        onProgress(total, total)
    }

    suspend fun refreshAfterAuthorizedDelete(
        items: List<MediaItem>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val total = items.size.coerceAtLeast(1) + 1
        onProgress(0, total)
        items.forEachIndexed { index, item ->
            coroutineContext.ensureActive()
            runCatching {
                context.contentResolver.query(
                    item.uri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    null,
                    null,
                    null,
                )?.use { cursor -> cursor.moveToFirst() }
            }
            onProgress(index + 1, total)
        }
        refresh()
        onProgress(total, total)
    }

    fun createDeleteRequest(items: List<MediaItem>): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || items.isEmpty()) return null
        return MediaStore.createDeleteRequest(
            context.contentResolver,
            items.map { it.uri }.distinct(),
        )
    }

    suspend fun renameAlbum(items: List<MediaItem>, newAlbumName: String) = withContext(Dispatchers.IO) {
        val newRelativePath = systemAlbumRelativePath(newAlbumName)
        items.forEach { item ->
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.RELATIVE_PATH, newRelativePath)
            }
            context.contentResolver.update(item.uri, values, null, null)
        }
        refresh()
    }

    suspend fun readDetails(item: MediaItem): Map<String, String> = withContext(Dispatchers.IO) {
        mapOf(
            "名称" to item.displayName,
            "创建时间" to formatTimestamp(item.createdTimestamp),
            "保存时间" to formatTimestamp(item.savedTimestamp),
            "修改时间" to formatTimestamp(item.dateModified),
            "尺寸" to "${item.width} x ${item.height}",
            "大小" to formatFileSize(item.sizeBytes),
            "路径" to item.logicalPath,
        )
    }

    private suspend fun importMigrationMediaEntry(
        zip: ZipInputStream,
        mediaEntry: MigrationMediaEntry,
        calculateSha256: Boolean,
    ): ImportedMigrationMedia {
        val targetUri = insertMediaStub(
            displayName = sanitizeFileName(mediaEntry.displayName, mediaEntry.mimeType),
            mimeType = mediaEntry.mimeType,
            targetRelativePath = libraryAlbumRelativePath(mediaEntry.albumKey),
            dateTaken = mediaEntry.dateTaken,
        ) ?: throw IOException("无法创建导入目标：${mediaEntry.displayName}")

        try {
            val digest = if (calculateSha256) MessageDigest.getInstance("SHA-256") else null
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = zip.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest?.update(buffer, 0, count)
                }
            } ?: throw IOException("无法写入 ${mediaEntry.displayName}")
            finalizePendingItem(
                uri = targetUri,
                dateTaken = mediaEntry.dateTaken,
                dateModified = mediaEntry.dateModified,
            )
            val mediaId = ContentUris.parseId(targetUri)
            persistMediaMetadata(
                mediaId = mediaId,
                dateTaken = mediaEntry.dateTaken,
                dateAdded = mediaEntry.dateAdded,
                dateModified = mediaEntry.dateModified,
                sizeBytes = mediaEntry.sizeBytes,
            )
            return ImportedMigrationMedia(
                item = migrationMediaItem(mediaEntry, mediaId),
                sha256 = digest?.digest()?.toHexString(),
            )
        } catch (error: Throwable) {
            context.contentResolver.delete(targetUri, null, null)
            throw error
        }
    }

    private suspend fun ensureTagId(
        name: String,
        groupName: String,
        groupIdCache: MutableMap<String, Long>,
        tagIdCache: MutableMap<String, Long>,
        requestedSortOrder: Int? = null,
    ): Long {
        tagIdCache[name]?.let { existingId ->
            requestedSortOrder?.let { dao.updateTagSortOrder(existingId, it) }
            return existingId
        }
        val groupId = ensureTagGroupId(groupName, groupIdCache)
        val inserted = dao.insertTag(TagEntity(name = name, groupId = groupId, sortOrder = requestedSortOrder ?: dao.nextTagSortOrder(groupId)))
        val resolvedId = if (inserted != -1L) {
            inserted
        } else {
            val existingId = dao.findTagIdByName(name) ?: throw IOException("无法找到标签：$name")
            if (dao.getTag(existingId)?.groupId != groupId) {
                dao.moveTagToGroup(existingId, groupId, requestedSortOrder ?: dao.nextTagSortOrder(groupId))
            }
            existingId
        }
        requestedSortOrder?.let { dao.updateTagSortOrder(resolvedId, it) }
        tagIdCache[name] = resolvedId
        return resolvedId
    }

    private suspend fun ensureTagGroupId(
        name: String,
        cache: MutableMap<String, Long>,
        isDefault: Boolean = false,
        requestedSortOrder: Int? = null,
    ): Long {
        cache[name]?.let { existingId ->
            requestedSortOrder?.let { dao.updateTagGroupSortOrder(existingId, it) }
            return existingId
        }
        val inserted = dao.insertTagGroup(TagGroupEntity(name = name, isDefault = isDefault, sortOrder = requestedSortOrder ?: if (isDefault) 0 else dao.nextTagGroupSortOrder()))
        val resolvedId = if (inserted != -1L) {
            inserted
        } else {
            dao.findTagGroupIdByName(name) ?: throw IOException("无法找到标签组：$name")
        }
        requestedSortOrder?.let { dao.updateTagGroupSortOrder(resolvedId, it) }
        cache[name] = resolvedId
        return resolvedId
    }

    private suspend fun ensureDefaultGroupId(): Long {
        dao.getDefaultTagGroup()?.let { group ->
            if (group.name != defaultTagGroupName) {
                dao.renameTagGroup(group.id, defaultTagGroupName)
            }
            return group.id
        }
        val inserted = dao.insertTagGroup(TagGroupEntity(name = defaultTagGroupName, isDefault = true))
        return if (inserted != -1L) {
            inserted
        } else {
            dao.findTagGroupIdByName(defaultTagGroupName) ?: throw IOException("无法创建默认标签组")
        }
    }

    private fun ensureDefaultGroup(groups: List<TagGroupEntity>): List<TagGroupEntity> {
        return if (groups.any { it.isDefault }) {
            groups.map { group ->
                if (group.isDefault && group.name != defaultTagGroupName) {
                    group.copy(name = defaultTagGroupName)
                } else {
                    group
                }
            }
        } else {
            groups + TagGroupEntity(id = 1, name = defaultTagGroupName, isDefault = true)
        }.sortedWith(compareByChinese(TagGroupEntity::name))
    }

    private suspend fun readCurrentLibraryState(): LibraryExportState {
        val metadataById = dao.getAllMediaMetadata().associateBy { it.mediaId }.toMutableMap()
        val media = buildList {
            scanLibraryMedia().forEach { scanned ->
                val metadata = metadataById[scanned.id]
                val resolved = metadata?.let {
                    scanned.copy(
                        dateTaken = it.dateTaken,
                        dateAdded = it.dateAdded,
                        dateModified = it.dateModified,
                    )
                } ?: scanned
                add(resolved)
            }
        }.sortedByDescending { it.sortTimestamp }
        val groups = ensureDefaultGroup(dao.getAllTagGroups())
        val tags = dao.getAllTags()
        val mediaTags = dao.getAllMediaTags()
        val tagsById = tags.associateBy { it.id }
        val groupsById = groups.associateBy { it.id }
        val mediaTagEntries = mediaTags.groupBy { it.mediaId }.mapValues { entry ->
            entry.value.mapNotNull { ref ->
                tagsById[ref.tagId]?.let { tag ->
                    ExportTag(tag.name, groupsById[tag.groupId]?.name ?: defaultTagGroupName)
                }
            }.toSet()
        }
        val albumCovers = dao.getAllAlbumCovers().associate { it.albumKey to it.mediaId }
        return LibraryExportState(
            media = media,
            tagGroups = groups,
            tags = tags,
            mediaTags = mediaTagEntries,
            albumCovers = albumCovers,
        )
    }
    private suspend fun currentTagIdsOf(mediaId: Long): Set<Long> {
        return dao.getTagIdsForMedia(mediaId).toSet()
    }

    private suspend fun appendTagsToMediaIds(mediaIds: List<Long>, tagIds: Set<Long>) {
        if (mediaIds.isEmpty() || tagIds.isEmpty()) return
        dao.upsertMediaTags(
            mediaIds.distinct().flatMap { mediaId ->
                tagIds.map { tagId -> MediaTagCrossRef(mediaId = mediaId, tagId = tagId) }
            },
        )
    }

    private suspend fun resolveMigrationTagIds(
        tags: List<MigrationTagEntry>,
        groupIdCache: MutableMap<String, Long>,
        tagIdCache: MutableMap<String, Long>,
    ): Set<Long> {
        return tags.map { tag ->
            ensureTagId(tag.name, tag.groupName, groupIdCache, tagIdCache)
        }.toSet()
    }

    private suspend fun copyUri(
        sourceUri: Uri,
        targetRelativePath: String,
        displayName: String,
        mimeType: String,
        dateTaken: Long,
        dateAdded: Long,
        dateModified: Long,
        copyTagIds: Set<Long>,
    ): Long {
        val targetUri = insertMediaStub(
            displayName = sanitizeFileName(displayName, mimeType),
            mimeType = mimeType,
            targetRelativePath = targetRelativePath,
            dateTaken = dateTaken,
        ) ?: throw IOException("无法创建目标媒体")

        try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                    copyStreamCancellable(input, output)
                } ?: throw IOException("无法写入目标文件")
            } ?: throw IOException("无法读取源文件")
            finalizePendingItem(
                uri = targetUri,
                dateTaken = dateTaken,
                dateModified = dateModified,
            )
            val newId = ContentUris.parseId(targetUri)
            if (copyTagIds.isNotEmpty()) {
                dao.replaceTagsForMedia(newId, copyTagIds)
            }
            if (libraryRootRelativePaths.any(targetRelativePath::startsWith)) {
                persistMediaMetadata(
                    mediaId = newId,
                    dateTaken = dateTaken,
                    dateAdded = dateAdded,
                    dateModified = dateModified,
                )
            }
            return newId
        } catch (error: Throwable) {
            context.contentResolver.delete(targetUri, null, null)
            throw error
        }
    }

    private fun migrationMediaItem(item: MigrationMediaEntry, mediaId: Long): MediaItem {
        val kind = if (item.mimeType.startsWith("video/")) MediaKind.Video else MediaKind.Image
        val collection = if (kind == MediaKind.Video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        return MediaItem(
            id = mediaId,
            uri = ContentUris.withAppendedId(collection, mediaId),
            displayName = item.displayName,
            mimeType = item.mimeType,
            albumKey = item.albumKey,
            albumName = item.albumKey.substringAfterLast('/'),
            sizeBytes = item.sizeBytes,
            width = item.width,
            height = item.height,
            dateTaken = item.dateTaken,
            dateAdded = item.dateAdded,
            dateModified = item.dateModified,
            kind = kind,
            logicalPath = "/${libraryAlbumRelativePath(item.albumKey)}${item.displayName}",
        )
    }

    private fun insertMediaStub(
        displayName: String,
        mimeType: String,
        targetRelativePath: String,
        dateTaken: Long,
    ): Uri? {
        val isVideo = mimeType.startsWith("video/")
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, targetRelativePath)
            if (dateTaken > 0) {
                put(MediaStore.Images.Media.DATE_TAKEN, dateTaken)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        return context.contentResolver.insert(collection, values)
    }

    private suspend fun drainZipEntryCancellable(zip: ZipInputStream) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            if (zip.read(buffer) < 0) break
        }
    }

    private suspend fun copyStreamCancellable(
        input: java.io.InputStream,
        output: java.io.OutputStream,
    ) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }

    private fun finalizePendingItem(
        uri: Uri,
        dateTaken: Long,
        dateModified: Long,
    ) {
        setFileLastModified(uri, dateModified)
        if (dateTaken > 0 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.update(
                uri,
                ContentValues().apply {
                    if (dateTaken > 0) {
                        put(MediaStore.Images.Media.DATE_TAKEN, dateTaken)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                },
                null,
                null,
            )
        }
    }

    private suspend fun persistMediaMetadata(
        mediaId: Long,
        dateTaken: Long,
        dateAdded: Long,
        dateModified: Long,
        sizeBytes: Long = 0L,
        sha256: String? = null,
    ) {
        dao.upsertMediaMetadata(
            MediaMetadataEntity(
                mediaId = mediaId,
                dateTaken = dateTaken,
                dateAdded = dateAdded,
                dateModified = dateModified,
                sizeBytes = sizeBytes,
                sha256 = sha256,
            ),
        )
    }

    @Suppress("DEPRECATION")
    private fun setFileLastModified(uri: Uri, dateModified: Long): Boolean {
        if (dateModified <= 0L) return false

        val changedThroughDescriptor = runCatching {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                File("/proc/self/fd/${descriptor.fd}").setLastModified(dateModified)
            } ?: false
        }.getOrDefault(false)
        if (changedThroughDescriptor) return true

        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use false
                val pathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                pathIndex >= 0 && File(cursor.getString(pathIndex)).setLastModified(dateModified)
            } ?: false
        }.getOrDefault(false)
    }

    private suspend fun contentSha256(uri: Uri): String? {
        return context.contentResolver.openInputStream(uri)?.use { source ->
            val digest = MessageDigest.getInstance("SHA-256")
            BufferedInputStream(source).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().toHexString()
        }
    }

    private suspend fun cachedContentSha256(
        uri: Uri,
        hashCache: MutableMap<Uri, String?>,
    ): String? {
        if (hashCache.containsKey(uri)) return hashCache[uri]
        return contentSha256(uri).also { hash -> hashCache[uri] = hash }
    }

    private suspend fun findContentDuplicate(
        item: MediaItem,
        candidates: List<MediaItem>,
        hashCache: MutableMap<Uri, String?>,
    ): MediaItem? {
        val matchingCandidates = candidates.filter { candidate -> dimensionsMatch(item, candidate) }
        if (matchingCandidates.isEmpty()) return null
        matchingCandidates.firstOrNull { candidate ->
            sameFileName(item.displayName, candidate.displayName)
        }?.let { return it }
        val itemHash = cachedContentSha256(item.uri, hashCache) ?: return null
        return matchingCandidates.firstOrNull { candidate ->
            cachedContentSha256(candidate.uri, hashCache) == itemHash
        }
    }

    private fun sameFileName(first: String, second: String): Boolean {
        return first.equals(second, ignoreCase = true)
    }

    private fun dimensionsMatch(first: MediaItem, second: MediaItem): Boolean {
        return dimensionsMatch(first, second.width, second.height)
    }

    private fun dimensionsMatch(item: MediaItem, width: Int, height: Int): Boolean {
        val dimensionsKnown = item.width > 0 && item.height > 0 && width > 0 && height > 0
        return !dimensionsKnown || item.width == width && item.height == height
    }

    private fun scanDeviceMedia(): List<MediaItem> = scanMedia(
        relativePathPrefixes = emptyList(),
        excludeRelativePathPrefixes = libraryRootRelativePaths,
    )

    private fun scanLibraryMedia(): List<MediaItem> = scanMedia(
        relativePathPrefixes = libraryRootRelativePaths,
    )

    private fun scanMedia(
        relativePathPrefixes: List<String>,
        excludeRelativePathPrefixes: List<String> = emptyList(),
    ): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val selection = buildString {
            if (relativePathPrefixes.isNotEmpty()) {
                append(relativePathPrefixes.joinToString(prefix = "(", postfix = ") AND ", separator = " OR ") {
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                })
            }
            excludeRelativePathPrefixes.forEach {
                append("(${MediaStore.MediaColumns.RELATIVE_PATH} IS NULL OR ${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE ?) AND ")
            }
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)")
        }
        val args = buildList {
            relativePathPrefixes.forEach { add("$it%") }
            excludeRelativePathPrefixes.forEach { add("$it%") }
            add(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
            add(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        }.toTypedArray()
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            projection,
            selection,
            args,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, " +
                "${MediaStore.MediaColumns.DATE_TAKEN} DESC, " +
                "${MediaStore.Files.FileColumns._ID} DESC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val widthIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val heightIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val dateTakenIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val dateAddedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val dateModifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val relativePathIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val mediaTypeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val mimeType = cursor.getString(mimeIndex).orEmpty()
                val mediaType = cursor.getInt(mediaTypeIndex)
                val kind = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) {
                    MediaKind.Video
                } else {
                    MediaKind.Image
                }
                val contentUri = if (kind == MediaKind.Video) {
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                } else {
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                }
                val relativePath = cursor.getString(relativePathIndex).orEmpty()
                val matchedLibraryRoot = relativePathPrefixes.firstOrNull(relativePath::startsWith)
                val albumKey = if (matchedLibraryRoot != null) {
                    relativePath.removePrefix(matchedLibraryRoot).trim('/').ifBlank { intakeAlbumName }
                } else {
                    relativePath.trim('/').ifBlank { "全部媒体" }
                }
                items += MediaItem(
                    id = id,
                    uri = contentUri,
                    displayName = cursor.getString(nameIndex).orEmpty(),
                    mimeType = mimeType,
                    albumKey = albumKey,
                    albumName = albumKey.substringAfterLast('/').ifBlank { "全部媒体" },
                    sizeBytes = cursor.getLong(sizeIndex),
                    width = cursor.getInt(widthIndex),
                    height = cursor.getInt(heightIndex),
                    dateTaken = cursor.getLong(dateTakenIndex),
                    dateAdded = normalizeTimestampMillis(cursor.getLong(dateAddedIndex)),
                    dateModified = normalizeDateModifiedMillis(cursor.getLong(dateModifiedIndex)),
                    kind = kind,
                    logicalPath = "/$relativePath${cursor.getString(nameIndex).orEmpty()}",
                )
            }
        }
        return items
    }

    private fun querySourceMetadata(sourceUri: Uri): SourceMediaMetadata {
        val projection = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
        )
        context.contentResolver.query(sourceUri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val displayName = cursor.getStringOrNull(MediaStore.MediaColumns.DISPLAY_NAME)
                    ?: sanitizeFileName("", "")
                val mimeType = cursor.getStringOrNull(MediaStore.MediaColumns.MIME_TYPE)
                    ?: context.contentResolver.getType(sourceUri).orEmpty()
                val dateTaken = cursor.getLongOrZero(MediaStore.MediaColumns.DATE_TAKEN)
                val dateModified = normalizeDateModifiedMillis(
                    cursor.getLongOrZero(MediaStore.MediaColumns.DATE_MODIFIED),
                )
                return SourceMediaMetadata(
                    displayName = displayName,
                    mimeType = mimeType,
                    dateTaken = dateTaken,
                    dateModified = dateModified,
                )
            }
        }
        val fallbackMimeType = context.contentResolver.getType(sourceUri).orEmpty()
        return SourceMediaMetadata(
            displayName = queryDisplayName(sourceUri, fallbackMimeType),
            mimeType = fallbackMimeType,
            dateTaken = 0L,
            dateModified = 0L,
        )
    }

    private fun buildMigrationManifest(state: LibraryExportState): String {
        val tagGroupArray = JSONArray()
        state.tagGroups.forEach { group ->
            tagGroupArray.put(
                JSONObject()
                    .put("name", group.name)
                    .put("isDefault", group.isDefault)
                    .put("sortOrder", group.sortOrder),
            )
        }

        val groupNameById = state.tagGroups.associate { it.id to it.name }
        val tagArray = JSONArray()
        state.tags.forEach { tag ->
            tagArray.put(
                JSONObject()
                    .put("name", tag.name)
                    .put("groupName", groupNameById[tag.groupId] ?: defaultTagGroupName)
                    .put("sortOrder", tag.sortOrder),
            )
        }

        val mediaArray = JSONArray()
        state.media.forEach { item ->
            mediaArray.put(
                JSONObject()
                    .put("archivePath", migrationArchivePath(item))
                    .put("albumKey", item.albumKey)
                    .put("displayName", item.displayName)
                    .put("mimeType", item.mimeType)
                    .put("dateTaken", item.dateTaken)
                    .put("dateAdded", item.dateAdded)
                    .put("dateModified", item.dateModified)
                    .put("width", item.width)
                    .put("height", item.height)
                    .put("sizeBytes", item.sizeBytes)
                    .put(
                        "tags",
                        JSONArray(
                            state.mediaTags[item.id].orEmpty().sortedBy { it.name.lowercase() }.map { tag ->
                                JSONObject()
                                    .put("name", tag.name)
                                    .put("groupName", tag.groupName)
                            },
                        ),
                    ),
            )
        }

        val coversArray = JSONArray()
        state.albumCovers.forEach { (albumKey, mediaId) ->
            state.media.firstOrNull { it.id == mediaId }?.let { coverItem ->
                coversArray.put(
                    JSONObject()
                        .put("albumKey", albumKey)
                        .put("archivePath", migrationArchivePath(coverItem)),
                )
            }
        }

        return JSONObject()
            .put("format", "classify-gallery-migration")
            .put("version", 6)
            .put("exportedAt", System.currentTimeMillis())
            .put("tagGroups", tagGroupArray)
            .put("tags", tagArray)
            .put("media", mediaArray)
            .put("albumCovers", coversArray)
            .toString()
    }

    private fun buildSelectionManifest(items: List<MediaItem>): String {
        val mediaArray = JSONArray()
        items.forEach { item ->
            mediaArray.put(
                JSONObject()
                    .put("archivePath", selectedMediaArchivePath(item))
                    .put("albumKey", item.albumKey)
                    .put("displayName", item.displayName)
                    .put("mimeType", item.mimeType),
            )
        }
        return JSONObject()
            .put("format", "classify-gallery-selection")
            .put("version", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("media", mediaArray)
            .toString()
    }

    private fun parseMigrationManifest(content: String): MigrationManifest {
        val json = JSONObject(content)
        if (json.optString("format") != "classify-gallery-migration") {
            throw IOException("这不是璃空相册的迁移包")
        }

        val groups = json.optJSONArray("tagGroups")?.let { array ->
            buildList {
                repeat(array.length()) { index ->
                    val item = array.getJSONObject(index)
                    add(
                        MigrationTagGroupEntry(
                            name = item.getString("name"),
                            isDefault = item.optBoolean("isDefault", false),
                            sortOrder = item.optInt("sortOrder", index),
                        ),
                    )
                }
            }
        }.orEmpty().ifEmpty {
            listOf(MigrationTagGroupEntry(name = defaultTagGroupName, isDefault = true, sortOrder = 0))
        }

        val tags = parseMigrationTags(json.optJSONArray("tags"))
        val media = json.optJSONArray("media")?.let { array ->
            buildList {
                repeat(array.length()) { index ->
                    val item = array.getJSONObject(index)
                    val dateTaken = item.optLong("dateTaken")
                    val dateModified = item.optLong("dateModified")
                    val dateAdded = item.optLong("dateAdded").takeIf { it > 0L }
                        ?: dateTaken.takeIf { it > 0L }
                        ?: dateModified
                    add(
                        MigrationMediaEntry(
                            archivePath = item.getString("archivePath"),
                            albumKey = item.getString("albumKey"),
                            displayName = item.getString("displayName"),
                            mimeType = item.getString("mimeType"),
                            dateTaken = dateTaken,
                            dateAdded = dateAdded,
                            dateModified = dateModified,
                            width = item.optInt("width"),
                            height = item.optInt("height"),
                            sizeBytes = item.optLong("sizeBytes"),
                            sha256 = item.optString("sha256").takeIf { it.isNotBlank() },
                            tags = parseMediaTags(item.optJSONArray("tags")),
                        ),
                    )
                }
            }
        }.orEmpty()
        val albumCovers = json.optJSONArray("albumCovers")?.let { array ->
            buildList {
                repeat(array.length()) { index ->
                    val item = array.getJSONObject(index)
                    add(
                        MigrationCoverEntry(
                            albumKey = item.getString("albumKey"),
                            archivePath = item.getString("archivePath"),
                        ),
                    )
                }
            }
        }.orEmpty()
        return MigrationManifest(tagGroups = groups, tags = tags, media = media, albumCovers = albumCovers)
    }

    private fun parseMigrationTags(array: JSONArray?): List<MigrationTagEntry> {
        if (array == null) return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                when (val raw = array.get(index)) {
                    is JSONObject -> add(
                        MigrationTagEntry(
                            name = raw.getString("name"),
                            groupName = raw.optString("groupName").ifBlank { defaultTagGroupName },
                            sortOrder = raw.optInt("sortOrder", index),
                        ),
                    )

                    is String -> add(MigrationTagEntry(name = raw, groupName = defaultTagGroupName, sortOrder = index))
                }
            }
        }
    }

    private fun parseMediaTags(array: JSONArray?): List<MigrationTagEntry> {
        if (array == null) return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                when (val raw = array.get(index)) {
                    is JSONObject -> add(
                        MigrationTagEntry(
                            name = raw.getString("name"),
                            groupName = raw.optString("groupName").ifBlank { defaultTagGroupName },
                            sortOrder = raw.optInt("sortOrder", index),
                        ),
                    )

                    is String -> add(MigrationTagEntry(name = raw, groupName = defaultTagGroupName, sortOrder = index))
                }
            }
        }
    }

    private fun migrationArchivePath(item: MediaItem): String {
        val albumPart = item.albumKey.trim('/').ifBlank { intakeAlbumName }
        return "media/$albumPart/${item.displayName}"
    }

    private fun mediaZipEntry(path: String, item: MediaItem): ZipEntry {
        return ZipEntry(path).apply {
            if (item.dateModified > 0L) {
                time = item.dateModified
                lastModifiedTime = FileTime.fromMillis(item.dateModified)
            }
            if (item.createdTimestamp > 0L) {
                creationTime = FileTime.fromMillis(item.createdTimestamp)
            }
            if (item.savedTimestamp > 0L) {
                lastAccessTime = FileTime.fromMillis(item.savedTimestamp)
            }
        }
    }

    private fun selectedMediaArchivePath(item: MediaItem): String {
        val albumPart = item.albumKey.trim('/').ifBlank { "all-media" }
        return "selected/$albumPart/${item.displayName}"
    }

    private fun libraryAlbumRelativePath(albumKey: String): String {
        return "$libraryRootRelativePath${sanitizeAlbumKey(albumKey)}/"
    }

    private fun systemAlbumRelativePath(albumKey: String): String {
        return "Pictures/${sanitizeAlbumKey(albumKey)}/"
    }

    private fun sanitizeAlbumKey(value: String): String {
        val trimmed = value.trim().ifBlank { intakeAlbumName }
        return trimmed
            .split('/')
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(intakeAlbumName) }
            .joinToString("/") { segment ->
                segment.replace(Regex("[\\\\:*?\"<>|]"), "_")
            }
    }

    private fun sanitizeFileName(value: String, mimeType: String): String {
        val clean = value.trim().ifBlank {
            "IMG_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}"
        }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return if (clean.contains('.')) {
            clean
        } else {
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            if (extension.isNullOrBlank()) clean else "$clean.$extension"
        }
    }

    private fun queryDisplayName(uri: Uri, fallbackMimeType: String): String {
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(0).orEmpty()
            }
        }
        return sanitizeFileName("", fallbackMimeType)
    }

    private fun formatTimestamp(value: Long): String {
        if (value <= 0L) return "未知"
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(value))
    }

    private fun normalizeTimestampMillis(value: Long): Long {
        if (value <= 0L) return 0L
        return if (value < 10_000_000_000L) {
            value * 1000L
        } else {
            value
        }
    }

    private fun normalizeDateModifiedMillis(value: Long): Long = normalizeTimestampMillis(value)

    private fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.getDefault(), "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.getDefault(), "%.2f GB", gb)
    }
}

private data class SourceMediaMetadata(
    val displayName: String,
    val mimeType: String,
    val dateTaken: Long,
    val dateModified: Long,
)

private data class ImportedMigrationMedia(
    val item: MediaItem,
    val sha256: String?,
)

private data class ExportTag(
    val name: String,
    val groupName: String,
    val sortOrder: Int = 0,
)

private data class LibraryExportState(
    val media: List<MediaItem>,
    val tagGroups: List<TagGroupEntity>,
    val tags: List<TagEntity>,
    val mediaTags: Map<Long, Set<ExportTag>>,
    val albumCovers: Map<String, Long>,
)

private data class MigrationManifest(
    val tagGroups: List<MigrationTagGroupEntry>,
    val tags: List<MigrationTagEntry>,
    val media: List<MigrationMediaEntry>,
    val albumCovers: List<MigrationCoverEntry>,
)

private data class MigrationTagGroupEntry(
    val name: String,
    val isDefault: Boolean,
    val sortOrder: Int,
)

private data class MigrationTagEntry(
    val name: String,
    val groupName: String,
    val sortOrder: Int = 0,
)

private data class MigrationMediaEntry(
    val archivePath: String,
    val albumKey: String,
    val displayName: String,
    val mimeType: String,
    val dateTaken: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val sha256: String?,
    val tags: List<MigrationTagEntry>,
)

private data class MigrationCoverEntry(
    val albumKey: String,
    val archivePath: String,
)

private fun android.database.Cursor.getStringOrNull(columnName: String): String? {
    val index = getColumnIndex(columnName)
    return if (index >= 0 && !isNull(index)) getString(index) else null
}

private fun android.database.Cursor.getLongOrZero(columnName: String): Long {
    val index = getColumnIndex(columnName)
    return if (index >= 0 && !isNull(index)) getLong(index) else 0L
}

private fun ByteArray.toHexString(): String = joinToString("") { byte ->
    "%02x".format(byte.toInt() and 0xff)
}
