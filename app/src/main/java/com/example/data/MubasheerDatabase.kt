package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SavedPageEntity::class,
        HistoryEntity::class,
        BookmarkEntity::class,
        ShortcutEntity::class,
        DownloadEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class MubasheerDatabase : RoomDatabase() {
    abstract fun savedPageDao(): SavedPageDao
    abstract fun historyDao(): HistoryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun shortcutDao(): ShortcutDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var instance: MubasheerDatabase? = null

        /**
         * Preserves 100% of existing `saved_pages` rows from version 1 installs
         * while adding history, bookmarks, homepage shortcuts, and downloads tables.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `history_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `visitedAtMillis` INTEGER NOT NULL,
                        `visitCount` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_entries_url` ON `history_entries` (`url`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_entries_visitedAtMillis` ON `history_entries` (`visitedAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bookmarks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `folder` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_bookmarks_url` ON `bookmarks` (`url`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shortcuts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_shortcuts_url` ON `shortcuts` (`url`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `downloadManagerId` INTEGER NOT NULL,
                        `localUri` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_createdAtMillis` ON `downloads` (`createdAtMillis`)")
            }
        }

        /**
         * Preserves 100% of existing `saved_pages`, history, bookmarks, shortcuts, and downloads
         * while adding indexed chapter-number and novel-identity columns for reliable offline sorting,
         * duplicate prevention, and Previous/Next chapter navigation.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `saved_pages` ADD COLUMN `chapterNumber` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `saved_pages` ADD COLUMN `novelKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `saved_pages` ADD COLUMN `normalizedUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `saved_pages` ADD COLUMN `contentHash` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_saved_pages_novelKey_chapterNumber` ON `saved_pages` (`novelKey`, `chapterNumber`)",
                )
            }
        }

        fun getInstance(context: Context): MubasheerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MubasheerDatabase::class.java,
                    "mubasheer_offline.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
