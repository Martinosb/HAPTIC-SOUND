package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.HapticSoundViewModel
import com.example.ui.screens.HapticsScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainLayout()
            }
        }
    }
}

enum class ScreenTab {
    Library,
    NowPlaying,
    Haptics
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainLayout() {
    val hapticViewModel: HapticSoundViewModel = viewModel()
    var currentTab by remember { mutableStateOf(ScreenTab.NowPlaying) } // Default to Now Playing for highest-fi feel!
    
    val activeTrack by hapticViewModel.activeTrack.collectAsState()
    val isPlaying by hapticViewModel.isPlaying.collectAsState()

    // Read details of the currently playing track to fuel dynamic ambient background glows
    val primaryColorHex = activeTrack?.primaryColorHex ?: "#BD00FF"
    val secondaryColorHex = activeTrack?.secondaryColorHex ?: "#00EEFC"
    
    val primaryColor = remember(primaryColorHex) {
        Color(android.graphics.Color.parseColor(primaryColorHex))
    }
    val secondaryColor = remember(secondaryColorHex) {
        Color(android.graphics.Color.parseColor(secondaryColorHex))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07050E))
    ) {
        // Full bleed content screen with no native bars clipping
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                // Smooth tab transitioning using AnimatedContent crossfade
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(220))
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "screen_routing"
                ) { tab ->
                    when (tab) {
                        ScreenTab.Library -> {
                            LibraryScreen(
                                viewModel = hapticViewModel,
                                onNavigateToNowPlaying = { currentTab = ScreenTab.NowPlaying }
                            )
                        }
                        ScreenTab.NowPlaying -> {
                            NowPlayingScreen(
                                viewModel = hapticViewModel
                            )
                        }
                        ScreenTab.Haptics -> {
                            HapticsScreen(
                                viewModel = hapticViewModel
                            )
                        }
                    }
                }

                // Award-winning floating glass custom bottom navigation pill
                FloatingBottomNavigation(
                    currentTab = currentTab,
                    onTabSelected = { currentTab = it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Composable
fun FloatingBottomNavigation(
    currentTab: ScreenTab,
    onTabSelected: (ScreenTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .padding(bottom = 24.dp, start = 36.dp, end = 36.dp)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(
                1.dp,
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(0.24f),
                        Color.White.copy(0.04f)
                    )
                ),
                RoundedCornerShape(36.dp)
            )
            .testTag("app_navigation_bar")
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            // Tab 1: Library (Renders as Home/Explore in Image)
            val isSelected1 = currentTab == ScreenTab.Library
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(if (isSelected1) Color(0xFFBD00FF) else Color.Transparent)
                    .clickable { onTabSelected(ScreenTab.Library) }
                    .testTag("nav_library"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Home,
                    contentDescription = "Library Tab",
                    tint = if (isSelected1) Color.White else Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(24.dp)
                )
            }

            // Tab 2: Now Playing (Renders as centered Music Note in Image)
            val isSelected2 = currentTab == ScreenTab.NowPlaying
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(if (isSelected2) Color(0xFFBD00FF) else Color.Transparent)
                    .clickable { onTabSelected(ScreenTab.NowPlaying) }
                    .testTag("nav_now_playing"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.MusicNote,
                    contentDescription = "Playing Tab",
                    tint = if (isSelected2) Color.White else Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(24.dp)
                )
            }

            // Tab 3: Haptics Calibration (Renders as Hex/Settings widget in Image)
            val isSelected3 = currentTab == ScreenTab.Haptics
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(if (isSelected3) Color(0xFFBD00FF) else Color.Transparent)
                    .clickable { onTabSelected(ScreenTab.Haptics) }
                    .testTag("nav_haptics"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Calibration Tab",
                    tint = if (isSelected3) Color.White else Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
