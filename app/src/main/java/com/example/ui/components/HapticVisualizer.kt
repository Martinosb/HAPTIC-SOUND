package com.example.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke

@Composable
fun HapticVisualizer(
    isPlaying: Boolean,
    isHapticSyncActive: Boolean,
    primaryColor: Color = Color(0xFFBD00FF),
    secondaryColor: Color = Color(0xFF00EEFC),
    modifier: Modifier = Modifier
) {
    // Infinite transition to fuel visual waves when playing
    val infiniteTransition = rememberInfiniteTransition(label = "pulse_ripple")

    val pulseScale1 by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale"
    )

    val pulseAlpha1 by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha"
    )

    val pulseScale2 by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, delayMillis = 600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale_delayed"
    )

    val pulseAlpha2 by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, delayMillis = 600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha_delayed"
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerPoint = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
            val baseRadius = (size.minDimension / 4.2f)

            if (isPlaying) {
                // Determine ring colors depending on whether sync is on or muted
                val activePrimary = if (isHapticSyncActive) primaryColor else Color.Gray.copy(alpha = 0.5f)
                val activeSecondary = if (isHapticSyncActive) secondaryColor else Color.Gray.copy(alpha = 0.4f)

                // First wave ring
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(activePrimary.copy(alpha = pulseAlpha1 * 0.7f), activeSecondary.copy(alpha = 0f)),
                        center = centerPoint,
                        radius = baseRadius * pulseScale1
                    ),
                    radius = baseRadius * pulseScale1,
                    center = centerPoint
                )

                drawCircle(
                    color = activeSecondary.copy(alpha = pulseAlpha1 * 0.6f),
                    radius = baseRadius * pulseScale1,
                    center = centerPoint,
                    style = Stroke(width = 4f)
                )

                // Second delayed wave ring
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(activePrimary.copy(alpha = pulseAlpha2 * 0.7f), activeSecondary.copy(alpha = 0f)),
                        center = centerPoint,
                        radius = baseRadius * pulseScale2
                    ),
                    radius = baseRadius * pulseScale2,
                    center = centerPoint
                )

                drawCircle(
                    color = activePrimary.copy(alpha = pulseAlpha2 * 0.6f),
                    radius = baseRadius * pulseScale2,
                    center = centerPoint,
                    style = Stroke(width = 4f)
                )
            } else {
                // Gentle decorative concentric rings when paused
                drawCircle(
                    color = primaryColor.copy(alpha = 0.2f),
                    radius = baseRadius * 0.9f,
                    center = centerPoint,
                    style = Stroke(width = 2f)
                )

                drawCircle(
                    color = secondaryColor.copy(alpha = 0.15f),
                    radius = baseRadius * 1.2f,
                    center = centerPoint,
                    style = Stroke(width = 2f)
                )
            }
        }
    }
}
