package com.example.chatappfragment.voiceCalls._bean

data class CallHistoryModel(
    val callId: String = "",
    val callerId: String = "",
    val receiverId: String = "",
    val callerName: String = "",
    val receiverName: String = "",
    val type: String = "",      // incoming, outgoing, missed
    val status: String = "",    // completed, missed, rejected, cancelled
    val duration: Long = 0,     // in seconds
    val startedAt: Long = 0,
    val endedAt: Long = 0,
    val callerUniqueId: String = "",
    val receiverUniqueId: String = ""
)