package com.example.nexa.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class PublicUser(
    @DocumentId val id: String = "",
    val uid: String = "",
    val username: String = "",
    val usernameLower: String = "",
    val displayName: String = "",
    val bio: String = "",
    val photoUrl: String? = null,
    val showOnline: Boolean = true,
    val showLastSeen: Boolean = true,
    val onlineVisibility: String = "everyone",
    val lastSeenVisibility: String = "everyone",
    val typingVisibility: String = "everyone",
    val hideOnlineWhileUsing: Boolean = false,
    val online: Boolean = false,
    val allowUnknownMessages: Boolean = true,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectiveUid: String get() = uid.ifBlank { id }
}

@Keep
@IgnoreExtraProperties
data class PrivateUser(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String? = null,
    val readReceipts: Boolean = true,
    val typingIndicators: Boolean = true,
    val onlineVisibility: String = "everyone",
    val lastSeenVisibility: String = "everyone",
    val typingVisibility: String = "everyone",
    val hideOnlineWhileUsing: Boolean = false,
    val profilePhotoVisibility: String = "everyone",
    val bioVisibility: String = "everyone",
    val savedBio: String? = null,
    val savedPhotoUrl: String? = null,
    val aiEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UsernameClaim(
    @DocumentId val id: String = "",
    val uid: String = "",
    val username: String = "",
    val usernameLower: String = "",
    val displayName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DeviceRecord(
    @DocumentId val id: String = "",
    val deviceName: String = "",
    val platform: String = "android",
    val appVersion: String = "1.0",
    val pushToken: String? = null,
    @ServerTimestamp val registeredAt: Timestamp? = null,
    @ServerTimestamp val lastActiveAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatPref(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val customSound: String? = null,
    val clearedBeforeMs: Long = 0L,
    val unreadCount: Long = 0L,
    val folder: String? = null,
    @ServerTimestamp val lastReadAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BlockRecord(
    @DocumentId val id: String = "",
    val blockedUid: String = "",
    val blockedUsername: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BookmarkRecord(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val messageId: String = "",
    val senderName: String = "",
    val body: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class ConversationType(val raw: String) {
    DIRECT("direct"),
    GROUP("group"),
    SAVED("saved");

    companion object {
        fun fromRaw(raw: String): ConversationType =
            entries.firstOrNull { it.raw == raw } ?: DIRECT
    }
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val type: String = "direct",
    val title: String = "",
    val description: String = "",
    val announcement: String? = null,
    val communityId: String? = null,
    val inviteCode: String? = null,
    val disappearingSeconds: Long = 0L,
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val adminUids: List<String> = emptyList(),
    val moderatorUids: List<String> = emptyList(),
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val topic: String? = null,
    val isChannel: Boolean = false,
    val isPublic: Boolean = false,
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedType: ConversationType get() = ConversationType.fromRaw(type)
    fun otherMemberUid(myUid: String): String? = memberUids.firstOrNull { it != myUid }
}

enum class MessageType(val raw: String) {
    TEXT("text"),
    IMAGE("image"),
    VIDEO("video"),
    AUDIO("audio"),
    DOCUMENT("document"),
    LOCATION("location"),
    POLL("poll"),
    STICKER("sticker"),
    SYSTEM("system"),
    VOICE_NOTE("voice_note"),
    LOCAL_ATTACHMENT("local_attachment");

    companion object {
        fun fromRaw(raw: String): MessageType =
            entries.firstOrNull { it.raw == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class Message(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val type: String = "text",
    val body: String = "",
    val replyToId: String? = null,
    val replyToPreview: String? = null,
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val editedHistory: List<String>? = null,
    val deletedForEveryone: Boolean = false,
    val pinned: Boolean = false,
    val hiddenForUids: List<String> = emptyList(),
    val deliveredToUids: List<String> = emptyList(),
    val readByUids: List<String> = emptyList(),
    val reactions: Map<String, List<String>> = emptyMap(),
    val locationLat: Double? = null,
    val locationLng: Double? = null,
    val locationLabel: String? = null,
    val pollQuestion: String? = null,
    val pollOptions: List<String>? = null,
    val pollVotes: Map<String, Long>? = null,
    val quizCorrectOption: Int? = null,
    val quizExplanation: String? = null,
    val stickerId: String? = null,
    val localMediaId: String? = null,
    val mediaUrl: String? = null,
    val mediaStoragePath: String? = null,
    val mediaMimeType: String? = null,
    val mediaFileName: String? = null,
    val mediaSizeBytes: Long? = null,
    val mediaDurationSec: Long? = null,
    val expiresAtMs: Long? = null,
    val scheduledForMs: Long? = null,
    val memberUids: List<String> = emptyList(),
    val e2eeVersion: Int = 0,
    val e2eeCiphertext: String? = null,
    val e2eeRecipients: Map<String, String>? = null,
    val e2eeSignature: String? = null,
    val e2eeSenderKeyVersion: Int = 0,
    val e2eeSenderFingerprint: String? = null,
    val clientCreatedAtMs: Long = 0L,
    val clientSeq: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val editedAt: Timestamp? = null,
    @get:Exclude val pendingWrite: Boolean = false,
    @get:Exclude val e2eeStatus: String = "none",
    @get:Exclude val e2eeError: String? = null,
    @get:Exclude val e2eeMediaKeyB64: String? = null,
    @get:Exclude val e2eeMediaSha256B64: String? = null,
    @get:Exclude val e2eeMediaEncrypted: Boolean = false
) {
    val parsedType: MessageType get() = MessageType.fromRaw(type)
    @get:Exclude
    val isEncrypted: Boolean get() = e2eeVersion > 0
}

@Keep
@IgnoreExtraProperties
data class TypingStatus(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val typing: Boolean = false,
    val activity: String = "typing",
    val deviceId: String = "",
    val clientUpdatedAtMs: Long = 0L,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ContactRecord(
    @DocumentId val id: String = "",
    val contactUid: String = "",
    val username: String = "",
    val displayName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StatusUpdate(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val ownerUsername: String = "",
    val text: String = "",
    val accentHex: String = "#4F46E5",
    val viewerUids: List<String> = emptyList(),
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0L && nowMs >= expiresAtMs
}

@Keep
@IgnoreExtraProperties
data class GroupInvite(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val title: String = "",
    val createdBy: String = "",
    val adminUids: List<String> = emptyList(),
    val revoked: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class JoinRequest(
    @DocumentId val id: String = "",
    val uid: String = "",
    val username: String = "",
    val displayName: String = "",
    val inviteCode: String = "",
    val adminUids: List<String> = emptyList(),
    val status: String = "pending",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Community(
    @DocumentId val id: String = "",
    val title: String = "",
    val description: String = "",
    val announcement: String? = null,
    val inviteCode: String? = null,
    val createdBy: String = "",
    val adminUids: List<String> = emptyList(),
    val memberUids: List<String> = emptyList(),
    val groupIds: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val calleeId: String = "",
    val calleeName: String = "",
    val participantUids: List<String> = emptyList(),
    val callType: String = "audio",
    val status: String = "ringing",
    val durationSeconds: Long = 0L,
    val offerSdp: String? = null,
    val offerType: String? = null,
    val answerSdp: String? = null,
    val answerType: String? = null,
    val iceRestartCount: Long = 0L,
    @ServerTimestamp val offerUpdatedAt: Timestamp? = null,
    @ServerTimestamp val answerUpdatedAt: Timestamp? = null,
    @ServerTimestamp val connectedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val endedAt: Timestamp? = null
) {
    val terminal: Boolean
        get() = status in setOf("ended", "rejected", "missed", "cancelled")
}

@Keep
@IgnoreExtraProperties
data class IceCandidateRecord(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val role: String = "caller",
    val participantUids: List<String> = emptyList(),
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

object PendingMessageStatus {
    const val QUEUED = "queued"
    const val SENDING = "sending"
    const val FAILED = "failed"
    const val PERMANENT_FAILED = "permanent_failed"
}

object MediaUploadStatus {
    const val QUEUED = "queued"
    const val UPLOADING = "uploading"
    const val SENDING_MESSAGE = "sending_message"
    const val FAILED = "failed"
    const val PERMANENT_FAILED = "permanent_failed"
    const val CANCELLED = "cancelled"
}

/**
 * Compares two Firestore [Timestamp]s with full second + nanosecond precision.
 * Null timestamps sort before non-null timestamps.
 */
fun compareTimestamps(a: Timestamp?, b: Timestamp?): Int {
    if (a === b) return 0
    if (a == null) return -1
    if (b == null) return 1
    val secCmp = a.seconds.compareTo(b.seconds)
    return if (secCmp != 0) secCmp else a.nanoseconds.compareTo(b.nanoseconds)
}

fun sortMessagesChronologically(messages: List<Message>): List<Message> {
    if (messages.isEmpty()) return emptyList()
    val deduped = LinkedHashMap<String, Message>(messages.size)
    for (msg in messages) {
        val existing = deduped[msg.id]
        if (existing == null) {
            deduped[msg.id] = msg
        } else {
            val preferIncoming = when {
                existing.pendingWrite && !msg.pendingWrite -> true
                !existing.pendingWrite && msg.pendingWrite -> false
                compareTimestamps(msg.updatedAt, existing.updatedAt) > 0 -> true
                compareTimestamps(msg.updatedAt, existing.updatedAt) < 0 -> false
                else -> (msg.deliveredToUids.size + msg.readByUids.size) >
                    (existing.deliveredToUids.size + existing.readByUids.size)
            }
            if (preferIncoming) deduped[msg.id] = msg
        }
    }
    return deduped.values.sortedWith(
        compareBy<Message>(
            { it.createdAt?.seconds ?: Long.MAX_VALUE },
            { it.createdAt?.nanoseconds ?: Int.MAX_VALUE },
            { if (it.clientCreatedAtMs > 0L) it.clientCreatedAtMs else Long.MAX_VALUE },
            { it.clientSeq },
            { it.id }
        )
    )
}
