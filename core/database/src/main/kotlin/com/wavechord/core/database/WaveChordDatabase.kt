package com.wavechord.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SubscribedFeedEntity::class,
        DiscoveryCacheEntity::class,
        LocalTrackEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        FavoriteEntity::class,
        PlaybackHistoryEntity::class,
        OfflineDownloadEntity::class,
        OfflineVideoEntity::class,
        LyricsCacheEntity::class,
        AppSettingsEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class WaveChordDatabase : RoomDatabase() {
    abstract fun feedDao(): FeedDao
    abstract fun discoveryCacheDao(): DiscoveryCacheDao
    abstract fun localTrackDao(): LocalTrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadDao(): DownloadDao
    abstract fun offlineVideoDao(): OfflineVideoDao
    abstract fun lyricsCacheDao(): LyricsCacheDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        @Volatile
        private var instance: WaveChordDatabase? = null

        fun getInstance(context: Context): WaveChordDatabase = instance ?: synchronized(this) {
            instance ?: buildPersistent(context).also { instance = it }
        }
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscribed_feeds ADD COLUMN isAccountSubscription INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subscribed_feeds ADD COLUMN accountSessionId TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `offline_videos` (
                        `mediaId` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `thumbnailUrl` TEXT,
                        `selectedVariantId` TEXT NOT NULL,
                        `variantsJson` TEXT NOT NULL,
                        `localFilePath` TEXT,
                        `bytesDownloaded` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `downloadSpeedBytesPerSec` INTEGER NOT NULL,
                        `estimatedRemainingMs` INTEGER,
                        `durationMs` INTEGER NOT NULL,
                        `lastPlaybackPositionMs` INTEGER NOT NULL,
                        `authorizationState` TEXT NOT NULL,
                        `authorizationEvidence` TEXT,
                        `licenseReference` TEXT,
                        `status` TEXT NOT NULL,
                        `errorMessage` TEXT,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`mediaId`, `ownerUserId`)
                    )""".trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_videos_ownerUserId_status` ON `offline_videos` (`ownerUserId`, `status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_videos_authorizationState` ON `offline_videos` (`authorizationState`)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE offline_videos ADD COLUMN downloadRequestId TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_videos_downloadRequestId` ON `offline_videos` (`downloadRequestId`)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE offline_downloads ADD COLUMN streamUrl TEXT")
                db.execSQL("ALTER TABLE offline_downloads ADD COLUMN mimeType TEXT")
                db.execSQL("ALTER TABLE offline_downloads ADD COLUMN isDownloadable INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE offline_downloads ADD COLUMN licenseUrl TEXT")
            }
        }

        fun buildPersistent(context: Context): WaveChordDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WaveChordDatabase::class.java,
                "wavechord.db",
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()

        fun buildInMemory(context: Context): WaveChordDatabase =
            Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                WaveChordDatabase::class.java,
            )
                .allowMainThreadQueries()
                .build()
    }
}
