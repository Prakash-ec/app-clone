package com.wavechord.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        LyricsCacheEntity::class,
        AppSettingsEntity::class,
    ],
    version = 1,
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
    abstract fun lyricsCacheDao(): LyricsCacheDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        fun buildPersistent(context: Context): WaveChordDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WaveChordDatabase::class.java,
                "wavechord.db",
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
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
