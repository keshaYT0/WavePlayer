package com.waveplayer.app.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadedTrackDao {
    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<DownloadedTrackEntity>>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    suspend fun getAll(): List<DownloadedTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM downloaded_tracks WHERE id = :id)")
    suspend fun exists(id: String): Boolean
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrackToPlaylist(entry: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY addedAt DESC")
    fun observeTrackIdsForPlaylist(playlistId: Long): Flow<List<String>>

    @Query("SELECT * FROM playlist_tracks")
    fun observeAllEntries(): Flow<List<PlaylistTrackEntity>>
}

@Dao
interface TrackStatsDao {
    @Query("SELECT * FROM track_stats")
    fun observeAll(): Flow<List<TrackStatsEntity>>

    @Query("SELECT * FROM track_stats WHERE trackId = :trackId")
    suspend fun getById(trackId: String): TrackStatsEntity?

    @Query("SELECT trackId FROM track_stats WHERE isFavorite = 1")
    fun observeFavoriteIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stats: TrackStatsEntity)
}

@Dao
interface CachedLyricsDao {
    @Query("SELECT * FROM cached_lyrics WHERE trackId = :trackId")
    suspend fun getByTrackId(trackId: String): CachedLyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CachedLyricsEntity)

    @Query("DELETE FROM cached_lyrics WHERE trackId = :trackId")
    suspend fun delete(trackId: String)
}

@Dao
interface EqPresetDao {
    @Query("SELECT * FROM eq_presets ORDER BY name ASC")
    fun observeAll(): Flow<List<EqPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: EqPresetEntity)

    @Query("DELETE FROM eq_presets WHERE name = :name")
    suspend fun delete(name: String)
}

@Database(
    entities = [
        DownloadedTrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        TrackStatsEntity::class,
        CachedLyricsEntity::class,
        EqPresetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WaveDatabase : RoomDatabase() {
    abstract fun downloadedTrackDao(): DownloadedTrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun trackStatsDao(): TrackStatsDao
    abstract fun cachedLyricsDao(): CachedLyricsDao
    abstract fun eqPresetDao(): EqPresetDao

    companion object {
        @Volatile
        private var INSTANCE: WaveDatabase? = null

        fun getInstance(context: Context): WaveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WaveDatabase::class.java,
                    "waveplayer.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
