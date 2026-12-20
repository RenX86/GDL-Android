package com.renx86.gdlapp.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DownloadHistoryEntity::class,
        TrackedCreatorEntity::class,
        DiscoveredPostEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadHistoryDao(): DownloadHistoryDao
    abstract fun trackedCreatorDao(): TrackedCreatorDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_history_timestamp` ON `download_history` (`timestamp`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tracked_creators` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `profileUrl` TEXT NOT NULL,
                        `isTracked` INTEGER NOT NULL,
                        `isDismissedSuggestion` INTEGER NOT NULL,
                        `lastSeenPostId` TEXT,
                        `lastSeenPostDate` INTEGER,
                        `lastCheckedAt` INTEGER,
                        `lastError` TEXT,
                        `addedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_tracked_creators_platform_username` ON `tracked_creators` (`platform`, `username`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tracked_creators_isTracked` ON `tracked_creators` (`isTracked`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `discovered_posts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `creatorId` INTEGER NOT NULL,
                        `postId` TEXT NOT NULL,
                        `shortId` TEXT NOT NULL,
                        `postUrl` TEXT NOT NULL,
                        `contentType` TEXT NOT NULL,
                        `thumbnailUrl` TEXT,
                        `caption` TEXT NOT NULL,
                        `mediaCount` INTEGER NOT NULL,
                        `postDate` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `discoveredAt` INTEGER NOT NULL,
                        FOREIGN KEY(`creatorId`) REFERENCES `tracked_creators`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_discovered_posts_creatorId_postId` ON `discovered_posts` (`creatorId`, `postId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_discovered_posts_creatorId_status` ON `discovered_posts` (`creatorId`, `status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_discovered_posts_postDate` ON `discovered_posts` (`postDate`)"
                )
            }
        }
    }
}
