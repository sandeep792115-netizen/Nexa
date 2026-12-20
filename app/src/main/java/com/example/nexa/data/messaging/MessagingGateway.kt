package com.example.nexa.data.messaging

import com.example.nexa.core.common.Validators
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.TypingStatus
import kotlinx.coroutines.flow.Flow

/**
 * Indicates a non-retryable send failure (e.g., caller was removed from the group
 * or payload violates validation rules).
 */
class PermanentSendException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Contract for 1:1 and group messaging operations, allowing deterministic
 * multi-account testing without changing production Firestore behavior.
 */
interface MessagingGateway {
    fun observeConversations(uid: String): Flow<List<Conversation>>
    fun observeConversation(conversationId: String, uid: String): Flow<Conversation?>
    fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>>
    fun observeMessages(conversationId: String, uid: String, limit: Long = 100L): Flow<List<Message>>
    fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>>

    suspend fun getConversationFresh(conversationId: String): Conversation?
    suspend fun getOrCreateDirectConversation(otherUid: String): Result<String>
    suspend fun getOrCreateSavedConversation(): Result<String>
    suspend fun createGroupConversation(
        title: String,
        description: String,
        initialMemberUids: List<String>,
        creatorName: String,
        communityId: String? = null
    ): Result<String>

    suspend fun sendMessage(
        conversationId: String,
        senderName: String,
        memberUids: List<String>,
        body: String,
        type: String = "text",
        messageId: String = Validators.generateSortableMessageId(),
        replyToId: String? = null,
        replyToPreview: String? = null,
        forwarded: Boolean = false,
        locationLat: Double? = null,
        locationLng: Double? = null,
        locationLabel: String? = null,
        pollQuestion: String? = null,
        pollOptions: List<String>? = null,
        localMediaId: String? = null,
        mediaUrl: String? = null,
        mediaStoragePath: String? = null,
        mediaMimeType: String? = null,
        mediaFileName: String? = null,
        mediaSizeBytes: Long? = null,
        mediaDurationSec: Long? = null,
        expiresAtMs: Long? = null,
        scheduledForMs: Long? = null,
        clientCreatedAtMs: Long = System.currentTimeMillis(),
        clientSeq: Long = 0L,
        e2eeMediaKeyB64: String? = null,
        e2eeMediaSha256B64: String? = null,
        quizCorrectOption: Int? = null,
        quizExplanation: String? = null,
        stickerId: String? = null
    ): Result<String>

    suspend fun editMessage(conversationId: String, message: Message, newBody: String): Result<Unit>
    suspend fun deleteMessageForEveryone(conversationId: String, messageId: String): Result<Unit>
    suspend fun deleteMessageForMe(conversationId: String, message: Message): Result<Unit>
    suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit>
    suspend fun togglePinMessage(conversationId: String, message: Message): Result<Unit>
    suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int): Result<Unit>

    suspend fun fetchUndeliveredIncomingIds(conversationId: String, uid: String, limit: Long = 50L): List<String>
    suspend fun markMessagesDelivered(conversationId: String, messageIds: List<String>): Result<Unit>
    suspend fun markMessagesRead(
        conversationId: String,
        messageIds: List<String>,
        sendReadReceipts: Boolean
    ): Result<Unit>

    suspend fun setTyping(conversationId: String, displayName: String, memberUids: List<String>, typing: Boolean)

    suspend fun setActivity(
        conversationId: String,
        displayName: String,
        memberUids: List<String>,
        activity: String,
        deviceId: String = ""
    ) {
        setTyping(
            conversationId = conversationId,
            displayName = displayName,
            memberUids = memberUids,
            typing = activity != "idle" && activity.isNotBlank()
        )
    }

    suspend fun updateChatPref(
        conversationId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        muted: Boolean? = null,
        clearedBeforeMs: Long? = null,
        unreadCount: Long? = null,
        markReadNow: Boolean = false,
        folder: String? = null,
        clearFolder: Boolean = false
    ): Result<Unit>

    suspend fun updateGroupDetails(
        conversationId: String,
        title: String,
        description: String,
        announcement: String?,
        disappearingSeconds: Long
    ): Result<Unit>

    suspend fun updateDisappearingTimer(conversationId: String, seconds: Long): Result<Unit>

    suspend fun updateGroupMembership(
        conversationId: String,
        memberUids: List<String>,
        adminUids: List<String>,
        moderatorUids: List<String>
    ): Result<Unit>

    suspend fun leaveGroup(conversation: Conversation): Result<Unit>
    suspend fun createGroupInvite(conversation: Conversation): Result<String>
    suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String): Result<String>
    fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>>
    suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean): Result<Unit>
    suspend fun searchMessagesInConversations(
        conversations: List<Conversation>,
        uid: String,
        query: String
    ): List<Pair<Conversation, Message>>
}
