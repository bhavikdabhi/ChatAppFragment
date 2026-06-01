package com.example.chatappfragment

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import dagger.hilt.android.HiltAndroidApp
import org.webrtc.PeerConnectionFactory

@HiltAndroidApp
class ChatApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // Initialize WebRTC PeerConnectionFactory options globally
        val options = PeerConnectionFactory.InitializationOptions.builder(this)
            .setEnableInternalTracer(true)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(options)

        // Create call notification channels
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java)

            // 1. Incoming Call Channel (High priority, custom ringtone)
            val incomingChannel = NotificationChannel(
                INCOMING_CALL_CHANNEL_ID,
                "Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notification channel for incoming audio calls."
                enableLights(true)
                enableVibration(true)
                // Set default ringtone
                val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val audioAttributes = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .build()
                setSound(soundUri, audioAttributes)
            }

            // 2. Ongoing Call Channel (Low priority, silent)
            val ongoingChannel = NotificationChannel(
                ONGOING_CALL_CHANNEL_ID,
                "Ongoing Calls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notification channel for ongoing audio calls."
                setSound(null, null)
                enableVibration(false)
            }

            notificationManager?.createNotificationChannel(incomingChannel)
            notificationManager?.createNotificationChannel(ongoingChannel)
        }
    }

    companion object {
        const val INCOMING_CALL_CHANNEL_ID = "incoming_call_channel"
        const val ONGOING_CALL_CHANNEL_ID = "ongoing_call_channel"
    }
}

