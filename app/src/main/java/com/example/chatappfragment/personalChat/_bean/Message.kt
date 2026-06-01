package com.example.chatappfragment.personalChat._bean

data class Message(
    val message: String = "",
    val senderId: String = "",
    val timestamp: Long = 0L,
    val read: Boolean = false,
    val type: String = "text", // text, image, video, doc
    val fileUrl: String = "",
    val fileName: String = ""
)