package com.example.nexa.navigation

import android.net.Uri

object NexaRoutes {
    const val CHATS = "chats"
    const val UPDATES = "updates"
    const val COMMUNITIES = "communities"
    const val ASSISTANT = "assistant"
    const val SETTINGS = "settings"

    const val NEW_CONVERSATION = "new_conversation"
    const val GLOBAL_SEARCH = "global_search"
    const val SAVED_HUB = "saved_hub"
    const val PROFILE_SETTINGS = "profile_settings"
    const val APPEARANCE_SETTINGS = "appearance_settings"
    const val PRIVACY_SETTINGS = "privacy_settings"
    const val SECURITY_SETTINGS = "security_settings"
    const val NOTIFICATION_SETTINGS = "notification_settings"
    const val BLOCKED_USERS = "blocked_users"
    const val ABOUT = "about"

    const val CONVERSATION = "conversation/{conversationId}"
    const val CREATE_GROUP = "create_group?communityId={communityId}"
    const val COMMUNITY_DETAIL = "community/{communityId}"
    const val MEDIA_VIEWER = "media/{mediaId}"
    const val DOCUMENT_VIEWER = "document/{mediaId}"

    val topLevelRoutes = setOf(CHATS, UPDATES, COMMUNITIES, ASSISTANT, SETTINGS)

    fun conversation(conversationId: String): String = "conversation/${Uri.encode(conversationId)}"
    fun createGroup(communityId: String? = null): String =
        if (communityId.isNullOrBlank()) "create_group" else "create_group?communityId=${Uri.encode(communityId)}"
    fun communityDetail(communityId: String): String = "community/${Uri.encode(communityId)}"
    fun mediaViewer(mediaId: String): String = "media/${Uri.encode(mediaId)}"
    fun documentViewer(mediaId: String): String = "document/${Uri.encode(mediaId)}"
}
