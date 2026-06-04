package com.example.chatappfragment.groupVoiceCall._bean

data class GroupCallParticipant(
    val uniqueId: String = "",
    val name: String = "",
    val status: String = "ringing", // ringing, connecting, connected, left, declined
    val isMuted: Boolean = false,
    val isSpeaking: Boolean = false,
    val joinTime: Long = 0L
)
