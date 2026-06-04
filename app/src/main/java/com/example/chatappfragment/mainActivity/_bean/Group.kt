package com.example.chatappfragment.mainActivity._bean

data class Group(
    val groupId: String = "",
    val groupName: String = "",
    val groupIcon: String = "default",
    val createdBy: String = "",
    val createdAt: Long = 0L,
    val members: Map<String, String> = emptyMap() // Map of userId -> role (e.g. "admin", "member")
)
