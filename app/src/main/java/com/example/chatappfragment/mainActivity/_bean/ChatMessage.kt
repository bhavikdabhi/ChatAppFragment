package com.example.chatappfragment.mainActivity._bean

import com.example.chatappfragment.R

data class ChatMessage(
    val uid: String = "",
    val name: String = "",
    val message: String = "",
    val time: String = "",
    val imageUrl: Int = R.drawable.a,
    val unreadCount: Int = 0,
    val isGroup: Boolean = false,
    val isFavourite: Boolean = false,
    val uniqueId: String = "",
    val lastMessageTimestamp: Long = 0L,
    val isChat: String = "personal"
)