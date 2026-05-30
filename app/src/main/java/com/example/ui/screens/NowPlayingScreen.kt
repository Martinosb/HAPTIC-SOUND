package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.coverUrl
import com.example.ui.HapticSoundViewModel

@Composable
fun NowPlayingScreen(
    viewModel: HapticSoundViewModel,
    modifier: Modifier = Modifier
) {
    val activeTrack by viewModel.activeTrack.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val progressSec by viewModel.playbackProgressSec.collectAsState()
    val isHapticSyncActive by viewModel.isHapticSyncActive.collectAsState()
    val isSpatialSoundActive by viewModel.isSpatialSoundActive.collectAsState()
    val spatialYawOffset by viewModel.spatialYawOffset.collectAsState()
    val tracks by viewModel.tracks.collectAsState()

    var isDraggingSlider by remember { mutableStateOf(false) }
    var localSliderProgressSec by remember { mutableStateOf(0f) }

    // Sync local slider position when user is not actively dragging
    LaunchedEffect(progressSec) {
        if (!isDraggingSlider) {
            localSliderProgressSec = progressSec.toFloat()
        }
    }

    // Active track details fallback settings
    val primaryColorHex = activeTrack?.primaryColorHex ?: "#BD00FF"
    val secondaryColorHex = activeTrack?.secondaryColorHex ?: "#00EEFC"
    
    val primaryColor = remember(primaryColorHex) { Color(android.graphics.Color.parseColor(primaryColorHex)) }
    val secondaryColor = remember(secondaryColorHex) { Color(android.graphics.Color.parseColor(secondaryColorHex)) }

    // Carousel 3D setup: find indices of adjacent items
    val activeIndex = remember(activeTrack, tracks) {
        tracks.indexOfFirst { it.id == activeTrack?.id }
    }
    
    val prevTrack = remember(activeIndex, tracks) {
        if (activeIndex > 0) tracks.getOrNull(activeIndex - 1) else null
    }
    
    val nextTrack = remember(activeIndex, tracks) {
        if (activeIndex != -1 && activeIndex < tracks.size - 1) tracks.getOrNull(activeIndex + 1) else null
    }

    // Dynamic Artwork sizing for interactive feel on tap play
    val artworkScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.94f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "art_scaling"
    )

    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(scrollState)
            .testTag("now_playing_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Redesigned Premium Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .clickable { /* Animate Back visual press feedback */ },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowBack,
                    contentDescription = "Navigate libraries back",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Text(
                text = "Now Playing",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .clickable { /* Share trigger */ },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = "Share streaming track link",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 2. 3D Depth-of-Field Album Carousel (Truncated Flanking cards)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .testTag("album_art_card"),
            contentAlignment = Alignment.Center
        ) {
            // A. Left Flanking Album Art Card
            if (prevTrack != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = (-80).dp)
                        .scale(0.80f)
                        .alpha(0.35f)
                        .width(160.dp)
                        .height(160.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black)
                ) {
                    AsyncImage(
                        model = prevTrack.coverUrl,
                        contentDescription = "Previous playlist album",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                // Circular empty glow placeholder on far left edges if no previous track
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = (-60).dp)
                        .size(120.dp)
                        .background(primaryColor.copy(alpha = 0.05f), CircleShape)
                )
            }

            // B. Active Core Centered Album Art Card with glow boundary
            Box(
                modifier = Modifier
                    .scale(artworkScale)
                    .size(200.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color.White.copy(0.14f), RoundedCornerShape(24.dp))
                    .background(Color(0xFF161129)),
                contentAlignment = Alignment.Center
            ) {
                if (activeTrack != null) {
                    AsyncImage(
                        model = activeTrack!!.coverUrl,
                        contentDescription = "Active Track Cover art",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(primaryColor, secondaryColor.copy(alpha = 0.3f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QueueMusic,
                            contentDescription = null,
                            tint = Color.White.copy(0.8f),
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }

            // C. Right Flanking Album Art Card
            if (nextTrack != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = 80.dp)
                        .scale(0.80f)
                        .alpha(0.35f)
                        .width(160.dp)
                        .height(160.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black)
                ) {
                    AsyncImage(
                        model = nextTrack.coverUrl,
                        contentDescription = "Next playlist album",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = 60.dp)
                        .size(120.dp)
                        .background(secondaryColor.copy(alpha = 0.05f), CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // 3. Track Metadata Section with Inline Info
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(0.82f)) {
                Text(
                    text = activeTrack?.title ?: "No Track Selected",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    letterSpacing = (-0.5).sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = activeTrack?.artist ?: "Select a song in Library",
                        fontSize = 15.sp,
                        color = Color(0xFFBD00FF), // Elegant primary tint
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    Box(
                        modifier = Modifier
                            .background(Color(0xFFBD00FF).copy(0.12f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${activeTrack?.bpm ?: 118} BPM",
                            color = Color(0xFFECB2FF),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            activeTrack?.let { currentTrack ->
                IconButton(
                    onClick = { viewModel.toggleTrackFavorite(currentTrack) },
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.08f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        .size(46.dp)
                        .testTag("np_favorite_toggle")
                ) {
                    Icon(
                        imageVector = if (currentTrack.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Heart favorite switch",
                        tint = if (currentTrack.isFavorite) Color(0xFFFF4B81) else Color.White.copy(0.7f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Spatial Audio 3D live tracker compass widget
        SpatialDirectionVisualizer(
            yawOffset = spatialYawOffset,
            isActive = isSpatialSoundActive,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            modifier = Modifier.padding(horizontal = 32.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Dual mixer toggle cards
        Row(
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card 1: Haptic Beat Sync Toggle
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isHapticSyncActive) Color(0xFFBD00FF).copy(alpha = 0.15f)
                        else Color.White.copy(alpha = 0.05f)
                    )
                    .clickable { viewModel.toggleHapticSync() }
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colors = if (isHapticSyncActive) {
                                listOf(Color(0xFFBD00FF).copy(alpha = 0.5f), Color(0xFFBD00FF).copy(alpha = 0.15f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.04f))
                            }
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(vertical = 12.dp, horizontal = 12.dp)
                    .testTag("master_haptic_sync_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isHapticSyncActive) Icons.Filled.Vibration else Icons.Filled.PortableWifiOff,
                        contentDescription = null,
                        tint = if (isHapticSyncActive) Color(0xFF00EEFC) else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isHapticSyncActive) "BEAT SYNC ON" else "VIBRATIONS OFF",
                        color = if (isHapticSyncActive) Color(0xFF00EEFC) else Color.White.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    )
                }
            }

            // Card 2: 3D Spatial Audio Toggle
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSpatialSoundActive) Color(0xFF00EEFC).copy(alpha = 0.15f)
                        else Color.White.copy(alpha = 0.05f)
                    )
                    .clickable { viewModel.toggleSpatialSound() }
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colors = if (isSpatialSoundActive) {
                                listOf(Color(0xFF00EEFC).copy(alpha = 0.5f), Color(0xFF00EEFC).copy(alpha = 0.15f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.04f))
                            }
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(vertical = 12.dp, horizontal = 12.dp)
                    .testTag("spatial_sound_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isSpatialSoundActive) Icons.Filled.Hearing else Icons.Filled.Headset,
                        contentDescription = null,
                        tint = if (isSpatialSoundActive) Color(0xFFBD00FF) else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isSpatialSoundActive) "SPATIAL 3D ON" else "SPATIAL OFF",
                        color = if (isSpatialSoundActive) Color(0xFFBD00FF) else Color.White.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 5. Beautiful Symmetrical Heartbeat-style Soundwave Visualizer & Draggable Seeker
        val totalSec = activeTrack?.durationSeconds ?: 300
        val seekFraction = if (totalSec > 0) localSliderProgressSec / totalSec else 0f
        
        // Animating bar heights on play state to evoke active sound frequencies
        val infiniteTransition = rememberInfiniteTransition(label = "waveform_ripple")
        val wavePulseFactor by infiniteTransition.animateFloat(
            initialValue = 0.85f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wave_pulsing"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            // Symmetrical Waveform Layout background representation
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Waveform renders 32 capsule bars forming a beautiful dome shape
                val barCount = 32
                for (i in 0 until barCount) {
                    val progressRatio = i.toFloat() / barCount
                    val isPlayedSection = progressRatio <= seekFraction
                    
                    // Symmetrical bell curve scaling factor to center the main peak wave heights
                    val centerFactor = 1f - kotlin.math.abs((i - (barCount / 2)) / (barCount / 2f))
                    val baseHeight = (28 + (centerFactor * 42)).dp
                    
                    // Apply dynamic bounce offset on even indices if currently playing music
                    val playingBounce = if (isPlaying) {
                        if (i % 2 == 0) wavePulseFactor else (2.1f - wavePulseFactor)
                    } else {
                        1.0f
                    }
                    val finalHeight = baseHeight * playingBounce

                    val barColor = if (isHapticSyncActive) {
                        if (isPlayedSection) Color(0xFFBD00FF) else Color.White.copy(0.12f)
                    } else {
                        if (isPlayedSection) Color(0xFF00EEFC) else Color.White.copy(0.12f)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(finalHeight)
                            .clip(RoundedCornerShape(3.dp))
                            .background(barColor)
                    )
                }
            }

            // High Precision Seek Overlay: transparent slider captures user dragging seamlessly!
            Slider(
                value = localSliderProgressSec,
                onValueChange = {
                    isDraggingSlider = true
                    localSliderProgressSec = it
                    viewModel.seekTo(it.toInt())
                },
                onValueChangeFinished = {
                    viewModel.seekTo(localSliderProgressSec.toInt())
                    isDraggingSlider = false
                },
                valueRange = 0f..totalSec.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.Transparent, // Silent tracks since waveform handles the background draws!
                    inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isPlaying) 1f else 0.4f) // Fade selector indicator gracefully on pause
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Time Counter Stamps row flanking underneath soundwave bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatTime(localSliderProgressSec.toInt()),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = formatTime(totalSec),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 6. Traditional Rich Controls row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Shuffle
            IconButton(onClick = { /* Decorator Shuffle action */ }) {
                Icon(
                    imageVector = Icons.Filled.Shuffle,
                    contentDescription = "Toggle Shuffle mode",
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp)
                )
            }

            // Skip Previous button
            IconButton(
                onClick = { viewModel.playPrevious() },
                enabled = activeTrack != null
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = "Previous Track Song",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            // Centered Glass Play/Pause main capsule button
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(primaryColor, secondaryColor)
                        )
                    )
                    .border(1.5.dp, Color.White.copy(0.24f), CircleShape)
                    .clickable { viewModel.togglePlayback() }
                    .testTag("main_play_pause_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Main Play Pause switch",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }

            // Skip Next button
            IconButton(
                onClick = { viewModel.playNext() },
                enabled = activeTrack != null
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = "Next Track Song",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            // Repeat toggle
            IconButton(onClick = { /* Decorator Repeat action */ }) {
                Icon(
                    imageVector = Icons.Filled.Repeat,
                    contentDescription = "Toggle Repeat loop",
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(130.dp))
    }
}

private fun formatTime(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format("%02d:%02d", mins, secs)
}

@Composable
fun SpatialDirectionVisualizer(
    yawOffset: Float,
    isActive: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(110.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .size(90.dp)
                .testTag("spatial_radar_canvas")
        ) {
            val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f
            
            // 1. Draw glowing outer rings of the sound bubble
            drawCircle(
                color = if (isActive) primaryColor.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f),
                radius = radius,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = if (isActive) secondaryColor.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.03f),
                radius = radius * 0.7f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            )
            
            // 2. Draw head representing orientation
            drawCircle(
                color = Color.White.copy(alpha = 0.15f),
                radius = 12.dp.toPx(),
                center = center
            )
            
            // Left & Right ears
            drawCircle(
                color = primaryColor.copy(alpha = 0.8f),
                radius = 4.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(center.x - 14.dp.toPx(), center.y)
            )
            drawCircle(
                color = secondaryColor.copy(alpha = 0.8f),
                radius = 4.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(center.x + 14.dp.toPx(), center.y)
            )
            
            // Nose to indicate head direction (facing forward, i.e., up)
            val nosePath = androidx.compose.ui.graphics.Path().apply {
                moveTo(center.x, center.y - 12.dp.toPx())
                lineTo(center.x - 3.dp.toPx(), center.y - 18.dp.toPx())
                lineTo(center.x + 3.dp.toPx(), center.y - 18.dp.toPx())
                close()
            }
            drawPath(nosePath, color = Color.White.copy(alpha = 0.8f))
            
            // 3. Draw virtual sound source speaker indicator
            val relativeSourceAngle = -yawOffset - (Math.PI.toFloat() / 2f)
            
            val sourceX = center.x + radius * 0.85f * kotlin.math.cos(relativeSourceAngle)
            val sourceY = center.y + radius * 0.85f * kotlin.math.sin(relativeSourceAngle)
            
            val sourceColor = if (isActive) primaryColor else Color.White.copy(alpha = 0.25f)
            
            if (isActive) {
                drawCircle(
                    color = primaryColor.copy(alpha = 0.40f),
                    radius = 8.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(sourceX, sourceY)
                )
            }
            drawCircle(
                color = sourceColor,
                radius = 5.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(sourceX, sourceY)
            )
            
            // Draw elegant audio trail line pointing to head
            drawLine(
                color = sourceColor.copy(alpha = 0.4f),
                start = androidx.compose.ui.geometry.Offset(sourceX, sourceY),
                end = center,
                strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )
        }
    }
}
