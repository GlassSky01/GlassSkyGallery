package com.glasssky.privateapp.glassskygallery.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TagGroupEntity::class,
        TagEntity::class,
        MediaTagCrossRef::class,
        AlbumCoverEntity::class,
        MediaMetadataEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tag_groups` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_tag_groups_name` ON `tag_groups` (`name`)",
                )
                database.execSQL(
                    "INSERT INTO `tag_groups` (`id`, `name`, `isDefault`, `createdAt`) VALUES (1, '默认', 1, $now)",
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tags_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `groupId` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    """
                    INSERT INTO `tags_new` (`id`, `name`, `groupId`, `createdAt`)
                    SELECT `id`, `name`, 1, `createdAt` FROM `tags`
                    """.trimIndent(),
                )
                database.execSQL("DROP TABLE `tags`")
                database.execSQL("ALTER TABLE `tags_new` RENAME TO `tags`")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tags_groupId` ON `tags` (`groupId`)",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_metadata` (
                        `mediaId` INTEGER NOT NULL,
                        `dateTaken` INTEGER NOT NULL,
                        `dateAdded` INTEGER NOT NULL,
                        `dateModified` INTEGER NOT NULL,
                        PRIMARY KEY(`mediaId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tag_groups` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `media_metadata` ADD COLUMN `sizeBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `media_metadata` ADD COLUMN `sha256` TEXT")
                db.execSQL("UPDATE `tag_groups` SET `sortOrder` = `id`")
                db.execSQL("UPDATE `tag_groups` SET `sortOrder` = 0 WHERE `isDefault` = 1")
                db.execSQL("UPDATE `tags` SET `sortOrder` = `id`")
            }
        }
        fun create(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context,
                AppDatabase::class.java,
                "classify_gallery.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
        }
    }
}
