package com.example.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.ToneGenerator
import android.media.audiofx.Visualizer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.data.HapticCalibration
import com.example.data.Track
import com.example.data.TrackRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

class HapticSoundEngine(
    private val context: Context,
    private val repository: TrackRepository
) : SensorEventListener {
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _activeTrack = MutableStateFlow<Track?>(null)
    val activeTrack: StateFlow<Track?> = _activeTrack.asStateFlow()

    private val _playbackProgressSec = MutableStateFlow(0)
    val playbackProgressSec: StateFlow<Int> = _playbackProgressSec.asStateFlow()

    private val _isHapticSyncActive = MutableStateFlow(true)
    val isHapticSyncActive: StateFlow<Boolean> = _isHapticSyncActive.asStateFlow()

    private val _isSpatialSoundActive = MutableStateFlow(false)
    val isSpatialSoundActive: StateFlow<Boolean> = _isSpatialSoundActive.asStateFlow()

    private val _spatialYawOffset = MutableStateFlow(0f)
    val spatialYawOffset: StateFlow<Float> = _spatialYawOffset.asStateFlow()

    private var sequencerJob: Job? = null
    private val engineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // Low-latency ToneGenerator for clean procedural audio bleeps/synth loops
    private var toneGenerator: ToneGenerator? = null
    private var mediaPlayer: android.media.MediaPlayer? = null
    private var visualizer: Visualizer? = null
    private var isVisualizerActive = false

    // Custom high-fidelity decoders and low-level system AudioTrack configurations
    private var playbackJob: Job? = null
    private var audioTrack: AudioTrack? = null
    @Volatile private var isPcmPlaying = false
    @Volatile private var pcmSeekTargetSec = -1

    // Pre-allocated circular ring-buffers to achieve zero-allocation during hot CPU DSP frames
    private val leftDelayBuffer = FloatArray(128)
    private val rightDelayBuffer = FloatArray(128)
    private var delayIndex = 0
    private var leftFilterState = 0.0f
    private var rightFilterState = 0.0f

    // Exponential moving average (EMA) smoothing variables to remove jitter
    private var smoothedYaw = 0.0f
    private var isSmoothedYawInitialized = false
    private val EMA_BETA = 0.12f

    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null
    private var baselineYaw: Float? = null
    private var virtualizerEffect: Virtualizer? = null

    // High performance reactive calibration cache to prevent DB queries blocking low-latency audio loops
    private var cachedCalibration = HapticCalibration()

    // Fetch the correct Vibrator instance depending on Android API versions
    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    } catch (e: Exception) {
        null
    }

    init {
        // Disabling stock DTMF Tone Generator completely to provide zero-bleep official music player operation
        toneGenerator = null

        try {
            sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ORIENTATION)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Keep local memory-cached calibration perfectly synced with Room database flows
        engineScope.launch {
            repository.calibration.collect { calibr ->
                if (calibr != null) {
                    cachedCalibration = calibr
                }
            }
        }
    }

    fun toggleHapticSync() {
        _isHapticSyncActive.value = !_isHapticSyncActive.value
        // Trigger a tiny premium tactile response showing state transitions
        triggerTestPulse(35, 180)
    }

    fun selectTrack(track: Track) {
        stopPlaySequencer()
        _activeTrack.value = track
        _isPlaying.value = false
        _playbackProgressSec.value = 0
    }

    fun playTrack(track: Track) {
        // Stop current if active
        stopPlaySequencer()

        _activeTrack.value = track
        _isPlaying.value = true
        _playbackProgressSec.value = 0

        engineScope.launch {
            repository.incrementPlayCount(track.id)
        }

        startPlaySequencer(track)
    }

    fun togglePlayback() {
        val currentTrack = _activeTrack.value
        if (currentTrack != null) {
            if (_isPlaying.value) {
                pausePlayback()
            } else {
                _isPlaying.value = true
                startPlaySequencer(currentTrack)
            }
        }
    }

    fun pausePlayback() {
        _isPlaying.value = false
        stopPlaySequencer()
    }

    fun seekTo(seconds: Int) {
        val currentTrack = _activeTrack.value ?: return
        try {
            if (isPcmPlaying) {
                pcmSeekTargetSec = seconds
                _playbackProgressSec.value = seconds.coerceIn(0, currentTrack.durationSeconds)
            } else {
                mediaPlayer?.let { player ->
                    player.seekTo(seconds * 1000)
                    _playbackProgressSec.value = seconds.coerceIn(0, currentTrack.durationSeconds)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun playLocalAudio(uriString: String) {
        try {
            stopMediaPlayer()
            
            // For standard stereo files, use the rock-solid MediaPlayer to guarantee audio output
            if (!_isSpatialSoundActive.value) {
                fallbackToMediaPlayer(uriString)
                return
            }
            
            // Re-initialize custom DSP coefficients and delay buffers to make transitions pure
            delayIndex = 0
            leftFilterState = 0.0f
            rightFilterState = 0.0f
            for (i in 0 until 128) {
                leftDelayBuffer[i] = 0.0f
                rightDelayBuffer[i] = 0.0f
            }
            
            isPcmPlaying = true
            pcmSeekTargetSec = -1
            
            playbackJob = engineScope.launch(Dispatchers.IO) {
                var extractor: MediaExtractor? = null
                var codec: MediaCodec? = null
                var outTrack: AudioTrack? = null
                
                try {
                    extractor = MediaExtractor()
                    if (uriString.startsWith("/")) {
                        extractor.setDataSource(context, android.net.Uri.fromFile(java.io.File(uriString)), null)
                    } else {
                        extractor.setDataSource(context, android.net.Uri.parse(uriString), null)
                    }
                    
                    var trackIndex = -1
                    var format: MediaFormat? = null
                    for (i in 0 until extractor.trackCount) {
                        val f = extractor.getTrackFormat(i)
                        val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                        if (mime.startsWith("audio/")) {
                            trackIndex = i
                            format = f
                            break
                        }
                    }
                    
                    if (trackIndex == -1 || format == null) {
                        withContext(Dispatchers.Main) {
                            fallbackToMediaPlayer(uriString)
                        }
                        return@launch
                    }
                    
                    extractor.selectTrack(trackIndex)
                    
                    val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    
                    val mimeType = format.getString(MediaFormat.KEY_MIME) ?: ""
                    codec = MediaCodec.createDecoderByType(mimeType)
                    codec.configure(format, null, null, 0)
                    codec.start()
                    
                    val minBufSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    
                    // Pre-allocate zero-allocation Stereo AudioTrack mapping directly to low-latency mixer buffers
                    outTrack = AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        (minBufSize * 2).coerceAtLeast(8192),
                        AudioTrack.MODE_STREAM
                    )
                    
                    audioTrack = outTrack
                    
                    if (outTrack.state != AudioTrack.STATE_INITIALIZED) {
                        throw IllegalStateException("AudioTrack failed to initialize")
                    }
                    
                    // Attach spectrum/haptic visualizer directly to the low-latency AudioTrack's native audio session ID
                    withContext(Dispatchers.Main) {
                        startAudioVisualizer(outTrack.audioSessionId)
                    }
                    
                    outTrack.play()
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            outTrack.setVolume(1.0f)
                        } else {
                            @Suppress("DEPRECATION")
                            outTrack.setStereoVolume(1.0f, 1.0f)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    
                    val bufferInfo = MediaCodec.BufferInfo()
                    var inputDone = false
                    var outputDone = false
                    
                    var dspShortBuffer = ShortArray(4096)
                    
                    while (isActive && !outputDone && isPcmPlaying) {
                        val target = pcmSeekTargetSec
                        if (target != -1) {
                            extractor.seekTo(target.toLong() * 1000 * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            codec.flush()
                            outTrack.flush()
                            pcmSeekTargetSec = -1
                            inputDone = false
                            bufferInfo.set(0, 0, 0, 0)
                        }
                        
                        if (!inputDone) {
                            val inputIndex = codec.dequeueInputBuffer(4000)
                            if (inputIndex >= 0) {
                                val inputBuf = codec.getInputBuffer(inputIndex)
                                if (inputBuf != null) {
                                    inputBuf.clear()
                                    val sampleSize = extractor.readSampleData(inputBuf, 0)
                                    if (sampleSize < 0) {
                                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputDone = true
                                    } else {
                                        val presentationTimeUs = extractor.sampleTime
                                        codec.queueInputBuffer(inputIndex, 0, sampleSize, presentationTimeUs, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                        }
                        
                        val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 4000)
                        if (outputIndex >= 0) {
                            val outputBuf = codec.getOutputBuffer(outputIndex)
                            val size = bufferInfo.size
                            if (outputBuf != null && size > 0) {
                                outputBuf.position(bufferInfo.offset)
                                outputBuf.limit(bufferInfo.offset + size)
                                
                                val shortCount = size / 2
                                if (dspShortBuffer.size < shortCount) {
                                    dspShortBuffer = ShortArray(shortCount * 2)
                                }
                                
                                outputBuf.asShortBuffer().get(dspShortBuffer, 0, shortCount)
                                
                                // Perform Low-latency DSP if Spatial effect toggled, else play raw stereo PCM directly
                                if (_isSpatialSoundActive.value) {
                                    processAudioDSP(
                                        dspShortBuffer,
                                        shortCount,
                                        sampleRate,
                                        smoothedYaw
                                    )
                                }
                                
                                var written = 0
                                while (written < shortCount && isPcmPlaying && isActive) {
                                    val w = outTrack.write(dspShortBuffer, written, shortCount - written)
                                    if (w > 0) {
                                        written += w
                                    } else if (w == AudioTrack.ERROR || w == AudioTrack.ERROR_BAD_VALUE || w == AudioTrack.ERROR_INVALID_OPERATION) {
                                        break
                                    } else {
                                        delay(1)
                                    }
                                }
                                
                                val currentSec = (bufferInfo.presentationTimeUs / 1000000).toInt()
                                _playbackProgressSec.value = currentSec
                            }
                            
                            codec.releaseOutputBuffer(outputIndex, false)
                            
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                    
                    if (outputDone) {
                        withContext(Dispatchers.Main) {
                            pausePlayback()
                        }
                    }
                    
                } catch (e: Throwable) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        fallbackToMediaPlayer(uriString)
                    }
                } finally {
                    try {
                        codec?.stop()
                        codec?.release()
                    } catch (e: Exception) {}
                    try {
                        extractor?.release()
                    } catch (e: Exception) {}
                    try {
                        outTrack?.stop()
                        outTrack?.release()
                    } catch (e: Exception) {}
                    isPcmPlaying = false
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            fallbackToMediaPlayer(uriString)
        }
    }

    private fun fallbackToMediaPlayer(uriString: String) {
        try {
            isPcmPlaying = false
            mediaPlayer = android.media.MediaPlayer().apply {
                setWakeMode(context, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                if (uriString.startsWith("/")) {
                    setDataSource(uriString)
                } else {
                    setDataSource(context, android.net.Uri.parse(uriString))
                }
                setOnPreparedListener { mp ->
                    try {
                        if (_isPlaying.value) {
                            mp.start()
                            val initialSeek = _playbackProgressSec.value
                            if (initialSeek > 0) {
                                mp.seekTo(initialSeek * 1000)
                            }
                            startAudioVisualizer(mp.audioSessionId)
                            if (_isSpatialSoundActive.value) {
                                applySpatialPanning(_spatialYawOffset.value)
                                setupVirtualizerEffect(mp.audioSessionId)
                            }
                        } else {
                            mp.pause()
                        }
                    } catch (pe: Exception) {
                        pe.printStackTrace()
                    }
                }
                setOnCompletionListener {
                    pausePlayback()
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun processAudioDSP(
        dspShortBuffer: ShortArray,
        shortCount: Int,
        sampleRate: Int,
        yaw: Float
    ) {
        val absYaw = kotlin.math.abs(yaw)
        
        // 1. Interaural Level Difference (ILD)
        // Cosine-based shadowing curve mapping smooth attenuation down to a natural 0.22f acoustic floor
        val shadowedCos = kotlin.math.cos(absYaw / 2.0f)
        val shadowGainFactor = (0.22f + 0.78f * shadowedCos).coerceIn(0.22f, 1.0f)
        
        val leftGain = if (yaw >= 0f) shadowGainFactor else 1.0f
        val rightGain = if (yaw < 0f) shadowGainFactor else 1.0f

        // 2. Interaural Time Difference (ITD)
        // Woodworth’s formula: Delay (seconds) = (r / v) * (Theta + sin(Theta))
        // where human head radius r = 0.0875m, speed of sound v = 343m/s => r/v = 0.000255102f
        val delaySec = 0.000255102f * (absYaw + kotlin.math.sin(absYaw))
        val delaySamples = (delaySec * sampleRate).toInt().coerceIn(0, 31)

        // 3. Head-Shadow Spectral Filtering (First-order custom IIR Low-Pass filter)
        // Transition cutoff of shadowed ear down toward 2500Hz dynamically once head tilts past 30 degrees (0.523598f rad)
        val thresh = 0.5235987f // 30 degrees relative angle threshold in radians
        
        val fcShadow = if (absYaw > thresh) {
            val t = (absYaw - thresh) / (3.1415927f - thresh)
            20000.0f - 17500.0f * t.coerceIn(0f, 1f)
        } else {
            20000.0f
        }
        
        val omegaShadow = (2.0f * 3.1415927f * fcShadow / sampleRate)
        val alphaShadow = omegaShadow / (1.0f + omegaShadow)
        
        val omegaDirect = (2.0f * 3.1415927f * 20000.0f / sampleRate)
        val alphaDirect = omegaDirect / (1.0f + omegaDirect)

        val alphaL = if (yaw >= 0f) alphaShadow else alphaDirect
        val alphaR = if (yaw < 0f) alphaShadow else alphaDirect

        var idx = 0
        while (idx < shortCount - 1) {
            val sL = dspShortBuffer[idx].toFloat() / 32768.0f
            val sR = dspShortBuffer[idx + 1].toFloat() / 32768.0f

            // Write raw sample inputs directly to pre-allocated circular ring buffers
            leftDelayBuffer[delayIndex] = sL
            rightDelayBuffer[delayIndex] = sR

            // Resolve ITD depending on whether source shifts left or right relative to listener
            val itdL: Float
            val itdR: Float
            if (yaw >= 0f) {
                // Left is shadowed -> delay the Left channel path
                val delayIdxL = (delayIndex - delaySamples + 128) and 127
                itdL = leftDelayBuffer[delayIdxL]
                itdR = sR
            } else {
                // Right is shadowed -> delay the Right channel path
                val delayIdxR = (delayIndex - delaySamples + 128) and 127
                itdL = sL
                itdR = rightDelayBuffer[delayIdxR]
            }

            // Apply Spectral Filtering (IIR LPF) with pre-allocated states
            leftFilterState = leftFilterState + alphaL * (itdL - leftFilterState)
            rightFilterState = rightFilterState + alphaR * (itdR - rightFilterState)

            // Apply ILD Gain scale factors
            val finalL = leftFilterState * leftGain
            val finalR = rightFilterState * rightGain

            // Convert back to 16-bit PCM short in-place, preventing array re-allocations
            dspShortBuffer[idx] = (finalL * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
            dspShortBuffer[idx + 1] = (finalR * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()

            // Update circular write position pointer (power-of-2 optimization)
            delayIndex = (delayIndex + 1) and 127
            idx += 2
        }
    }

    private fun startAudioVisualizer(audioSessionId: Int) {
        try {
            stopAudioVisualizer()
            
            // Build real-time listener to analyze active speaker frequencies
            visualizer = Visualizer(audioSessionId).apply {
                captureSize = 128 // Fast capture size yields rapid processing and low latency
                
                val captureRate = Visualizer.getMaxCaptureRate() / 2
                
                var lastBassTime = 0L
                var lastMidsTime = 0L
                var lastHighsTime = 0L
                var lastPrimaryBassActiveTime = 0L

                val bassHistory = DoubleArray(12) { 0.0 }
                val midsHistory = DoubleArray(12) { 0.0 }
                val highsHistory = DoubleArray(12) { 0.0 }
                var historyIndex = 0
                
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null || !_isPlaying.value || !_isHapticSyncActive.value) return
                        
                        try {
                            val size = fft.size
                            if (size <= 0) return

                            // 1. Calculate Bass energy (bin 1..3, covering key sub-grooves)
                            var bassSum = 0.0
                            var bassCount = 0
                            for (k in 1..3) {
                                if (2 * k + 1 < size) {
                                    val r = fft[2 * k].toDouble()
                                    val i = fft[2 * k + 1].toDouble()
                                    bassSum += kotlin.math.hypot(r, i)
                                    bassCount++
                                }
                            }
                            val bassEnergy = if (bassCount > 0) bassSum / bassCount else 0.0

                            // 2. Calculate Mids energy (bin 4..12, covering snare / vocals / main instrumental chords)
                            var midsSum = 0.0
                            var midsCount = 0
                            for (k in 4..12) {
                                if (2 * k + 1 < size) {
                                    val r = fft[2 * k].toDouble()
                                    val i = fft[2 * k + 1].toDouble()
                                    midsSum += kotlin.math.hypot(r, i)
                                    midsCount++
                                }
                            }
                            val midsEnergy = if (midsCount > 0) midsSum / midsCount else 0.0

                            // 3. Calculate Highs energy (bin 13..32, covering high cymbals / crisp hi-hat hits)
                            var highsSum = 0.0
                            var highsCount = 0
                            for (k in 13..32) {
                                if (2 * k + 1 < size) {
                                    val r = fft[2 * k].toDouble()
                                    val i = fft[2 * k + 1].toDouble()
                                    highsSum += kotlin.math.hypot(r, i)
                                    highsCount++
                                }
                            }
                            val highsEnergy = if (highsCount > 0) highsSum / highsCount else 0.0

                            // Manage sliding dynamic baselines
                            bassHistory[historyIndex] = bassEnergy
                            midsHistory[historyIndex] = midsEnergy
                            highsHistory[historyIndex] = highsEnergy
                            historyIndex = (historyIndex + 1) % 12

                            var bSum = 0.0; var mSum = 0.0; var hSum = 0.0
                            for (e in bassHistory) bSum += e
                            for (e in midsHistory) mSum += e
                            for (e in highsHistory) hSum += e
                            
                            val avgBass = bSum / 12.0
                            val avgMids = mSum / 12.0
                            val avgHighs = hSum / 12.0

                            val currentTime = System.currentTimeMillis()

                            // Preset multiplier gates based on the user's selected calibration signature profile
                            val signature = cachedCalibration.signatureName
                            val bassMultiplier = when (signature) {
                                "Sharp Bass" -> 1.40
                                "Smooth Rhythm" -> 1.15
                                else -> 1.25 // "Dynamic Sweep"
                            }
                            val midsMultiplier = when (signature) {
                                "Sharp Bass" -> 1.50
                                "Smooth Rhythm" -> 1.25
                                else -> 1.35
                            }
                            val highsMultiplier = when (signature) {
                                "Sharp Bass" -> 1.60
                                "Smooth Rhythm" -> 1.30
                                else -> 1.45
                            }

                            // Low noise floors to avoid vibrating during absolute silence or noise
                            val isBassHit = bassEnergy > (avgBass * bassMultiplier) && bassEnergy > 3.0
                            val isMidsHit = midsEnergy > (avgMids * midsMultiplier) && midsEnergy > 1.8
                            val isHighsHit = highsEnergy > (avgHighs * highsMultiplier) && highsEnergy > 1.2

                            // Custom tactile debounce locks per spectral band (keeps each LRA transient pure and distinct)
                            val bassDebounce = when (signature) {
                                "Sharp Bass" -> 210L
                                "Smooth Rhythm" -> 140L
                                else -> 175L
                            }
                            val midsDebounce = when (signature) {
                                "Sharp Bass" -> 180L
                                "Smooth Rhythm" -> 120L
                                else -> 150L
                            }
                            val highsDebounce = when (signature) {
                                "Sharp Bass" -> 140L
                                "Smooth Rhythm" -> 90L
                                else -> 115L
                            }

                            // --- 1. Bass Track Trigger ---
                            if (isBassHit && (currentTime - lastBassTime > bassDebounce)) {
                                lastBassTime = currentTime
                                lastPrimaryBassActiveTime = currentTime

                                val rawAmp = (bassEnergy * 5.2).toInt().coerceIn(120, 255)
                                val rawDuration = when (signature) {
                                    "Sharp Bass" -> 35L
                                    "Smooth Rhythm" -> 60L
                                    else -> 45L
                                }

                                triggerCalibratedVibration(
                                    duration = rawDuration,
                                    amplitude = rawAmp,
                                    calibration = cachedCalibration,
                                    primitiveOverride = "click"
                                )
                            }

                            // --- Sidechain Compression Gating ---
                            // If a powerful bass thud just occurred within key decay window (e.g., 60ms), 
                            // suppress mid & high hits. This yields incredible dynamic space and pristine transient separation!
                            val isSidechainGated = (currentTime - lastPrimaryBassActiveTime) < 60L

                            if (!isSidechainGated) {
                                // --- 2. Mid Harmonies/Snare Track Trigger ---
                                if (isMidsHit && (currentTime - lastMidsTime > midsDebounce)) {
                                    lastMidsTime = currentTime
                                    
                                    val rawAmp = (midsEnergy * 4.4).toInt().coerceIn(90, 220)
                                    val rawDuration = when (signature) {
                                        "Sharp Bass" -> 25L
                                        "Smooth Rhythm" -> 45L
                                        else -> 32L
                                    }

                                    triggerCalibratedVibration(
                                        duration = rawDuration,
                                        amplitude = rawAmp,
                                        calibration = cachedCalibration,
                                        primitiveOverride = "low_tick"
                                    )
                                }

                                // --- 3. Shimmering Highs/Hi-Hats Track Trigger ---
                                if (isHighsHit && (currentTime - lastHighsTime > highsDebounce)) {
                                    lastHighsTime = currentTime

                                    val rawAmp = (highsEnergy * 3.6).toInt().coerceIn(60, 160)
                                    val rawDuration = when (signature) {
                                        "Sharp Bass" -> 12L
                                        "Smooth Rhythm" -> 25L
                                        else -> 18L
                                    }

                                    triggerCalibratedVibration(
                                        duration = rawDuration,
                                        amplitude = rawAmp,
                                        calibration = cachedCalibration,
                                        primitiveOverride = "tick"
                                    )
                                }
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                }, captureRate, false, true)
                
                enabled = true
                isVisualizerActive = true
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // Graceful fallback to simulated BPM triggers if device limits Visualizers
            isVisualizerActive = false
        }
    }

    private fun stopAudioVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            visualizer = null
            isVisualizerActive = false
        }
    }

    private fun stopMediaPlayer() {
        stopAudioVisualizer()
        releaseVirtualizerEffect()
        try {
            isPcmPlaying = false
            playbackJob?.cancel()
            playbackJob = null
            audioTrack?.apply {
                try {
                    stop()
                } catch (e: Exception) {}
                try {
                    release()
                } catch (e: Exception) {}
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            audioTrack = null
        }
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (e: Exception) {
            // ignore
        } finally {
            mediaPlayer = null
        }
    }

    private fun startPlaySequencer(track: Track) {
        if (track.audioUri != null) {
            playLocalAudio(track.audioUri)
        }
        registerSensorListener()

        try {
            val serviceIntent = android.content.Intent(context, HapticPlaybackService::class.java).apply {
                action = HapticPlaybackService.ACTION_START
                putExtra(HapticPlaybackService.EXTRA_TITLE, track.title)
                putExtra(HapticPlaybackService.EXTRA_ARTIST, track.artist)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        sequencerJob = engineScope.launch {
            val bpm = track.bpm
            // Quarter note = 60000ms / BPM. Step length is 16th note (4 steps per quarter note)
            val quarterNoteMs = 60000 / bpm
            val stepLengthMs = (quarterNoteMs / 4).toLong()

            var stepIndex = 0
            var elapsedMs = 0L

            while (isActive && _isPlaying.value) {
                // Synthesize step haptic only if real-time audio visualizer isn't active
                if (!isVisualizerActive) {
                    executeSequencerStep(track, stepIndex, cachedCalibration)
                }

                // Update play progress periodically (every step length)
                delay(stepLengthMs)
                elapsedMs += stepLengthMs
                stepIndex = (stepIndex + 1) % 16

                if (isPcmPlaying) {
                    // Handled directly by the low-latency decoding loop
                } else if (mediaPlayer != null) {
                    try {
                        _playbackProgressSec.value = mediaPlayer!!.currentPosition / 1000
                    } catch (e: Exception) {
                        _playbackProgressSec.value = (elapsedMs / 1000).toInt()
                    }
                } else {
                    _playbackProgressSec.value = (elapsedMs / 1000).toInt()
                }

                // Auto-loop track when duration limit exceeded
                if (_playbackProgressSec.value >= track.durationSeconds) {
                    if (mediaPlayer != null) {
                        try {
                            mediaPlayer?.seekTo(0)
                        } catch (e: Exception) {}
                    }
                    elapsedMs = 0L
                    _playbackProgressSec.value = 0
                }
            }
        }
    }

    private fun stopPlaySequencer() {
        sequencerJob?.cancel()
        sequencerJob = null
        toneGenerator?.stopTone()
        stopMediaPlayer()
        unregisterSensorListener()

        try {
            val serviceIntent = android.content.Intent(context, HapticPlaybackService::class.java).apply {
                action = HapticPlaybackService.ACTION_STOP
            }
            context.stopService(serviceIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Executes procedural sound synthesis and maps matching physical haptics
     */
    private fun executeSequencerStep(track: Track, step: Int, calibration: HapticCalibration) {
        val isHapticsEnabled = _isHapticSyncActive.value

        if (track.audioUri != null) {
            // Sequencer fallback if visualizer is inactive
            if (isHapticsEnabled) {
                when (calibration.signatureName) {
                    "Sharp Bass" -> {
                        when (step % 8) {
                            0, 4 -> triggerCalibratedVibration(duration = 40, amplitude = 245, calibration = calibration)
                            2, 6 -> triggerCalibratedVibration(duration = 20, amplitude = 120, calibration = calibration)
                        }
                    }
                    "Smooth Rhythm" -> {
                        val waveIntensity = when (step % 4) {
                            0 -> 100
                            1 -> 160
                            2 -> 220
                            else -> 150
                        }
                        triggerCalibratedVibration(duration = 60, amplitude = waveIntensity, calibration = calibration)
                    }
                    else -> { // Dynamic Sweep
                        val sweepAmp = 70 + (step * 10)
                        if (step % 2 == 0) {
                            triggerCalibratedVibration(duration = 45, amplitude = sweepAmp, calibration = calibration)
                        }
                    }
                }
            }
            return
        }

        when (track.id) {
            "neon_resonance" -> {
                // GENRE: SYNTHWAVE / CYBERPUNK (120 BPM)
                val tone = when (step) {
                    0, 8 -> ToneGenerator.TONE_DTMF_0  // Bass Kick
                    4, 12 -> ToneGenerator.TONE_DTMF_8 // High Snare
                    2, 6, 10, 14 -> ToneGenerator.TONE_DTMF_4 // Hi-Hat
                    else -> {
                        val notes = listOf(
                            ToneGenerator.TONE_DTMF_1,
                            ToneGenerator.TONE_DTMF_3,
                            ToneGenerator.TONE_DTMF_5,
                            ToneGenerator.TONE_DTMF_6
                        )
                        notes[step % notes.size]
                    }
                }

                toneGenerator?.startTone(tone, 75)

                if (isHapticsEnabled) {
                    when (step) {
                        0, 8 -> triggerCalibratedVibration(duration = 45, amplitude = 230, calibration = calibration) // Extra crisp heavy kick
                        4, 12 -> triggerCalibratedVibration(duration = 30, amplitude = 160, calibration = calibration)  // Snare pop
                        2, 6, 10, 14 -> {
                            if (calibration.frequencyResponse != "Bass-Focus") {
                                triggerCalibratedVibration(duration = 10, amplitude = 70, calibration = calibration)
                            }
                        }
                        else -> {
                            if (calibration.frequencyResponse == "Wide") {
                                triggerCalibratedVibration(duration = 8, amplitude = 40, calibration = calibration)
                            }
                        }
                    }
                }
            }

            "lo_fi_rainfall" -> {
                // GENRE: LO-FI / AMBIENT CHILL (72 BPM)
                val tone = when (step) {
                    0 -> ToneGenerator.TONE_DTMF_1
                    8 -> ToneGenerator.TONE_DTMF_2
                    4, 12 -> ToneGenerator.TONE_DTMF_4
                    else -> {
                        if (Random.nextFloat() > 0.7f) ToneGenerator.TONE_DTMF_5 else ToneGenerator.TONE_PROP_BEEP
                    }
                }

                toneGenerator?.startTone(tone, 120)

                if (isHapticsEnabled) {
                    when (step) {
                        0 -> triggerCalibratedVibration(duration = 60, amplitude = 120, calibration = calibration)
                        8 -> triggerCalibratedVibration(duration = 35, amplitude = 80, calibration = calibration)
                        4, 12 -> {
                            if (calibration.frequencyResponse == "Wide") {
                                triggerCalibratedVibration(duration = 20, amplitude = 45, calibration = calibration)
                            }
                        }
                    }
                }
            }

            "bassline_overload" -> {
                // GENRE: DRUM & BASS / HEAVY ELECTRONIC (140 BPM)
                val tone = when (step) {
                    0, 6, 10 -> ToneGenerator.TONE_DTMF_0
                    4, 12 -> ToneGenerator.TONE_DTMF_9
                    else -> ToneGenerator.TONE_DTMF_7
                }

                toneGenerator?.startTone(tone, 90)

                if (isHapticsEnabled) {
                    when (step) {
                        0, 6, 10 -> triggerCalibratedVibration(duration = 55, amplitude = 255, calibration = calibration)
                        4, 12 -> {
                            engineScope.launch {
                                triggerCalibratedVibration(duration = 20, amplitude = 210, calibration = calibration)
                                delay(40)
                                triggerCalibratedVibration(duration = 20, amplitude = 210, calibration = calibration)
                            }
                        }
                        else -> {
                            if (calibration.frequencyResponse != "Bass-Focus") {
                                triggerCalibratedVibration(duration = 10, amplitude = 90, calibration = calibration)
                            }
                        }
                    }
                }
            }

            "cosmic_slate" -> {
                // GENRE: PROGRESSIVE HOUSE / AMBIENT (128 BPM)
                val tone = when (step) {
                    0, 4, 8, 12 -> ToneGenerator.TONE_DTMF_0
                    else -> ToneGenerator.TONE_DTMF_3
                }

                toneGenerator?.startTone(tone, 100)

                if (isHapticsEnabled) {
                    when (step) {
                        0, 4, 8, 12 -> {
                            val progressiveAmp = 130 + (step * 6)
                            triggerCalibratedVibration(duration = 50, amplitude = progressiveAmp, calibration = calibration)
                        }
                        else -> {
                            if (calibration.frequencyResponse == "Wide") {
                                triggerCalibratedVibration(duration = 15, amplitude = step * 8, calibration = calibration)
                            }
                        }
                    }
                }
            }

            "acoustic_whispers" -> {
                // GENRE: AMBIENT ACOUSTIC FOLK (90 BPM)
                val scale = listOf(
                    ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_2,
                    ToneGenerator.TONE_DTMF_3, ToneGenerator.TONE_DTMF_4,
                    ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_6,
                    ToneGenerator.TONE_DTMF_7, ToneGenerator.TONE_DTMF_8
                )
                val pluckTone = scale[step % scale.size]
                toneGenerator?.startTone(pluckTone, 140)

                if (isHapticsEnabled) {
                    val pluckStrength = when (step) {
                        0, 8 -> 170
                        4, 12 -> 120
                        else -> 70
                    }
                    if (calibration.frequencyResponse != "Bass-Focus") {
                        triggerCalibratedVibration(duration = 20, amplitude = pluckStrength, calibration = calibration)
                    }
                }
            }
        }
    }

    /**
     * Executes target vibration burst accounting for custom calibrations with native High-Fi LRA composition mapping
     */
    private fun triggerCalibratedVibration(
        duration: Long,
        amplitude: Int,
        calibration: HapticCalibration,
        primitiveOverride: String? = null
    ) {
        if (vibrator == null || !vibrator.hasVibrator()) return

        // 1. Scale amplitude based on user intensity percentage slider (e.g. 85%)
        val intensityScale = calibration.intensityPercent / 100f
        val scaledAmplitude = (amplitude * intensityScale).toInt().coerceIn(1, 255)

        // 2. Tweak timing duration based on user frequency response selector for tight cutoff
        val adjustedDuration = when (calibration.frequencyResponse) {
            "Tight" -> (duration * 0.45).toLong().coerceAtLeast(8) // Snappy mechanical cutoff
            "Bass-Focus" -> (duration * 0.75).toLong()            // Slightly filtered focused
            else -> duration                                       // Full organic transient width
        }

        try {
            // High-fidelity Linear Resonant Actuator (LRA) Haptic Composition (Android 11 / API 30+)
            // This is the absolute peak of Android tactile engineering, delivering physical feedback
            // with zero latency and ultra-crisp button/beat characteristics, completely eliminating motor drag.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val isCompositionSupported = try {
                    vibrator.areAllPrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_CLICK,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                        VibrationEffect.Composition.PRIMITIVE_TICK
                    )
                } catch (e: Exception) { false }

                if (isCompositionSupported) {
                    val composition = VibrationEffect.startComposition()
                    // Map amplitude thresholds directly to native premium hardware tactile primitives
                    val primitive = when (primitiveOverride) {
                        "click" -> VibrationEffect.Composition.PRIMITIVE_CLICK
                        "low_tick" -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                        "tick" -> VibrationEffect.Composition.PRIMITIVE_TICK
                        else -> {
                            when {
                                scaledAmplitude > 210 -> VibrationEffect.Composition.PRIMITIVE_CLICK
                                scaledAmplitude > 110 -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                                else -> VibrationEffect.Composition.PRIMITIVE_TICK
                            }
                        }
                    }
                    val normalizedScale = (scaledAmplitude / 255f).coerceIn(0.1f, 1.0f)
                    composition.addPrimitive(primitive, normalizedScale)
                    vibrator.vibrate(composition.compose())
                    return
                }
            }

            // High-accuracy short-pulse legacy fallback
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (vibrator.hasAmplitudeControl()) {
                    val effect = VibrationEffect.createOneShot(adjustedDuration, scaledAmplitude)
                    vibrator.vibrate(effect)
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(adjustedDuration)
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(adjustedDuration)
            }
        } catch (e: Exception) {
            // Defend against hardware driver exceptions gracefully
        }
    }

    /**
     * Triggers an immediate customized haptic pulse for Testing and User Calibration feedback
     */
    fun triggerTestPulse(duration: Long, amplitude: Int) {
        engineScope.launch {
            // Temporarily synthesize a clean beep
            toneGenerator?.startTone(ToneGenerator.TONE_CDMA_PIP, duration.toInt())
            triggerCalibratedVibration(duration, amplitude, cachedCalibration)
        }
    }

    fun toggleSpatialSound() {
        val nextState = !_isSpatialSoundActive.value
        _isSpatialSoundActive.value = nextState
        
        // Trigger a tiny premium tactile response showing state transitions
        triggerTestPulse(35, 180)
        
        if (nextState) {
            baselineYaw = null // Reset baseline on toggle to calibrate to current holding position
            smoothedYaw = 0f
            isSmoothedYawInitialized = false
            registerSensorListener()
            mediaPlayer?.let { setupVirtualizerEffect(it.audioSessionId) }
        } else {
            unregisterSensorListener()
            releaseVirtualizerEffect()
            // Restore default panning volumes
            try {
                mediaPlayer?.setVolume(1.0f, 1.0f)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            _spatialYawOffset.value = 0f
            smoothedYaw = 0f
            isSmoothedYawInitialized = false
        }

        // Dynamically transition player engine while keeping current timestamp position intact!
        if (_isPlaying.value) {
            _activeTrack.value?.let { track ->
                val currentProgress = _playbackProgressSec.value
                playTrack(track)
                _playbackProgressSec.value = currentProgress
                seekTo(currentProgress)
            }
        }
    }

    private fun registerSensorListener() {
        if (!_isSpatialSoundActive.value || !_isPlaying.value) {
            unregisterSensorListener()
            return
        }
        try {
            sensorManager?.let { sm ->
                val sensor = rotationSensor
                    ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                    ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
                    ?: sm.getDefaultSensor(Sensor.TYPE_ORIENTATION)
                if (sensor != null) {
                    sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun unregisterSensorListener() {
        try {
            sensorManager?.unregisterListener(this)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun setupVirtualizerEffect(audioSessionId: Int) {
        try {
            releaseVirtualizerEffect()
            if (_isSpatialSoundActive.value) {
                virtualizerEffect = Virtualizer(0, audioSessionId).apply {
                    if (strengthSupported) {
                        setStrength(1000.toShort())
                    }
                    enabled = true
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseVirtualizerEffect() {
        try {
            virtualizerEffect?.enabled = false
            virtualizerEffect?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            virtualizerEffect = null
        }
    }

    private fun applySpatialPanning(relativeYaw: Float) {
        val player = mediaPlayer ?: return
        try {
            val theta = -relativeYaw // inverted pan angle
            
            // 1. Rear Attenuation model (HRTF approximation)
            val absTheta = kotlin.math.abs(theta)
            val attenuation = if (absTheta > Math.PI / 2) {
                val behindFactor = ((absTheta - (Math.PI / 2)) / (Math.PI / 2)).toFloat()
                1.0f - 0.35f * behindFactor
            } else {
                1.0f
            }
            
            // 2. Head-shadow panning factor
            val panFactor = kotlin.math.sin(theta) // -1.0 to 1.0
            val panAngle = (panFactor + 1f) * (Math.PI.toFloat() / 4f)
            
            var leftGain = kotlin.math.cos(panAngle) * attenuation
            var rightGain = kotlin.math.sin(panAngle) * attenuation
            
            // Left & Right ear acoustic shadowing
            if (panFactor < 0) {
                leftGain *= 0.85f
            } else if (panFactor > 0) {
                rightGain *= 0.85f
            }
            
            player.setVolume(leftGain.coerceIn(0f, 1f), rightGain.coerceIn(0f, 1f))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !_isSpatialSoundActive.value || !_isPlaying.value) return
        
        try {
            if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR || 
                event.sensor.type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) {
                
                val rotationMatrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                
                val orientation = FloatArray(3)
                SensorManager.getOrientation(rotationMatrix, orientation)
                
                val currentYaw = orientation[0] // Azimuth/yaw is first value
                processSpatialRotation(currentYaw)
            } else if (event.sensor.type == Sensor.TYPE_ORIENTATION) {
                val currentYawRad = Math.toRadians(event.values[0].toDouble()).toFloat()
                processSpatialRotation(currentYawRad)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun processSpatialRotation(currentYaw: Float) {
        if (baselineYaw == null) {
            baselineYaw = currentYaw
        }
        
        var relativeYaw = currentYaw - (baselineYaw ?: currentYaw)
        
        // Normalize relativeYaw to -PI to PI
        while (relativeYaw > Math.PI) relativeYaw -= (2 * Math.PI).toFloat()
        while (relativeYaw < -Math.PI) relativeYaw += (2 * Math.PI).toFloat()
        
        // Apply Exponential Moving Average (EMA) layout smoothing to remove sensor noise and prevent jitter
        if (!isSmoothedYawInitialized) {
            smoothedYaw = relativeYaw
            isSmoothedYawInitialized = true
        } else {
            // Keep wrap-around math clean during interpolation
            var diff = relativeYaw - smoothedYaw
            while (diff > Math.PI) diff -= (2 * Math.PI).toFloat()
            while (diff < -Math.PI) diff += (2 * Math.PI).toFloat()
            smoothedYaw += EMA_BETA * diff
        }
        
        _spatialYawOffset.value = smoothedYaw
        applySpatialPanning(smoothedYaw)
    }

    fun release() {
        stopPlaySequencer()
        toneGenerator?.release()
        unregisterSensorListener()
        releaseVirtualizerEffect()
    }
}
