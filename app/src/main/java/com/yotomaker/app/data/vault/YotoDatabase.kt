package com.yotomaker.app.data.vault

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.yotomaker.app.data.cloud.CloudTypeConverters
import com.yotomaker.app.data.cloud.DraftDao
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import com.yotomaker.app.data.cloud.PodcastFeedDao
import com.yotomaker.app.data.cloud.PodcastFeedEntity
import com.yotomaker.app.data.cloud.TrackDraftEntity

@Database(
    entities = [
        SavedCardEntity::class,
        PlaylistDraftEntity::class,
        TrackDraftEntity::class,
        PodcastFeedEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
@TypeConverters(CloudTypeConverters::class)
abstract class YotoDatabase : RoomDatabase() {
    abstract fun savedCardDao(): SavedCardDao
    abstract fun draftDao(): DraftDao
    abstract fun podcastFeedDao(): PodcastFeedDao

    companion object {
        const val DATABASE_NAME = "yoto_vault.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_drafts` (
                        `id` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `editingCardId` TEXT,
                        `coverIcon16x16` TEXT,
                        `publishedCardId` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_drafts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `draftId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `icon16x16` TEXT,
                        `sourceType` TEXT NOT NULL,
                        `localUriOrPath` TEXT,
                        `remoteUrl` TEXT,
                        `mimeType` TEXT,
                        `durationSec` INTEGER,
                        `fileSizeBytes` INTEGER,
                        `uploadStatus` TEXT NOT NULL,
                        `transcodedSha256` TEXT,
                        `transcodedFormat` TEXT,
                        `transcodedSize` INTEGER,
                        `transcodedDuration` INTEGER,
                        `errorMessage` TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_track_drafts_draftId_position` ON `track_drafts` (`draftId`, `position`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `podcast_feeds` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `rssUrl` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_podcast_feeds_rssUrl` ON `podcast_feeds` (`rssUrl`)",
                )
            }
        }

        @Volatile
        private var instance: YotoDatabase? = null

        fun getInstance(context: Context): YotoDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    YotoDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
