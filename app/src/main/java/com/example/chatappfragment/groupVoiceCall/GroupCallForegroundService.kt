package com.example.chatappfragment.groupVoiceCall

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.chatappfragment.ChatApp
import com.example.chatappfragment.R
import com.example.chatappfragment.voiceCalls.audio.AudioRoutingManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class GroupCallForegroundService : Service() {
    private val TAG = "GroupCallForegroundService"

    @Inject
    lateinit var audioRoutingManager: AudioRoutingManager

    private var isMuted = false
    private var isSpeakerOn = false
    private var groupName = "Group Call"
    private var groupId = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.d(TAG, "Service started with action: $action")

        when (action) {
            ACTION_START_CALL -> {
                groupName = intent.getStringExtra(EXTRA_GROUP_NAME) ?: "Group Call"
                groupId = intent.getStringExtra(EXTRA_GROUP_ID) ?: ""
                
                // Initialize audio routing session
                audioRoutingManager.startAudioSession()
                
                // Start Foreground with notification
                startForegroundServiceCompat()
            }
            ACTION_TOGGLE_MUTE -> {
                isMuted = !isMuted
                
                // Broadcast state change back to active calling Activity/VM
                sendBroadcast(Intent(ACTION_STATE_CHANGED).apply {
                    putExtra(EXTRA_MUTED, isMuted)
                    putExtra(EXTRA_SPEAKER, isSpeakerOn)
                })
                updateNotification()
            }
            ACTION_TOGGLE_SPEAKER -> {
                isSpeakerOn = !isSpeakerOn
                val route = if (isSpeakerOn) {
                    AudioRoutingManager.AudioRoute.SPEAKER
                } else {
                    AudioRoutingManager.AudioRoute.EARPIECE
                }
                audioRoutingManager.setAudioRoute(route)
                
                // Broadcast state change back to active calling Activity/VM
                sendBroadcast(Intent(ACTION_STATE_CHANGED).apply {
                    putExtra(EXTRA_MUTED, isMuted)
                    putExtra(EXTRA_SPEAKER, isSpeakerOn)
                })
                updateNotification()
            }
            ACTION_END_CALL -> {
                Log.d(TAG, "Ending call from notification action")
                
                // Broadcast to active UI to close
                sendBroadcast(Intent(ACTION_FINISH_CALL))
                stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    private fun startForegroundServiceCompat() {
        val notification = createCallNotification()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createCallNotification(): Notification {
        // Pending Intent to reopen GroupVoiceCallActivity
        val callScreenIntent = Intent(this, GroupVoiceCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val callScreenPendingIntent = PendingIntent.getActivity(
            this,
            0,
            callScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Pending Intents for notification actions
        val muteIntent = Intent(this, GroupCallForegroundService::class.java).apply {
            action = ACTION_TOGGLE_MUTE
        }
        val mutePendingIntent = PendingIntent.getService(
            this,
            1,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val speakerIntent = Intent(this, GroupCallForegroundService::class.java).apply {
            action = ACTION_TOGGLE_SPEAKER
        }
        val speakerPendingIntent = PendingIntent.getService(
            this,
            2,
            speakerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(this, GroupCallForegroundService::class.java).apply {
            action = ACTION_END_CALL
        }
        val endPendingIntent = PendingIntent.getService(
            this,
            3,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteLabel = if (isMuted) "Unmute" else "Mute"
        val speakerLabel = if (isSpeakerOn) "Earpiece" else "Speaker"

        return NotificationCompat.Builder(this, ChatApp.ONGOING_CALL_CHANNEL_ID)
            .setContentTitle("Ongoing Group Voice Call")
            .setContentText("Active call in $groupName")
            .setSmallIcon(R.drawable.icon_call)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(callScreenPendingIntent)
            .addAction(R.drawable.profileicon, muteLabel, mutePendingIntent)
            .addAction(R.drawable.profileicon, speakerLabel, speakerPendingIntent)
            .addAction(R.drawable.profileicon, "End", endPendingIntent)
            .build()
    }

    private fun updateNotification() {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        notificationManager.notify(NOTIFICATION_ID, createCallNotification())
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "Service destroyed")
        audioRoutingManager.stopAudioSession()
    }

    companion object {
        const val NOTIFICATION_ID = 2027
        
        const val ACTION_START_CALL = "com.example.chatappfragment.groupVoiceCall.START_CALL"
        const val ACTION_TOGGLE_MUTE = "com.example.chatappfragment.groupVoiceCall.TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.example.chatappfragment.groupVoiceCall.TOGGLE_SPEAKER"
        const val ACTION_END_CALL = "com.example.chatappfragment.groupVoiceCall.END_CALL"
        
        const val ACTION_STATE_CHANGED = "com.example.chatappfragment.groupVoiceCall.CALL_STATE_CHANGED"
        const val ACTION_FINISH_CALL = "com.example.chatappfragment.groupVoiceCall.FINISH_CALL"
        
        const val EXTRA_GROUP_NAME = "extra_group_name"
        const val EXTRA_GROUP_ID = "extra_group_id"
        const val EXTRA_MUTED = "extra_muted"
        const val EXTRA_SPEAKER = "extra_speaker"

        fun start(context: Context, groupName: String, groupId: String) {
            val intent = Intent(context, GroupCallForegroundService::class.java).apply {
                action = ACTION_START_CALL
                putExtra(EXTRA_GROUP_NAME, groupName)
                putExtra(EXTRA_GROUP_ID, groupId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GroupCallForegroundService::class.java)
            context.stopService(intent)
        }
    }
}
