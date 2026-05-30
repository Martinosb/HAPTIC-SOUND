package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.HapticCalibration
import com.example.data.Track
import com.example.data.TrackRepository
import com.example.engine.HapticSoundEngine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HapticSoundViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val trackDao = database.trackDao()
    private val repository = TrackRepository(trackDao)

    // Master list of tracks, reactive Room flows
    val tracks: StateFlow<List<Track>> = repository.allTracks
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val calibration: StateFlow<HapticCalibration?> = repository.calibration
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HapticCalibration()
        )

    // Bridge core physical playback signals
    private val hapticEngine = HapticSoundEngine(application, repository)
    val isPlaying: StateFlow<Boolean> = hapticEngine.isPlaying
    val activeTrack: StateFlow<Track?> = hapticEngine.activeTrack
    val playbackProgressSec: StateFlow<Int> = hapticEngine.playbackProgressSec
    val isHapticSyncActive: StateFlow<Boolean> = hapticEngine.isHapticSyncActive
    val isSpatialSoundActive: StateFlow<Boolean> = hapticEngine.isSpatialSoundActive
    val spatialYawOffset: StateFlow<Float> = hapticEngine.spatialYawOffset

    init {
        viewModelScope.launch {
            // Seed default tracks and configuration settings first thing during loading
            repository.seedDatabaseIfEmpty()
            
            // Set the default track pre-selected but in a paused/idle state for safe launch!
            val seedTracks = repository.allTracks.firstOrNull() ?: emptyList()
            if (activeTrack.value == null && seedTracks.isNotEmpty()) {
                hapticEngine.selectTrack(seedTracks.first())
            }
        }
    }

    fun playTrack(track: Track) {
        hapticEngine.playTrack(track)
    }

    fun togglePlayback() {
        hapticEngine.togglePlayback()
    }

    fun seekTo(seconds: Int) {
        hapticEngine.seekTo(seconds)
    }

    fun playNext() {
        val list = tracks.value
        val current = activeTrack.value
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == current?.id }
        val nextTrack = if (index == -1 || index == list.size - 1) {
            list.first()
        } else {
            list[index + 1]
        }
        playTrack(nextTrack)
    }

    fun playPrevious() {
        val list = tracks.value
        val current = activeTrack.value
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == current?.id }
        val prevTrack = if (index == -1 || index == 0) {
            list.last()
        } else {
            list[index - 1]
        }
        playTrack(prevTrack)
    }

    fun toggleHapticSync() {
        hapticEngine.toggleHapticSync()
    }

    fun toggleSpatialSound() {
        hapticEngine.toggleSpatialSound()
    }

    fun triggerTestPulse() {
        // Trigger a vibrant 120ms burst with 220 amplitude scaled by volume
        hapticEngine.triggerTestPulse(120, 220)
    }

    fun toggleTrackFavorite(track: Track) {
        viewModelScope.launch {
            repository.setTrackFavorite(track.id, !track.isFavorite)
        }
    }

    fun updateCalibrationIntensity(percent: Int) {
        viewModelScope.launch {
            val current = calibration.value ?: HapticCalibration()
            val updated = current.copy(intensityPercent = percent.coerceIn(0, 100))
            repository.updateCalibration(updated)
            // Gently pulse to let user feel the new intensity target instantly!
            hapticEngine.triggerTestPulse(60, (255 * (percent / 100f)).toInt())
        }
    }

    fun updateCalibrationFrequencyResponse(response: String) {
        viewModelScope.launch {
            val current = calibration.value ?: HapticCalibration()
            val updated = current.copy(frequencyResponse = response)
            repository.updateCalibration(updated)
            // Snappy pulse in tight mode, longer hum in wide
            val duration = when (response) {
                "Tight" -> 40L
                "Bass-Focus" -> 80L
                else -> 150L
            }
            hapticEngine.triggerTestPulse(duration, 200)
        }
    }

    fun updateCalibrationSignature(signature: String) {
        viewModelScope.launch {
            val current = calibration.value ?: HapticCalibration()
            val updated = current.copy(signatureName = signature)
            repository.updateCalibration(updated)
            
            // Custom click signatures to match name
            when (signature) {
                "Sharp Bass" -> hapticEngine.triggerTestPulse(40, 255)
                "Smooth Rhythm" -> hapticEngine.triggerTestPulse(160, 140)
                "Dynamic Sweep" -> {
                    hapticEngine.triggerTestPulse(30, 80)
                    kotlinx.coroutines.delay(50)
                    hapticEngine.triggerTestPulse(80, 220)
                }
            }
        }
    }

    fun importUserTrack(uri: android.net.Uri, displayName: String) {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>().applicationContext
                var title = displayName.substringBeforeLast(".")
                var artist = "Local Device"
                var duration = 180
                var genre = "Imported Music"

                try {
                    val retriever = android.media.MediaMetadataRetriever()
                    retriever.setDataSource(context, uri)
                    val metaTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                    val metaArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    val metaDuration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val metaGenre = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_GENRE)

                    if (!metaTitle.isNullOrEmpty()) title = metaTitle
                    if (!metaArtist.isNullOrEmpty()) artist = metaArtist
                    if (!metaGenre.isNullOrEmpty()) genre = metaGenre
                    if (!metaDuration.isNullOrEmpty()) {
                        duration = (metaDuration.toLong() / 1000).toInt()
                    }
                    retriever.release()
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                // Robust Stream Copy to bypass all system transient Content URI read permissions
                var finalAudioSource = uri.toString()
                try {
                    val internalFileName = "imported_${System.currentTimeMillis()}_" + displayName.replace("\\s+".toRegex(), "_")
                    val destFile = java.io.File(context.filesDir, internalFileName)
                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        destFile.outputStream().use { outputStream ->
                            inputStream.copyTo(outputStream)
                        }
                    }
                    if (destFile.exists() && destFile.length() > 0) {
                        finalAudioSource = destFile.absolutePath
                    }
                } catch (copyEx: Exception) {
                    copyEx.printStackTrace()
                }

                // Cyber color options
                val colors = listOf(
                    "#BD00FF" to "#00EEFC",
                    "#FFB1C3" to "#005F73",
                    "#E7006E" to "#00EEFC",
                    "#FFB4AB" to "#00EEFC"
                )
                val randomColorPair = colors.random()

                val newTrack = Track(
                    id = "local_" + System.currentTimeMillis(),
                    title = title,
                    artist = artist,
                    durationSeconds = duration,
                    bpm = listOf(110, 120, 128, 140).random(),
                    genre = genre,
                    primaryColorHex = randomColorPair.first,
                    secondaryColorHex = randomColorPair.second,
                    audioUri = finalAudioSource
                )

                repository.addTrack(newTrack)
                
                // Live switch and play
                playTrack(newTrack)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        hapticEngine.release()
    }
}
