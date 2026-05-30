package com.example.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity

class HapticPlaybackService : Service() {

    companion object {
        const val CHANNEL_ID = "haptic_playback_channel"
        const val NOTIFICATION_ID = 8881
        
        const val ACTION_START = "com.example.action.START_FOREGROUND_PLAYBACK"
        const val ACTION_STOP = "com.example.action.STOP_FOREGROUND_PLAYBACK"
        
        const val EXTRA_TITLE = "extra_identity_title"
        const val EXTRA_ARTIST = "extra_identity_artist"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Haptic Sync Active"
        val artist = intent?.getStringExtra(EXTRA_ARTIST) ?: "Background Audio Engine"
        
        // Always call startForegroundPlayback immediately on every start invocation path
        startForegroundPlayback(title, artist)

        if (intent != null) {
            when (intent.action) {
                ACTION_STOP -> {
                    try {
                        stopForeground(true)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundPlayback(title: String, artist: String) {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText("Haptic Beat Sync is active • $artist")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID, 
                    notification, 
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            // Robust fallback if type-specific mediaPlayback service fails to launch due to background limits
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (fallbackEx: Throwable) {
                fallbackEx.printStackTrace()
                // Gracefully stop self to prevent system RemoteServiceException or fatal ANRs
                stopSelf()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Haptic Playback"
            val descriptionText = "Monitors real-time haptic beat sync playing in the background"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
