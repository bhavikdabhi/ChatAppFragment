package com.example.chatappfragment.voiceCalls.fcm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.chatappfragment.ChatApp
import com.example.chatappfragment.R
import com.example.chatappfragment.voiceCalls.IncomingCallActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class CallNotificationService : FirebaseMessagingService() {
    private val TAG = "CallNotificationService"

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "FCM Message received: ${remoteMessage.data}")

        val data = remoteMessage.data
        val action = data["action"]

        if (action == "INCOMING_CALL") {
            val callId = data["callId"] ?: ""
            val callerId = data["callerId"] ?: ""
            val callerName = data["callerName"] ?: "Unknown User"

            if (callId.isNotEmpty() && callerId.isNotEmpty()) {
                showIncomingCallNotification(callId, callerId, callerName)
            }
        }
    }

    private fun showIncomingCallNotification(callId: String, callerId: String, callerName: String) {
        Log.d(TAG, "Showing incoming call notification for $callerName ($callId)")

        // Intent to launch IncomingCallActivity
        val intent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("call_id", callId)
            putExtra("caller_id", callerId)
            putExtra("caller_name", callerName)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Notification builder with fullScreenIntent support
        val builder = NotificationCompat.Builder(this, ChatApp.INCOMING_CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.icon_call)
            .setContentTitle("Incoming Voice Call")
            .setContentText("$callerName is calling you")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)
            .setOngoing(true)

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(INCOMING_CALL_NOTIF_ID, builder.build())
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "New FCM Token generated: $token")
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid != null) {
            FirebaseDatabase.getInstance().getReference("Users")
                .child(uid)
                .child("fcmToken")
                .setValue(token)
        }
    }

    companion object {
        const val INCOMING_CALL_NOTIF_ID = 2027
    }
}
