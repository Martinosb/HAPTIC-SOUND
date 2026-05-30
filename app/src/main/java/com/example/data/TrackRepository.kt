package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull

class TrackRepository(private val trackDao: TrackDao) {
    val allTracks: Flow<List<Track>> = trackDao.getAllTracks()
    val calibration: Flow<HapticCalibration?> = trackDao.getCalibration()

    suspend fun addTrack(track: Track) {
        trackDao.insertTrack(track)
    }

    suspend fun setTrackFavorite(id: String, isFavorite: Boolean) {
        trackDao.setTrackFavorite(id, isFavorite)
    }

    suspend fun incrementPlayCount(id: String) {
        trackDao.incrementPlayCount(id)
    }

    suspend fun getCalibrationDirect(): HapticCalibration {
        return trackDao.getCalibrationDirect() ?: HapticCalibration()
    }

    suspend fun updateCalibration(calibration: HapticCalibration) {
        trackDao.insertOrUpdateCalibration(calibration)
    }

    suspend fun seedDatabaseIfEmpty() {
        // Cleanly delete all non-local tracks to remove stock/preset audios completely
        trackDao.deleteNonLocalTracks()

        // Check if calibration table contains the default row, seed if missing
        if (trackDao.getCalibrationDirect() == null) {
            trackDao.insertOrUpdateCalibration(HapticCalibration())
        }
    }
}
