package com.example.chatappfragment.personalChat._bean

import com.google.firebase.database.Exclude

data class Message(
    val messageId: String = "",
    val senderId: String = "",
    val type: String = "text",             // text,image,video,audio,voice,document,location,contact,gif,sticker
    val text: String = "",
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val fileName: String = "",
    val fileSize: Long = 0L,
    val mimeType: String = "",
    val duration: Long = 0L,
    val replyToMessageId: String = "",
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deletedForEveryone: Boolean = false,
    val sentAt: Long = 0L,
    val deliveredTo: Map<String, Boolean> = emptyMap(),
    val readBy: Map<String, Long> = emptyMap(),
    
    // For backward compatibility
    val senderName: String = ""
) {
    @get:Exclude
    val message: String
        get() = text

    @get:Exclude
    val fileUrl: String
        get() = mediaUrl

    @get:Exclude
    val timestamp: Long
        get() = sentAt

    @get:Exclude
    val read: Boolean
        get() = readBy.keys.any { it != senderId }
}