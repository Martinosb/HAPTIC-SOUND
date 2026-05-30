package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY playCount DESC, title ASC")
    fun getAllTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): Track?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: Track)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<Track>)

    @Update
    suspend fun updateTrack(track: Track)

    @Query("UPDATE tracks SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setTrackFavorite(id: String, isFavorite: Boolean)

    @Query("UPDATE tracks SET playCount = playCount + 1 WHERE id = :id")
    suspend fun incrementPlayCount(id: String)

    @Query("SELECT * FROM calibration_settings WHERE id = 1 LIMIT 1")
    fun getCalibration(): Flow<HapticCalibration?>

    @Query("SELECT * FROM calibration_settings WHERE id = 1 LIMIT 1")
    suspend fun getCalibrationDirect(): HapticCalibration?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateCalibration(calibration: HapticCalibration)

    @Query("DELETE FROM tracks WHERE id NOT LIKE 'local_%'")
    suspend fun deleteNonLocalTracks()
}
