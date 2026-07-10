package com.glasssky.privateapp.classifygallery.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TagGroupEntity::class, TagEntity::class, MediaTagCrossRef::class, AlbumCoverEntity::class],
    version = 2,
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

        fun create(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context,
                AppDatabase::class.java,
                "classify_gallery.db",
            ).addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
