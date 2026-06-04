package com.example.chatappfragment.voiceCalls._bean

data class CallHistoryModel(
    val callId: String = "",
    val callerId: String = "",
    val receiverId: String = "",
    val callType: String = "voice",      // voice | video
    val status: String = "",            // ringing, accepted, rejected, missed, cancelled, completed
    val duration: Long = 0,             // in seconds
    val startedAt: Long = 0,
    val answeredAt: Long = 0,
    val endedAt: Long = 0,
    val type: String = "",              // incoming, outgoing, missed
    
    // Auxiliary fields
    val callerName: String = "",
    val receiverName: String = "",
    val callerUniqueId: String = "",
    val receiverUniqueId: String = ""
)