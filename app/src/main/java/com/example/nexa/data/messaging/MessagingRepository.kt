package com.example.nexa.data.messaging

import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.crypto.DecryptedMessagePayload
import com.example.nexa.core.crypto.E2eeConstants
import com.example.nexa.core.crypto.E2eeManager
import com.example.nexa.core.crypto.EncryptedEnvelope
import com.example.nexa.core.crypto.MissingRecipientKeyException
import com.example.nexa.core.crypto.PeerKeyChangedException
import com.example.nexa.core.crypto.encryptedConversationPreview
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.example.nexa.data.users.cleanMap
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.GroupInvite
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.TypingStatus
import com.example.nexa.domain.model.compareTimestamps
import com.example.nexa.domain.model.sortMessagesChronologically
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID

class MessagingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val e2eeManager: E2eeManager? = null
) : MessagingGateway {

    companion object {
        private const val SEND_TIMEOUT_MS = 12_000L
        private const val VERIFY_TIMEOUT_MS = 6_000L
        private const val RECEIPT_BATCH_SIZE = 40
    }

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    private suspend fun decryptList(uid: String, messages: List<Message>): List<Message> {
        val crypto = e2eeManager ?: return messages
        if (messages.none { it.isEncrypted && !it.deletedForEveryone }) return messages
        return withContext(Dispatchers.IO) {
            messages.map { msg -> if (msg.isEncrypted && !msg.deletedForEveryone) crypto.decryptMessage(uid, msg) else msg }
        }
    }

    private fun shouldEncryptType(type: String): Boolean =
        e2eeManager != null && type != "system" && type != "poll" && type != "sticker" && type != "sticker"

    private fun mapMessageSnapshot(snap: QuerySnapshot, uid: String): List<Message> {
        val nowMs = System.currentTimeMillis()
        val list = snap.documents.mapNotNull { doc ->
            doc.toObject(Message::class.java, ServerTimestampBehavior.ESTIMATE)
                ?.copy(pendingWrite = doc.metadata.hasPendingWrites())
        }
        return sortMessagesChronologically(
            list.filter { msg ->
                uid !in msg.hiddenForUids &&
                    (msg.expiresAtMs == null || msg.expiresAtMs == 0L || msg.expiresAtMs > nowMs)
            }
        )
    }

    private fun isPermissionOrExists(error: Throwable): Boolean {
        val code = (unwrapFirestoreErrorOrRethrow(error) as? FirebaseFirestoreException)?.code
        return code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
            code == FirebaseFirestoreException.Code.ALREADY_EXISTS
    }

    override fun observeConversations(uid: String): Flow<List<Conversation>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        emitAll(
            db.collection("conversations")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Conversation::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedWith { a, b ->
                            val aTs = a.lastMessageAt ?: a.updatedAt ?: a.createdAt
                            val bTs = b.lastMessageAt ?: b.updatedAt ?: b.createdAt
                            compareTimestamps(bTs, aTs)
                        }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, "conversations")
                    throw root
                }
        )
    }

    override fun observeConversation(conversationId: String, uid: String): Flow<Conversation?> = flow {
        if (uid.isBlank() || !Validators.isValidId(conversationId)) { emit(null); return@flow }
        val path = "conversations/$conversationId"
        emitAll(
            db.collection("conversations").document(conversationId).snapshots()
                .map { it.toObject(Conversation::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.GET, path)
                    throw root
                }
        )
    }

    override suspend fun getConversationFresh(conversationId: String): Conversation? {
        if (!Validators.isValidId(conversationId)) return null
        return runCatching {
            withTimeout(VERIFY_TIMEOUT_MS) {
                db.collection("conversations").document(conversationId)
                    .get().await()
                    .toObject(Conversation::class.java, ServerTimestampBehavior.ESTIMATE)
            }
        }.getOrNull()
    }

    override fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> = flow {
        if (uid.isBlank()) { emit(emptyMap()); return@flow }
        val path = "users/$uid/chatPrefs"
        emitAll(
            db.collection("users").document(uid).collection("chatPrefs").snapshots()
                .map { snap ->
                    snap.toObjects(ChatPref::class.java, ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.conversationId.ifBlank { it.id } }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    throw root
                }
        )
    }

    override fun observeMessages(conversationId: String, uid: String, limit: Long): Flow<List<Message>> = flow {
        if (uid.isBlank() || !Validators.isValidId(conversationId)) { emit(emptyList()); return@flow }
        val clamped = limit.coerceIn(20L, 500L)
        val path = "conversations/$conversationId/messages"
        val baseQuery = db.collection("conversations").document(conversationId)
            .collection("messages")
            .whereArrayContains("memberUids", uid)
        emitAll(
            baseQuery
                .orderBy(FieldPath.documentId(), Query.Direction.ASCENDING)
                .limitToLast(clamped)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snap -> decryptList(uid, mapMessageSnapshot(snap, uid)) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    val code = (root as? FirebaseFirestoreException)?.code
                    if (code == FirebaseFirestoreException.Code.FAILED_PRECONDITION) {
                        // Fallback when the backend does not expose an index for (memberUids, __name__)
                        emitAll(
                            baseQuery
                                .snapshots(MetadataChanges.INCLUDE)
                                .map { snap -> decryptList(uid, mapMessageSnapshot(snap, uid).takeLast(clamped.toInt())) }
                                .catch { fbErr ->
                                    val fbRoot = unwrapFirestoreErrorOrRethrow(fbErr)
                                    if (auth.currentUser?.uid == uid) handleFirestoreError(fbRoot, OperationType.LIST, path)
                                    throw fbRoot
                                }
                        )
                    } else {
                        if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                        throw root
                    }
                }
        )
    }

    override fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>> = flow {
        if (uid.isBlank() || !Validators.isValidId(conversationId)) { emit(emptyList()); return@flow }
        val path = "conversations/$conversationId/typing"
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("typing")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(TypingStatus::class.java, ServerTimestampBehavior.ESTIMATE)
                        .filter { status ->
                            status.uid != uid && PresenceFormatter.isStatusFresh(status, nowMs)
                        }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    emit(emptyList())
                }
        )
    }

    override suspend fun getOrCreateDirectConversation(otherUid: String): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(otherUid) || otherUid == uid) {
            return Result.failure(IllegalArgumentException("Select another user to start a direct chat."))
        }
        val convId = Validators.directConversationId(uid, otherUid)
        val ref = db.collection("conversations").document(convId)
        return try {
            val snap = ref.get().await()
            if (snap.exists()) return Result.success(convId)
            val now = FieldValue.serverTimestamp()
            val members = listOf(uid, otherUid).sorted()
            ref.set(
                mapOf(
                    "type" to "direct",
                    "title" to "",
                    "description" to "",
                    "disappearingSeconds" to 0L,
                    "createdBy" to uid,
                    "memberUids" to members,
                    "adminUids" to listOf(uid),
                    "moderatorUids" to emptyList<String>(),
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPermissionOrExists(e)) {
                val raced = runCatching { ref.get().await() }.getOrNull()
                if (raced?.exists() == true) return Result.success(convId)
            }
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun getOrCreateSavedConversation(): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val convId = Validators.savedConversationId(uid)
        val ref = db.collection("conversations").document(convId)
        return try {
            val snap = ref.get().await()
            if (snap.exists()) return Result.success(convId)
            val now = FieldValue.serverTimestamp()
            ref.set(
                mapOf(
                    "type" to "saved",
                    "title" to "Saved Messages",
                    "description" to "Your private cloud notes and bookmarks",
                    "disappearingSeconds" to 0L,
                    "createdBy" to uid,
                    "memberUids" to listOf(uid),
                    "adminUids" to listOf(uid),
                    "moderatorUids" to emptyList<String>(),
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPermissionOrExists(e)) {
                val raced = runCatching { ref.get().await() }.getOrNull()
                if (raced?.exists() == true) return Result.success(convId)
            }
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun createGroupConversation(
        title: String,
        description: String,
        initialMemberUids: List<String>,
        creatorName: String,
        communityId: String?
    ): Result<String> {
        Validators.validateGroupTitle(title).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val members = (initialMemberUids + uid).filter { Validators.isValidId(it) }.distinct().sorted().take(50)
        val convId = "grp_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val ref = db.collection("conversations").document(convId)
        val trimmedTitle = title.trim()
        val trimmedDesc = description.trim().take(400)
        return try {
            val now = FieldValue.serverTimestamp()
            ref.set(
                cleanMap(
                    "type" to "group",
                    "title" to trimmedTitle,
                    "description" to trimmedDesc,
                    "communityId" to communityId?.takeIf { Validators.isValidId(it) },
                    "disappearingSeconds" to 0L,
                    "createdBy" to uid,
                    "memberUids" to members,
                    "adminUids" to listOf(uid),
                    "moderatorUids" to emptyList<String>(),
                    "lastMessageText" to "$creatorName created \"$trimmedTitle\"",
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to now,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            sendMessage(
                conversationId = convId,
                senderName = creatorName,
                memberUids = members,
                body = "$creatorName created this group.",
                type = "system"
            )
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun sendMessage(
        conversationId: String,
        senderName: String,
        memberUids: List<String>,
        body: String,
        type: String,
        messageId: String,
        replyToId: String?,
        replyToPreview: String?,
        forwarded: Boolean,
        locationLat: Double?,
        locationLng: Double?,
        locationLabel: String?,
        pollQuestion: String?,
        pollOptions: List<String>?,
        localMediaId: String?,
        mediaUrl: String?,
        mediaStoragePath: String?,
        mediaMimeType: String?,
        mediaFileName: String?,
        mediaSizeBytes: Long?,
        mediaDurationSec: Long?,
        expiresAtMs: Long?,
        scheduledForMs: Long?,
        clientCreatedAtMs: Long,
        clientSeq: Long,
        e2eeMediaKeyB64: String?,
        e2eeMediaSha256B64: String?,
        quizCorrectOption: Int?,
        quizExplanation: String?,
        stickerId: String?
    ): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(conversationId) || !Validators.isValidId(messageId)) {
            return Result.failure(IllegalArgumentException("Invalid conversation or message ID."))
        }
        val trimmed = body.trim()
        if (type == "text") {
            Validators.validateMessageBody(trimmed).let {
                if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
            }
        }
        val mediaRequiredTypes = setOf("image", "video", "audio", "document")
        val safeMediaUrl = mediaUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (safeMediaUrl != null && !Validators.isSafeMediaUrl(safeMediaUrl)) {
            return Result.failure(PermanentSendException("Blocked media URL outside the configured storage bucket."))
        }
        if (type in mediaRequiredTypes && safeMediaUrl == null) {
            return Result.failure(PermanentSendException("Media URL is required for $type messages."))
        }
        val safeMediaPath = mediaStoragePath?.trim()?.takeIf { it.isNotEmpty() }?.take(360)
        val safeMediaMime = mediaMimeType?.let { Validators.normalizeMime(it) }?.takeIf { it.isNotEmpty() }?.take(128)
        val safeMediaName = mediaFileName?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
        val safeMediaSize = mediaSizeBytes?.takeIf { it in 1L..Validators.MAX_ENCRYPTED_MEDIA_BYTES }
        val safeMediaDuration = mediaDurationSec?.takeIf { it in 0L..7200L }

        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document(messageId)
        val safeMembers = if (memberUids.isEmpty()) listOf(uid) else memberUids.distinct()
        val safeSenderName = senderName.trim().take(60).ifBlank { "Member" }
        val encrypt = shouldEncryptType(type)
        val hasEncryptedMedia = encrypt && !e2eeMediaKeyB64.isNullOrBlank() && !e2eeMediaSha256B64.isNullOrBlank()

        val preview = if (encrypt) {
            encryptedConversationPreview(type)
        } else {
            when (type) {
                "location" -> "Location: ${locationLabel ?: "Shared pin"}"
                "poll" -> if (quizCorrectOption != null) "Quiz: ${pollQuestion ?: trimmed}" else "Poll: ${pollQuestion ?: trimmed}"
                "sticker" -> "Sticker"
                "image" -> if (trimmed.isNotEmpty()) "Photo: $trimmed" else "Photo"
                "video" -> if (trimmed.isNotEmpty()) "Video: $trimmed" else "Video"
                "audio" -> "Audio: ${safeMediaName ?: "Clip"}"
                "document" -> "Document: ${safeMediaName ?: "File"}"
                "voice_note" -> if (safeMediaUrl != null) "Voice message" else "Voice note (local)"
                "local_attachment" -> "Attachment (local)"
                else -> trimmed
            }.take(300)
        }

        fun buildPayload(targetMembers: List<String>, now: FieldValue, envelope: EncryptedEnvelope?): Map<String, Any> = cleanMap(
            "conversationId" to conversationId,
            "senderId" to uid,
            "senderName" to safeSenderName,
            "type" to type,
            "body" to if (envelope != null) "" else trimmed.take(4000),
            "replyToId" to replyToId?.takeIf { Validators.isValidId(it) },
            "replyToPreview" to if (envelope != null) null else replyToPreview?.take(200),
            "forwarded" to forwarded,
            "edited" to false,
            "deletedForEveryone" to false,
            "pinned" to false,
            "hiddenForUids" to emptyList<String>(),
            "deliveredToUids" to listOf(uid),
            "readByUids" to listOf(uid),
            "reactions" to emptyMap<String, List<String>>(),
            "locationLat" to if (envelope != null) null else locationLat,
            "locationLng" to if (envelope != null) null else locationLng,
            "locationLabel" to if (envelope != null) null else locationLabel?.take(200),
            "pollQuestion" to pollQuestion?.take(300),
            "pollOptions" to pollOptions?.take(10),
            "pollVotes" to if (type == "poll") emptyMap<String, Long>() else null,
            "quizCorrectOption" to if (type == "poll") quizCorrectOption?.takeIf { pollOptions != null && it in pollOptions.indices } else null,
            "quizExplanation" to if (type == "poll") quizExplanation?.trim()?.take(240)?.takeIf { it.isNotEmpty() } else null,
            "stickerId" to if (type == "sticker") stickerId?.trim()?.take(48)?.takeIf { it.isNotEmpty() } else null,
            "localMediaId" to localMediaId?.takeIf { Validators.isValidId(it) },
            "mediaUrl" to safeMediaUrl,
            "mediaStoragePath" to safeMediaPath,
            "mediaMimeType" to if (hasEncryptedMedia) E2eeConstants.ENCRYPTED_MEDIA_MIME else safeMediaMime,
            "mediaFileName" to if (hasEncryptedMedia) E2eeConstants.ENCRYPTED_MEDIA_FILENAME else safeMediaName,
            "mediaSizeBytes" to safeMediaSize,
            "mediaDurationSec" to safeMediaDuration,
            "expiresAtMs" to expiresAtMs,
            "scheduledForMs" to scheduledForMs,
            "memberUids" to targetMembers,
            "e2eeVersion" to (envelope?.version ?: 0),
            "e2eeCiphertext" to envelope?.ciphertextB64,
            "e2eeRecipients" to envelope?.recipients,
            "e2eeSignature" to envelope?.signatureB64,
            "e2eeSenderKeyVersion" to (envelope?.senderKeyVersion ?: 0),
            "e2eeSenderFingerprint" to envelope?.senderFingerprint,
            "clientCreatedAtMs" to clientCreatedAtMs.coerceAtLeast(0L),
            "clientSeq" to clientSeq.coerceAtLeast(0L),
            "createdAt" to now,
            "updatedAt" to now
        )

        suspend fun commitAtomic(targetMembers: List<String>) {
            val envelope = if (encrypt) {
                val crypto = requireNotNull(e2eeManager)
                val clearPayload = DecryptedMessagePayload(
                    body = trimmed.take(4000),
                    replyToPreview = replyToPreview?.take(200),
                    locationLat = locationLat,
                    locationLng = locationLng,
                    locationLabel = locationLabel?.take(200),
                    mediaKeyB64 = e2eeMediaKeyB64,
                    mediaSha256B64 = e2eeMediaSha256B64,
                    mediaMimeType = safeMediaMime,
                    mediaFileName = safeMediaName,
                    mediaSizeBytes = safeMediaSize
                )
                crypto.encryptMessageForMembers(
                    senderUid = uid,
                    conversationId = conversationId,
                    messageId = messageId,
                    messageType = type,
                    memberUids = targetMembers,
                    payload = clearPayload
                ).getOrElse { err ->
                    when (err) {
                        is MissingRecipientKeyException, is PeerKeyChangedException ->
                            throw PermanentSendException(err.message ?: "Recipient encryption key unavailable.", err)
                        else -> throw err
                    }
                }
            } else null

            val now = FieldValue.serverTimestamp()
            val batch = db.batch()
            batch.set(msgRef, buildPayload(targetMembers, now, envelope))
            batch.update(
                convRef,
                mapOf(
                    "lastMessageText" to preview,
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to now,
                    "updatedAt" to now
                )
            )
            withTimeout(SEND_TIMEOUT_MS) {
                batch.commit().await()
            }
        }

        return try {
            commitAtomic(safeMembers)
            Result.success(messageId)
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPermissionOrExists(e)) {
                // 1. Idempotent recovery: if the server already committed this message before ACK returned.
                val existingMsg = runCatching {
                    withTimeout(VERIFY_TIMEOUT_MS) { msgRef.get(Source.SERVER).await() }
                }.getOrNull()
                if (existingMsg != null && existingMsg.exists() && existingMsg.getString("senderId") == uid) {
                    runCatching {
                        val convSnap = withTimeout(VERIFY_TIMEOUT_MS) { convRef.get(Source.SERVER).await() }
                        val msgTs = existingMsg.getTimestamp("createdAt")
                        val convLastTs = convSnap.getTimestamp("lastMessageAt")
                        if (convSnap.exists() && (convLastTs == null || (msgTs != null && compareTimestamps(msgTs, convLastTs) > 0))) {
                            val now = FieldValue.serverTimestamp()
                            convRef.update(
                                mapOf(
                                    "lastMessageText" to preview,
                                    "lastMessageSenderId" to uid,
                                    "lastMessageAt" to now,
                                    "updatedAt" to now
                                )
                            ).await()
                        }
                    }
                    return Result.success(messageId)
                }

                // 2. Refresh group membership in case memberUids changed while queued offline.
                val convResult = runCatching {
                    withTimeout(VERIFY_TIMEOUT_MS) { convRef.get(Source.SERVER).await() }
                }
                val convErr = convResult.exceptionOrNull()
                if (convErr != null) {
                    val convCode = (unwrapFirestoreErrorOrRethrow(convErr) as? FirebaseFirestoreException)?.code
                    if (convCode == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                        convCode == FirebaseFirestoreException.Code.NOT_FOUND
                    ) {
                        return Result.failure(
                            PermanentSendException("You are no longer a member of this conversation.", e)
                        )
                    }
                } else {
                    val convSnap = convResult.getOrNull()
                    if (convSnap == null || !convSnap.exists()) {
                        return Result.failure(
                            PermanentSendException("This conversation is no longer available.", e)
                        )
                    }
                    val freshMembers = (convSnap.get("memberUids") as? List<*>)
                        ?.filterIsInstance<String>()
                        ?.distinct()
                        .orEmpty()
                    if (uid !in freshMembers) {
                        return Result.failure(
                            PermanentSendException("You are no longer a member of this group.", e)
                        )
                    }
                    if (freshMembers.toSet() != safeMembers.toSet()) {
                        return try {
                            commitAtomic(freshMembers)
                            Result.success(messageId)
                        } catch (retryTimeout: TimeoutCancellationException) {
                            Result.failure(retryTimeout)
                        } catch (retryCancel: CancellationException) {
                            throw retryCancel
                        } catch (retryErr: Exception) {
                            handleFirestoreError(retryErr, OperationType.CREATE, msgRef.path)
                            Result.failure(retryErr)
                        }
                    }
                }
            }
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    override suspend fun editMessage(conversationId: String, message: Message, newBody: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (message.senderId != uid) return Result.failure(IllegalAccessException("You can only edit your own messages."))
        if (message.type != "text") return Result.failure(IllegalArgumentException("Only text messages can be edited."))
        val trimmed = newBody.trim()
        Validators.validateMessageBody(trimmed).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(message.id)
        return try {
            val now = FieldValue.serverTimestamp()
            val crypto = e2eeManager
            if (message.isEncrypted && crypto != null) {
                val freshMembers = getConversationFresh(conversationId)?.memberUids
                    ?.ifEmpty { message.memberUids } ?: message.memberUids
                val payload = DecryptedMessagePayload(
                    body = trimmed,
                    replyToPreview = message.replyToPreview
                )
                val env = crypto.encryptMessageForMembers(
                    senderUid = uid,
                    conversationId = conversationId,
                    messageId = message.id,
                    messageType = message.type,
                    memberUids = freshMembers,
                    payload = payload
                ).getOrThrow()
                ref.update(
                    mapOf(
                        "body" to "",
                        "edited" to true,
                        "editedHistory" to FieldValue.delete(),
                        "e2eeCiphertext" to env.ciphertextB64,
                        "e2eeRecipients" to env.recipients,
                        "e2eeSignature" to env.signatureB64,
                        "e2eeSenderKeyVersion" to env.senderKeyVersion,
                        "e2eeSenderFingerprint" to env.senderFingerprint,
                        "editedAt" to now,
                        "updatedAt" to now
                    )
                ).await()
            } else {
                val history = ((message.editedHistory ?: emptyList()) + message.body.take(400)).takeLast(10)
                ref.update(
                    mapOf(
                        "body" to trimmed,
                        "edited" to true,
                        "editedHistory" to history,
                        "editedAt" to now,
                        "updatedAt" to now
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun deleteMessageForEveryone(conversationId: String, messageId: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(messageId)
        return try {
            ref.update(
                mapOf(
                    "body" to "",
                    "deletedForEveryone" to true,
                    "pinned" to false,
                    "reactions" to emptyMap<String, List<String>>(),
                    "editedHistory" to FieldValue.delete(),
                    "replyToPreview" to FieldValue.delete(),
                    "mediaUrl" to FieldValue.delete(),
                    "mediaStoragePath" to FieldValue.delete(),
                    "mediaMimeType" to FieldValue.delete(),
                    "mediaFileName" to FieldValue.delete(),
                    "mediaSizeBytes" to FieldValue.delete(),
                    "mediaDurationSec" to FieldValue.delete(),
                    "locationLat" to FieldValue.delete(),
                    "locationLng" to FieldValue.delete(),
                    "locationLabel" to FieldValue.delete(),
                    "pollQuestion" to FieldValue.delete(),
                    "pollOptions" to FieldValue.delete(),
                    "pollVotes" to FieldValue.delete(),
                    "quizCorrectOption" to FieldValue.delete(),
                    "quizExplanation" to FieldValue.delete(),
                    "stickerId" to FieldValue.delete(),
                    "e2eeCiphertext" to FieldValue.delete(),
                    "e2eeRecipients" to FieldValue.delete(),
                    "e2eeSignature" to FieldValue.delete(),
                    "e2eeSenderFingerprint" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            e2eeManager?.deleteCachedMessage(uid, messageId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun deleteMessageForMe(conversationId: String, message: Message): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(message.id)
        return try {
            ref.update(
                mapOf(
                    "hiddenForUids" to FieldValue.arrayUnion(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            e2eeManager?.deleteCachedMessage(uid, message.id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val cleanEmoji = emoji.trim().take(8)
        if (cleanEmoji.isEmpty() || cleanEmoji !in Validators.ALLOWED_REACTIONS) {
            return Result.failure(IllegalArgumentException("Unsupported reaction emoji."))
        }
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(message.id)
        return try {
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                val raw = snap.get("reactions") as? Map<*, *>
                val updated = LinkedHashMap<String, MutableList<String>>()
                raw?.forEach { (k, v) ->
                    val key = k as? String ?: return@forEach
                    val uids = (v as? List<*>)?.filterIsInstance<String>()?.distinct()?.toMutableList()
                        ?: mutableListOf()
                    if (uids.isNotEmpty()) updated[key] = uids
                }
                val list = updated.getOrPut(cleanEmoji) { mutableListOf() }
                if (uid in list) list.remove(uid) else list.add(uid)
                if (list.isEmpty()) updated.remove(cleanEmoji)
                val finalMap = updated.entries.take(24).associate { it.key to it.value.distinct().take(50) }
                tx.update(
                    ref,
                    mapOf(
                        "reactions" to finalMap,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun togglePinMessage(conversationId: String, message: Message): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(message.id)
        return try {
            ref.update(
                mapOf(
                    "pinned" to !message.pinned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val options = message.pollOptions ?: return Result.failure(IllegalArgumentException("Not a poll."))
        if (optionIndex !in options.indices) return Result.failure(IllegalArgumentException("Invalid option."))
        val ref = db.collection("conversations").document(conversationId)
            .collection("messages").document(message.id)
        return try {
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                val rawVotes = snap.get("pollVotes") as? Map<*, *>
                val updated = LinkedHashMap<String, Long>()
                rawVotes?.forEach { (k, v) ->
                    val voter = k as? String ?: return@forEach
                    val choice = (v as? Number)?.toLong() ?: return@forEach
                    updated[voter] = choice
                }
                updated[uid] = optionIndex.toLong()
                tx.update(
                    ref,
                    mapOf(
                        "pollVotes" to updated,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun fetchUndeliveredIncomingIds(
        conversationId: String,
        uid: String,
        limit: Long
    ): List<String> {
        if (uid.isBlank() || !Validators.isValidId(conversationId)) return emptyList()
        val clamped = limit.coerceIn(10L, 100L)
        val base = db.collection("conversations").document(conversationId)
            .collection("messages")
            .whereArrayContains("memberUids", uid)
        val snap = try {
            base.orderBy(FieldPath.documentId(), Query.Direction.ASCENDING)
                .limitToLast(clamped)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val code = (unwrapFirestoreErrorOrRethrow(e) as? FirebaseFirestoreException)?.code
            if (code == FirebaseFirestoreException.Code.FAILED_PRECONDITION) {
                runCatching { base.get().await() }.getOrNull() ?: return emptyList()
            } else {
                return emptyList()
            }
        }
        return mapMessageSnapshot(snap, uid)
            .takeLast(clamped.toInt())
            .filter { it.senderId != uid && uid !in it.deliveredToUids }
            .map { it.id }
    }

    override suspend fun markMessagesDelivered(
        conversationId: String,
        messageIds: List<String>
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (!Validators.isValidId(conversationId)) return Result.success(Unit)
        val clean = messageIds.filter { Validators.isValidId(it) }.distinct()
        if (clean.isEmpty()) return Result.success(Unit)
        return try {
            val col = db.collection("conversations").document(conversationId).collection("messages")
            val now = FieldValue.serverTimestamp()
            for (chunk in clean.chunked(RECEIPT_BATCH_SIZE)) {
                val batch = db.batch()
                for (id in chunk) {
                    batch.update(
                        col.document(id),
                        mapOf(
                            "deliveredToUids" to FieldValue.arrayUnion(uid),
                            "updatedAt" to now
                        )
                    )
                }
                withTimeout(SEND_TIMEOUT_MS) { batch.commit().await() }
            }
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun markMessagesRead(
        conversationId: String,
        messageIds: List<String>,
        sendReadReceipts: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (!Validators.isValidId(conversationId)) return Result.success(Unit)
        val clean = messageIds.filter { Validators.isValidId(it) }.distinct()
        if (clean.isEmpty()) return Result.success(Unit)
        if (!sendReadReceipts) return markMessagesDelivered(conversationId, clean)
        return try {
            val col = db.collection("conversations").document(conversationId).collection("messages")
            val now = FieldValue.serverTimestamp()
            for (chunk in clean.chunked(RECEIPT_BATCH_SIZE)) {
                val batch = db.batch()
                for (id in chunk) {
                    batch.update(
                        col.document(id),
                        mapOf(
                            "deliveredToUids" to FieldValue.arrayUnion(uid),
                            "readByUids" to FieldValue.arrayUnion(uid),
                            "updatedAt" to now
                        )
                    )
                }
                withTimeout(SEND_TIMEOUT_MS) { batch.commit().await() }
            }
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun setTyping(conversationId: String, displayName: String, memberUids: List<String>, typing: Boolean) {
        setActivity(
            conversationId = conversationId,
            displayName = displayName,
            memberUids = memberUids,
            activity = if (typing) LiveActivity.TYPING.raw else LiveActivity.IDLE.raw
        )
    }

    override suspend fun setActivity(
        conversationId: String,
        displayName: String,
        memberUids: List<String>,
        activity: String,
        deviceId: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        if (!Validators.isValidId(conversationId)) return
        val resolved = LiveActivity.fromRaw(activity)
        val active = resolved != LiveActivity.IDLE
        val ref = db.collection("conversations").document(conversationId).collection("typing").document(uid)
        runCatching {
            ref.set(
                cleanMap(
                    "uid" to uid,
                    "displayName" to displayName.take(60).ifBlank { "Member" },
                    "typing" to active,
                    "activity" to resolved.raw,
                    "deviceId" to deviceId.take(64).takeIf { it.isNotBlank() },
                    "clientUpdatedAtMs" to System.currentTimeMillis(),
                    "memberUids" to memberUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    override suspend fun updateChatPref(
        conversationId: String,
        pinned: Boolean?,
        archived: Boolean?,
        muted: Boolean?,
        clearedBeforeMs: Long?,
        unreadCount: Long?,
        markReadNow: Boolean,
        folder: String?,
        clearFolder: Boolean
    ): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(conversationId)) return Result.failure(IllegalArgumentException("Invalid ID."))
        val ref = db.collection("users").document(uid).collection("chatPrefs").document(conversationId)
        val cleanFolder = folder?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
        return try {
            val snap = ref.get().await()
            val now = FieldValue.serverTimestamp()
            if (snap.exists()) {
                val updates = linkedMapOf<String, Any>("updatedAt" to now)
                if (pinned != null) updates["pinned"] = pinned
                if (archived != null) updates["archived"] = archived
                if (muted != null) updates["muted"] = muted
                if (clearedBeforeMs != null) updates["clearedBeforeMs"] = clearedBeforeMs.coerceAtLeast(0L)
                if (unreadCount != null) updates["unreadCount"] = unreadCount.coerceAtLeast(0L)
                if (markReadNow) updates["lastReadAt"] = now
                if (clearFolder) updates["folder"] = FieldValue.delete()
                else if (cleanFolder != null) updates["folder"] = cleanFolder
                ref.update(updates).await()
            } else {
                ref.set(
                    cleanMap(
                        "conversationId" to conversationId,
                        "pinned" to (pinned ?: false),
                        "archived" to (archived ?: false),
                        "muted" to (muted ?: false),
                        "clearedBeforeMs" to (clearedBeforeMs ?: 0L).coerceAtLeast(0L),
                        "unreadCount" to (unreadCount ?: 0L).coerceAtLeast(0L),
                        "folder" to if (clearFolder) null else cleanFolder,
                        "lastReadAt" to if (markReadNow) now else null,
                        "updatedAt" to now
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun updateGroupDetails(
        conversationId: String,
        title: String,
        description: String,
        announcement: String?,
        disappearingSeconds: Long
    ): Result<Unit> {
        Validators.validateGroupTitle(title).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversationId)
        return try {
            ref.update(
                mapOf(
                    "title" to title.trim(),
                    "description" to description.trim().take(400),
                    "announcement" to (announcement?.trim()?.take(500) ?: ""),
                    "disappearingSeconds" to disappearingSeconds.coerceIn(0L, 2_592_000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun updateDisappearingTimer(conversationId: String, seconds: Long): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversationId)
        return try {
            ref.update(
                mapOf(
                    "disappearingSeconds" to seconds.coerceIn(0L, 2_592_000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun updateGroupMembership(
        conversationId: String,
        memberUids: List<String>,
        adminUids: List<String>,
        moderatorUids: List<String>
    ): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val safeMembers = memberUids.distinct().sorted().take(50)
        val safeAdmins = adminUids.filter { it in safeMembers }.distinct().take(20)
        val safeMods = moderatorUids.filter { it in safeMembers && it !in safeAdmins }.distinct().take(20)
        if (safeAdmins.isEmpty()) {
            return Result.failure(IllegalArgumentException("A group must keep at least one administrator."))
        }
        val ref = db.collection("conversations").document(conversationId)
        return try {
            val prevMembers = runCatching {
                (ref.get().await().get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
            }.getOrDefault(emptyList())
            ref.update(
                mapOf(
                    "memberUids" to safeMembers,
                    "adminUids" to safeAdmins,
                    "moderatorUids" to safeMods,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val removed = prevMembers.toSet() - safeMembers.toSet()
            val added = safeMembers.toSet() - prevMembers.toSet()
            if (removed.isNotEmpty() && added.isEmpty()) {
                // Revoke denormalized access on recent messages for removed members without
                // exposing older pre-join history to newly added members.
                runCatching {
                    val msgCol = ref.collection("messages")
                    val recentSnap = msgCol
                        .whereArrayContains("memberUids", uid)
                        .orderBy(FieldPath.documentId(), Query.Direction.ASCENDING)
                        .limitToLast(500)
                        .get()
                        .await()
                    val toUpdate = recentSnap.documents.filter { doc ->
                        val members = (doc.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
                        members.any { it in removed }
                    }
                    val now = FieldValue.serverTimestamp()
                    for (chunk in toUpdate.chunked(RECEIPT_BATCH_SIZE)) {
                        val batch = db.batch()
                        var count = 0
                        for (doc in chunk) {
                            val existingMembers = (doc.get("memberUids") as? List<*>)
                                ?.filterIsInstance<String>()
                                .orEmpty()
                            val narrowed = existingMembers.filter { it !in removed && it in safeMembers }.distinct()
                            if (narrowed.isNotEmpty() && narrowed.size < existingMembers.size) {
                                batch.update(doc.reference, mapOf("memberUids" to narrowed, "updatedAt" to now))
                                count++
                            }
                        }
                        if (count > 0) batch.commit().await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun leaveGroup(conversation: Conversation): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("conversations").document(conversation.id)
        return try {
            if (conversation.memberUids.size <= 1 && uid in conversation.adminUids) {
                ref.delete().await()
                return Result.success(Unit)
            }
            val newMembers = conversation.memberUids.filter { it != uid }
            val newAdmins = conversation.adminUids.filter { it != uid }
            val newMods = conversation.moderatorUids.filter { it != uid }
            if (newAdmins.isEmpty()) {
                return Result.failure(IllegalStateException("Promote another member to admin before leaving."))
            }
            ref.update(
                mapOf(
                    "memberUids" to newMembers,
                    "adminUids" to newAdmins,
                    "moderatorUids" to newMods,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun createGroupInvite(conversation: Conversation): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val code = Validators.generateInviteCode()
        val inviteRef = db.collection("groupInvites").document(code)
        val convRef = db.collection("conversations").document(conversation.id)
        return try {
            val now = FieldValue.serverTimestamp()
            inviteRef.set(
                mapOf(
                    "conversationId" to conversation.id,
                    "title" to conversation.title.take(100),
                    "createdBy" to uid,
                    "adminUids" to conversation.adminUids,
                    "revoked" to false,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            convRef.update(mapOf("inviteCode" to code, "updatedAt" to now)).await()
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, inviteRef.path)
            Result.failure(e)
        }
    }

    override suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val code = codeRaw.trim().substringAfterLast("/").uppercase()
        if (!Validators.isValidId(code)) return Result.failure(IllegalArgumentException("Invalid invite code."))
        return try {
            val snap = db.collection("groupInvites").document(code).get().await()
            val invite = snap.toObject(GroupInvite::class.java, ServerTimestampBehavior.ESTIMATE)
            if (!snap.exists() || invite == null || invite.revoked) {
                return Result.failure(IllegalArgumentException("Invite code is invalid or expired."))
            }
            val now = FieldValue.serverTimestamp()
            val reqRef = db.collection("conversations").document(invite.conversationId)
                .collection("joinRequests").document(uid)
            reqRef.set(
                mapOf(
                    "uid" to uid,
                    "username" to username.take(24),
                    "displayName" to displayName.take(60),
                    "inviteCode" to code,
                    "adminUids" to invite.adminUids,
                    "status" to "pending",
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(invite.title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "groupInvites/$code")
            Result.failure(e)
        }
    }

    override fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>> = flow {
        if (uid.isBlank() || !Validators.isValidId(conversationId)) { emit(emptyList()); return@flow }
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("joinRequests")
                .whereArrayContains("adminUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(JoinRequest::class.java, ServerTimestampBehavior.ESTIMATE)
                        .filter { it.status == "pending" }
                }
                .catch { error ->
                    unwrapFirestoreErrorOrRethrow(error)
                    emit(emptyList())
                }
        )
    }

    override suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val reqRef = db.collection("conversations").document(conversation.id)
            .collection("joinRequests").document(request.uid)
        return try {
            val now = FieldValue.serverTimestamp()
            reqRef.update(mapOf("status" to if (approve) "approved" else "declined", "updatedAt" to now)).await()
            if (approve && request.uid !in conversation.memberUids) {
                val updated = (conversation.memberUids + request.uid).distinct().sorted().take(50)
                db.collection("conversations").document(conversation.id)
                    .update(mapOf("memberUids" to updated, "updatedAt" to now)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqRef.path)
            Result.failure(e)
        }
    }

    override suspend fun searchMessagesInConversations(
        conversations: List<Conversation>,
        uid: String,
        query: String
    ): List<Pair<Conversation, Message>> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty() || uid.isBlank()) return emptyList()
        val matches = mutableListOf<Pair<Conversation, Message>>()
        for (conv in conversations.take(20)) {
            val snap = runCatching {
                db.collection("conversations").document(conv.id)
                    .collection("messages")
                    .whereArrayContains("memberUids", uid)
                    .limit(100)
                    .get().await()
            }.getOrNull() ?: continue
            val rawMsgs = snap.toObjects(Message::class.java, ServerTimestampBehavior.ESTIMATE)
            val msgs = decryptList(uid, rawMsgs)
            for (m in msgs) {
                if (!m.deletedForEveryone && uid !in m.hiddenForUids &&
                    m.e2eeStatus != "failed" &&
                    (m.body.lowercase().contains(needle) || m.senderName.lowercase().contains(needle))
                ) {
                    matches.add(conv to m)
                }
            }
        }
        return matches.sortedByDescending { it.second.createdAt?.seconds ?: 0L }.take(60)
    }
}
