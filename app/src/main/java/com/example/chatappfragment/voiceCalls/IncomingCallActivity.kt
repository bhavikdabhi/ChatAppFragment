package com.example.chatappfragment.voiceCalls

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import com.example.chatappfragment.databinding.ActivityIncomingCallBinding
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.example.chatappfragment.voiceCalls.repository.CallRepository
import com.example.chatappfragment.voiceCalls.fcm.CallNotificationService
import com.example.chatappfragment.groupVoiceCall.GroupVoiceCallActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class IncomingCallActivity : AppCompatActivity() {
    private val TAG = "IncomingCallActivity"

    private lateinit var binding: ActivityIncomingCallBinding
    private var ringtone: Ringtone? = null

    @Inject
    lateinit var callRepository: CallRepository

    @Inject
    lateinit var firebaseDatabase: FirebaseDatabase

    @Inject
    lateinit var firebaseAuth: FirebaseAuth

    private var callId = ""
    private var callerId = ""
    private var callerName = "Caller"
    private var receiverName = "User"
    private var isGroupCall = false
    private var groupId = ""
    private var groupCallId = ""
    private var receiverUniqueId = ""
    private var isCallAccepted = false
    
    private var callRefListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityIncomingCallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        callId = intent.getStringExtra("call_id") ?: ""
        callerId = intent.getStringExtra("caller_id") ?: ""
        callerName = intent.getStringExtra("caller_name") ?: "Unknown User"
        receiverName = intent.getStringExtra("receiver_name") ?: "User"
        isGroupCall = intent.getBooleanExtra("is_group_call", false)
        groupId = intent.getStringExtra("group_id") ?: ""
        groupCallId = intent.getStringExtra("group_call_id") ?: ""
        receiverUniqueId = intent.getStringExtra("receiver_unique_id") ?: ""

        binding.tvCallerName.text = if (isGroupCall) receiverName else callerName

        // Start playing ringtone
        playRingtone()

        // Listen for call cancellation from caller
        listenForCallCancellation()

        binding.btnAccept.setOnClickListener {
            acceptCall()
        }

        binding.btnDecline.setOnClickListener {
            declineCall()
        }
    }

    private fun playRingtone() {
        try {
            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(applicationContext, ringtoneUri)
            ringtone?.play()
        } catch (e: Exception) {
            Log.e(TAG, "Error playing ringtone: ${e.message}")
        }
    }

    private fun stopRingtone() {
        ringtone?.stop()
    }

    private fun listenForCallCancellation() {
        if (callId.isEmpty()) return
        
        val callRef = if (isGroupCall) {
            firebaseDatabase.getReference("group_calls").child(groupId)
        } else {
            firebaseDatabase.getReference("calls").child(callId)
        }
        
        callRefListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    Log.d(TAG, "Call node deleted. Closing screen.")
                    cleanupAndFinish()
                    return
                }
                val status = snapshot.child("status").value?.toString() ?: ""
                Log.d(TAG, "Call status updated: $status")
                
                if (status == "ended" || status == "cancelled") {
                    Log.d(TAG, "Caller cancelled or ended the call. Closing screen.")
                    cleanupAndFinish()
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Database error: ${error.message}")
            }
        }
        
        callRef.addValueEventListener(callRefListener!!)
    }

    private fun acceptCall() {
        isCallAccepted = true
        stopRingtone()
        cancelIncomingNotification()
        
        // Remove DB signaling listener before moving forward
        removeCallListener()

        val currentUserId = firebaseAuth.currentUser?.uid ?: ""

        if (isGroupCall) {
            // Delete invitation
            if (currentUserId.isNotEmpty() && groupId.isNotEmpty()) {
                firebaseDatabase.getReference("call_invitations")
                    .child(currentUserId)
                    .child(groupId)
                    .removeValue()
            }

            // Launch GroupVoiceCallActivity
            val intent = Intent(this, GroupVoiceCallActivity::class.java).apply {
                putExtra("group_id", groupId)
                putExtra("group_name", receiverName)
                putExtra("group_call_id", groupCallId)
                putExtra("caller_id", callerId)
                putExtra("caller_name", callerName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(intent)
            finish()
        } else {
            // Update signaling state to answering
            if (callId.isNotEmpty()) {
                firebaseDatabase.getReference("calls").child(callId).child("status").setValue("answering")
            }

            // Launch VoiceCallActivity
            val intent = Intent(this, VoiceCallActivity::class.java).apply {
                putExtra("call_id", callId)
                putExtra("caller_id", callerId)
                putExtra("caller_name", callerName)
                putExtra("receiver_name", receiverName)
                putExtra("is_outgoing", false)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(intent)
            finish()
        }
    }

    private fun declineCall() {
        stopRingtone()
        cancelIncomingNotification()

        val currentUserId = firebaseAuth.currentUser?.uid ?: ""

        if (isGroupCall) {
            if (currentUserId.isNotEmpty() && groupId.isNotEmpty()) {
                // Delete invitation for current user
                firebaseDatabase.getReference("call_invitations")
                    .child(currentUserId)
                    .child(groupId)
                    .removeValue()

                val updateStatus = { uniqueId: String ->
                    if (uniqueId.isNotEmpty()) {
                        firebaseDatabase.getReference("group_calls")
                            .child(groupId)
                            .child("participants")
                            .child(uniqueId)
                            .child("status")
                            .setValue("declined")
                    }
                }

                if (receiverUniqueId.isNotEmpty()) {
                    updateStatus(receiverUniqueId)
                } else {
                    firebaseDatabase.getReference("Users").child(currentUserId).child("uniqueId")
                        .addListenerForSingleValueEvent(object : ValueEventListener {
                            override fun onDataChange(snapshot: DataSnapshot) {
                                val uId = snapshot.value?.toString() ?: ""
                                updateStatus(uId)
                            }
                            override fun onCancelled(error: DatabaseError) {}
                        })
                }
            }
        } else {
            // Log history as rejected/missed (for private call)
            if (callId.isNotEmpty() && currentUserId.isNotEmpty()) {
                val startedAt = System.currentTimeMillis()
                
                val callerLog = CallHistoryModel(
                    callId = callId,
                    callerId = callerId,
                    receiverId = currentUserId,
                    callerName = callerName,
                    receiverName = receiverName,
                    type = "outgoing",
                    status = "rejected",
                    duration = 0L,
                    startedAt = startedAt,
                    endedAt = startedAt
                )

                val receiverLog = CallHistoryModel(
                    callId = callId,
                    callerId = callerId,
                    receiverId = currentUserId,
                    callerName = callerName,
                    receiverName = receiverName,
                    type = "incoming",
                    status = "rejected",
                    duration = 0L,
                    startedAt = startedAt,
                    endedAt = startedAt
                )

                callRepository.insertCallHistory(callerLog, receiverLog)

                // Update signaling state to rejected
                firebaseDatabase.getReference("calls").child(callId).child("status").setValue("rejected")
            }
        }

        cleanupAndFinish()
    }

    private fun cancelIncomingNotification() {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(CallNotificationService.INCOMING_CALL_NOTIF_ID)
    }

    private fun removeCallListener() {
        callRefListener?.let {
            val ref = if (isGroupCall) {
                firebaseDatabase.getReference("group_calls").child(groupId)
            } else {
                firebaseDatabase.getReference("calls").child(callId)
            }
            ref.removeEventListener(it)
        }
        callRefListener = null
    }

    private fun cleanupAndFinish() {
        stopRingtone()
        cancelIncomingNotification()
        removeCallListener()
        finish()
    }

    override fun onDestroy() {
        if (isGroupCall && !isCallAccepted) {
            val currentUserId = firebaseAuth.currentUser?.uid ?: ""
            if (currentUserId.isNotEmpty() && groupId.isNotEmpty()) {
                val updateStatus = { uniqueId: String ->
                    if (uniqueId.isNotEmpty()) {
                        firebaseDatabase.getReference("group_calls")
                            .child(groupId)
                            .child("participants")
                            .child(uniqueId)
                            .child("status")
                            .addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(snapshot: DataSnapshot) {
                                    val currentStatus = snapshot.value?.toString() ?: ""
                                    if (currentStatus == "ringing" || currentStatus == "connecting" || currentStatus.isEmpty()) {
                                        snapshot.ref.setValue("declined")
                                    }
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }
                }

                if (receiverUniqueId.isNotEmpty()) {
                    updateStatus(receiverUniqueId)
                } else {
                    firebaseDatabase.getReference("Users").child(currentUserId).child("uniqueId")
                        .addListenerForSingleValueEvent(object : ValueEventListener {
                            override fun onDataChange(snapshot: DataSnapshot) {
                                val uId = snapshot.value?.toString() ?: ""
                                updateStatus(uId)
                            }
                            override fun onCancelled(error: DatabaseError) {}
                        })
                }
            }
        }
        cleanupAndFinish()
        super.onDestroy()
    }
}
