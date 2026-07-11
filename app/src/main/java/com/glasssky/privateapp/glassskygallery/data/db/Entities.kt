package com.glasssky.privateapp.glassskygallery.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tag_groups",
    indices = [Index(value = ["name"], unique = true)],
)
data class TagGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "tags",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["groupId"]),
    ],
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val groupId: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
)

@Entity(tableName = "media_tags", primaryKeys = ["mediaId", "tagId"])
data class MediaTagCrossRef(
    val mediaId: Long,
    val tagId: Long,
)

@Entity(tableName = "album_covers")
data class AlbumCoverEntity(
    @PrimaryKey val albumKey: String,
    val mediaId: Long,
)

@Entity(tableName = "media_metadata")
data class MediaMetadataEntity(
    @PrimaryKey val mediaId: Long,
    val dateTaken: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val sizeBytes: Long = 0L,
    val sha256: String? = null,
)
