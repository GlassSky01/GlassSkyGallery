package com.glasssky.privateapp.glassskygallery.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM tag_groups ORDER BY sortOrder ASC, id ASC")
    fun observeTagGroups(): Flow<List<TagGroupEntity>>

    @Query("SELECT * FROM tags ORDER BY groupId ASC, sortOrder ASC, id ASC")
    fun observeTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM media_tags")
    fun observeMediaTags(): Flow<List<MediaTagCrossRef>>

    @Query("SELECT * FROM album_covers")
    fun observeAlbumCovers(): Flow<List<AlbumCoverEntity>>

    @Query("SELECT * FROM media_metadata")
    fun observeMediaMetadata(): Flow<List<MediaMetadataEntity>>

    @Query("SELECT * FROM tag_groups ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllTagGroups(): List<TagGroupEntity>

    @Query("SELECT * FROM tags ORDER BY groupId ASC, sortOrder ASC, id ASC")
    suspend fun getAllTags(): List<TagEntity>

    @Query("SELECT * FROM media_tags")
    suspend fun getAllMediaTags(): List<MediaTagCrossRef>

    @Query("SELECT * FROM album_covers")
    suspend fun getAllAlbumCovers(): List<AlbumCoverEntity>

    @Query("SELECT * FROM media_metadata")
    suspend fun getAllMediaMetadata(): List<MediaMetadataEntity>

    @Query("SELECT * FROM tag_groups WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultTagGroup(): TagGroupEntity?

    @Query("SELECT * FROM tag_groups WHERE id = :groupId LIMIT 1")
    suspend fun getTagGroup(groupId: Long): TagGroupEntity?

    @Query("SELECT * FROM tags WHERE id = :tagId LIMIT 1")
    suspend fun getTag(tagId: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE groupId = :groupId ORDER BY sortOrder ASC, id ASC")
    suspend fun getTagsByGroupId(groupId: Long): List<TagEntity>

    @Query("SELECT tagId FROM media_tags WHERE mediaId = :mediaId")
    suspend fun getTagIdsForMedia(mediaId: Long): List<Long>

    @Query("SELECT id FROM tags WHERE name = :name LIMIT 1")
    suspend fun findTagIdByName(name: String): Long?

    @Query("SELECT id FROM tag_groups WHERE name = :name LIMIT 1")
    suspend fun findTagGroupIdByName(name: String): Long?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM tag_groups")
    suspend fun nextTagGroupSortOrder(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM tags WHERE groupId = :groupId")
    suspend fun nextTagSortOrder(groupId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTagGroup(group: TagGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaTags(items: List<MediaTagCrossRef>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlbumCover(item: AlbumCoverEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaMetadata(item: MediaMetadataEntity)

    @Query("UPDATE tag_groups SET name = :name WHERE id = :groupId")
    suspend fun renameTagGroup(groupId: Long, name: String)

    @Query("UPDATE tags SET name = :name WHERE id = :tagId")
    suspend fun renameTag(tagId: Long, name: String)

    @Query("UPDATE tags SET groupId = :groupId, sortOrder = :sortOrder WHERE id = :tagId")
    suspend fun moveTagToGroup(tagId: Long, groupId: Long, sortOrder: Int)

    @Query("UPDATE tag_groups SET sortOrder = :sortOrder WHERE id = :groupId")
    suspend fun updateTagGroupSortOrder(groupId: Long, sortOrder: Int)

    @Query("UPDATE tags SET sortOrder = :sortOrder WHERE id = :tagId")
    suspend fun updateTagSortOrder(tagId: Long, sortOrder: Int)

    @Query("DELETE FROM media_tags WHERE mediaId = :mediaId")
    suspend fun deleteMediaTagsForMedia(mediaId: Long)

    @Query("DELETE FROM media_tags WHERE mediaId IN (:mediaIds)")
    suspend fun deleteMediaTagsForMediaIds(mediaIds: List<Long>)

    @Query("DELETE FROM media_tags WHERE tagId = :tagId")
    suspend fun deleteMediaTagsForTag(tagId: Long)

    @Query("DELETE FROM media_tags WHERE tagId IN (:tagIds)")
    suspend fun deleteMediaTagsForTags(tagIds: List<Long>)

    @Query("DELETE FROM media_tags WHERE mediaId IN (:mediaIds) AND tagId IN (:tagIds)")
    suspend fun removeTagsFromMediaIds(mediaIds: List<Long>, tagIds: Set<Long>)

    @Query("DELETE FROM media_tags WHERE mediaId NOT IN (:validMediaIds)")
    suspend fun deleteTagsForMissingMedia(validMediaIds: List<Long>)

    @Query("DELETE FROM album_covers WHERE mediaId NOT IN (:validMediaIds)")
    suspend fun deleteAlbumCoversForMissingMedia(validMediaIds: List<Long>)

    @Query("DELETE FROM media_metadata WHERE mediaId NOT IN (:validMediaIds)")
    suspend fun deleteMetadataForMissingMedia(validMediaIds: List<Long>)

    @Query("DELETE FROM media_tags")
    suspend fun deleteAllMediaTags()

    @Query("DELETE FROM album_covers")
    suspend fun deleteAllAlbumCovers()

    @Query("DELETE FROM media_metadata")
    suspend fun deleteAllMediaMetadata()

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteTagById(tagId: Long)

    @Query("DELETE FROM tags WHERE groupId = :groupId")
    suspend fun deleteTagsByGroupId(groupId: Long)

    @Query("DELETE FROM tag_groups WHERE id = :groupId")
    suspend fun deleteTagGroupById(groupId: Long)

    @Transaction
    suspend fun replaceTagsForMedia(mediaId: Long, tagIds: Set<Long>) {
        deleteMediaTagsForMedia(mediaId)
        if (tagIds.isNotEmpty()) {
            upsertMediaTags(tagIds.map { MediaTagCrossRef(mediaId = mediaId, tagId = it) })
        }
    }

    @Transaction
    suspend fun replaceTagsForMediaIds(mediaIds: List<Long>, tagIds: Set<Long>) {
        deleteMediaTagsForMediaIds(mediaIds)
        if (tagIds.isNotEmpty()) {
            upsertMediaTags(
                mediaIds.flatMap { mediaId ->
                    tagIds.map { tagId -> MediaTagCrossRef(mediaId = mediaId, tagId = tagId) }
                },
            )
        }
    }

    @Transaction
    suspend fun deleteTag(tagId: Long) {
        deleteMediaTagsForTag(tagId)
        deleteTagById(tagId)
    }

    @Transaction
    suspend fun reorderTagGroups(groupIds: List<Long>) {
        groupIds.forEachIndexed { index, groupId -> updateTagGroupSortOrder(groupId, index) }
    }

    @Transaction
    suspend fun moveAndReorderTag(tagId: Long, targetGroupId: Long, orderedTagIds: List<Long>) {
        moveTagToGroup(tagId, targetGroupId, orderedTagIds.indexOf(tagId).coerceAtLeast(0))
        orderedTagIds.forEachIndexed { index, id -> updateTagSortOrder(id, index) }
    }

    @Transaction
    suspend fun deleteTagGroup(groupId: Long) {
        val tags = getTagsByGroupId(groupId)
        val tagIds = tags.map { it.id }
        if (tagIds.isNotEmpty()) {
            deleteMediaTagsForTags(tagIds)
        }
        deleteTagsByGroupId(groupId)
        deleteTagGroupById(groupId)
    }
}
