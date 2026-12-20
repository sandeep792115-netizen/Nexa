package com.example.nexa.feature.conversation

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.NexaStickers
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.Validators
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceConstants
import com.example.nexa.core.presence.TypingThrottle
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.crypto.E2eeDecryptionStatus
import com.example.nexa.core.database.DraftDao
import com.example.nexa.core.database.DraftEntity
import com.example.nexa.core.database.E2eeTrustedPeerEntity
import com.example.nexa.core.database.LocalMediaDao
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.database.MediaUploadDao
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.database.PendingMessageDao
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.database.filterUnconfirmedMediaUploads
import com.example.nexa.core.database.filterUnconfirmedPendingMessages
import com.example.nexa.core.media.RecordedVoiceNote
import com.example.nexa.core.security.PrivacySanitizer
import com.example.nexa.data.ai.AI_TRANSLATION_LANGUAGES
import com.example.nexa.data.ai.NexaAiService
import com.example.nexa.data.ai.friendlyAiErrorMessage
import com.example.nexa.data.ai.normalizeAiAudioMime
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.data.messaging.PendingMessageSyncManager
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.TypingStatus
import com.example.nexa.domain.model.compareTimestamps
import com.google.firebase.Timestamp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

enum class AiChatTask(val label: String, val instruction: String, val showInComposerMenu: Boolean = true) {
    SMART_REPLIES("Smart replies", "Suggest 3 short natural replies."),
    SUMMARIZE("Summarize chat", "Summarize this conversation excerpt in 3–5 concise bullet points."),
    TRANSLATE("Translate…", "Translate the text clearly and naturally. Return only the translation."),
    GRAMMAR("Fix grammar", "Fix spelling and grammar while keeping the exact tone and meaning. Return only the corrected text."),
    REWRITE_FRIENDLY("Friendly tone", "Rewrite this message to sound warm and friendly. Return only the rewritten message."),
    REWRITE_PRO("Professional tone", "Rewrite this message to sound clear and professional. Return only the rewritten message."),
    REWRITE_SHORT("Make concise", "Rewrite this message to be shorter and clearer. Return only the rewritten message."),
    TRANSCRIBE_AUDIO("Transcribe voice note", "Transcribe this voice note accurately.", showInComposerMenu = false);

    fun effectiveLabel(targetLanguage: String?): String =
        if (this == TRANSLATE && !targetLanguage.isNullOrBlank()) "Translate to $targetLanguage" else label

    fun effectiveInstruction(targetLanguage: String?): String =
        if (this == TRANSLATE && !targetLanguage.isNullOrBlank()) {
            "Translate the text into clear, natural $targetLanguage. Return only the translation."
        } else {
            instruction
        }
}

data class AiConsentRequest(
    val task: AiChatTask,
    val previewText: String,
    val targetLanguage: String? = null,
    val includedMessageCount: Int = 0,
    val skippedMediaCount: Int = 0,
    val skippedUndecryptableCount: Int = 0,
    val audioFile: File? = null,
    val audioMimeType: String? = null,
    val audioDurationLabel: String? = null,
    val audioSizeBytes: Long? = null
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ConversationViewModel(
    private val messaging: MessagingGateway,
    private val draftDao: DraftDao,
    private val pendingDao: PendingMessageDao,
    private val localMediaDao: LocalMediaDao,
    private val syncManager: PendingMessageSyncManager,
    private val container: AppContainer?,
    val currentUserId: String,
    val conversationId: String,
    private val currentUserName: String,
    private val mediaUploadDao: MediaUploadDao? = null,
    private val aiService: NexaAiService? = container?.aiRepository,
    private val aiEnabledProvider: (suspend () -> Boolean)? = null
) : ViewModel() {

    constructor(
        container: AppContainer,
        currentUserId: String,
        conversationId: String,
        currentUserName: String,
        syncManager: PendingMessageSyncManager
    ) : this(
        messaging = container.messagingRepository,
        draftDao = container.localDatabase.draftDao(),
        pendingDao = container.localDatabase.pendingMessageDao(),
        localMediaDao = container.localDatabase.localMediaDao(),
        syncManager = syncManager,
        container = container,
        currentUserId = currentUserId,
        conversationId = conversationId,
        currentUserName = currentUserName,
        mediaUploadDao = container.localDatabase.mediaUploadDao(),
        aiService = container.aiRepository,
        aiEnabledProvider = {
            runCatching { container.preferencesRepository.preferencesFlow.first().aiEnabled }.getOrDefault(false)
        }
    )

    private val _pageLimit = MutableStateFlow(100L)
    val pageLimit: StateFlow<Long> = _pageLimit.asStateFlow()

    val conversation: StateFlow<Conversation?> =
        messaging.observeConversation(conversationId, currentUserId)
            .catch { unwrapFirestoreErrorOrRethrow(it); emit(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val chatPref: StateFlow<ChatPref?> =
        messaging.observeChatPrefs(currentUserId)
            .map { it[conversationId] }
            .catch { unwrapFirestoreErrorOrRethrow(it); emit(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val messagesState: StateFlow<UiState<List<Message>>> = _pageLimit
        .flatMapLatest { limit ->
            messaging.observeMessages(conversationId, currentUserId, limit)
        }
        .onEach { list ->
            syncManager.onRemoteMessagesObserved(list)
        }
        .map<List<Message>, UiState<List<Message>>> { UiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreErrorOrRethrow(error)
            emit(UiState.Error(friendlyErrorMessage(root, "Could not load messages.")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val typingUsers: StateFlow<List<TypingStatus>> =
        messaging.observeTyping(conversationId, currentUserId)
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val pendingMessages: StateFlow<List<PendingMessageEntity>> =
        pendingDao.observeForConversation(currentUserId, conversationId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    /**
     * Pending outbox rows excluding any message ID already present in the live remote/optimistic feed,
     * preventing duplicate bubble rendering during the local-write to server-ACK window.
     */
    val visiblePendingMessages: StateFlow<List<PendingMessageEntity>> = combine(
        messagesState,
        pendingMessages
    ) { state, pending ->
        val remote = (state as? UiState.Success)?.data ?: emptyList()
        filterUnconfirmedPendingMessages(remote, pending)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val localMediaMap: StateFlow<Map<String, LocalMediaEntity>> =
        localMediaDao.observeAllForUser(currentUserId)
            .map { list -> list.associateBy { it.mediaId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val mediaUploads: StateFlow<List<MediaUploadEntity>> =
        (mediaUploadDao?.observeForConversation(currentUserId, conversationId) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val visibleMediaUploads: StateFlow<List<MediaUploadEntity>> = combine(
        messagesState,
        mediaUploads
    ) { state, uploads ->
        val remote = (state as? UiState.Success)?.data ?: emptyList()
        filterUnconfirmedMediaUploads(remote, uploads)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _downloadStates = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadStates: StateFlow<Map<String, Float>> = _downloadStates.asStateFlow()

    val trustedPeers: StateFlow<Map<String, E2eeTrustedPeerEntity>> =
        (container?.e2eeManager?.observeTrustedPeers(currentUserId) ?: flowOf(emptyList()))
            .map { list -> list.associateBy { it.peerUid } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    private val _peerVerification = MutableStateFlow<PeerVerificationUiState?>(null)
    val peerVerification: StateFlow<PeerVerificationUiState?> = _peerVerification.asStateFlow()

    val joinRequests: StateFlow<List<JoinRequest>> =
        messaging.observePendingJoinRequests(conversationId, currentUserId)
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _replyTo = MutableStateFlow<Message?>(null)
    val replyTo: StateFlow<Message?> = _replyTo.asStateFlow()

    private val _editingMessage = MutableStateFlow<Message?>(null)
    val editingMessage: StateFlow<Message?> = _editingMessage.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _smartReplies = MutableStateFlow<List<String>>(emptyList())
    val smartReplies: StateFlow<List<String>> = _smartReplies.asStateFlow()

    private val _aiConsent = MutableStateFlow<AiConsentRequest?>(null)
    val aiConsent: StateFlow<AiConsentRequest?> = _aiConsent.asStateFlow()

    private val _aiBusy = MutableStateFlow(false)
    val aiBusy: StateFlow<Boolean> = _aiBusy.asStateFlow()

    private val _aiStreamingText = MutableStateFlow("")
    val aiStreamingText: StateFlow<String> = _aiStreamingText.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private val _aiOutputTitle = MutableStateFlow<String?>(null)
    val aiOutputTitle: StateFlow<String?> = _aiOutputTitle.asStateFlow()

    private val _aiOutputText = MutableStateFlow<String?>(null)
    val aiOutputText: StateFlow<String?> = _aiOutputText.asStateFlow()

    private var lastConsentRequest: AiConsentRequest? = null
    private var activeAiJob: Job? = null
    private var draftJob: Job? = null
    private var typingJob: Job? = null
    private val typingThrottle = TypingThrottle()
    private var isSavingEdit: Boolean = false
    private var lastActivitySent: LiveActivity = LiveActivity.IDLE

    private val receiptMutex = Mutex()
    private val markedDeliveredIds = HashSet<String>()
    private val markedReadIds = HashSet<String>()
    private var lastMarkedPrefAt: Timestamp? = null

    init {
        viewModelScope.launch {
            val draft = draftDao.getDraft(currentUserId, conversationId)
            if (draft != null && draft.body.isNotBlank()) {
                _composerText.value = draft.body
            }
            messaging.updateChatPref(
                conversationId = conversationId,
                unreadCount = 0L,
                markReadNow = true
            )
        }
    }

    fun clearFeedback() { _feedback.value = null }
    fun clearAiOutput() { _aiOutputTitle.value = null; _aiOutputText.value = null }
    fun clearAiError() { _aiError.value = null }
    fun dismissAiConsent() { _aiConsent.value = null }
    fun clearSmartReplies() { _smartReplies.value = emptyList() }
    fun cancelAiTask() {
        activeAiJob?.cancel()
        activeAiJob = null
        _aiBusy.value = false
        _aiStreamingText.value = ""
    }
    fun onAiDisabled() {
        cancelAiTask()
        _aiConsent.value = null
        _smartReplies.value = emptyList()
        _aiError.value = null
        _aiOutputTitle.value = null
        _aiOutputText.value = null
        lastConsentRequest = null
    }
    fun loadMore() { _pageLimit.value = (_pageLimit.value + 100L).coerceAtMost(500L) }
    fun dismissPeerVerification() { _peerVerification.value = null }

    fun openPeerVerification(peerUid: String) {
        val c = container ?: return
        _peerVerification.value = PeerVerificationUiState(peerUid = peerUid, loading = true)
        viewModelScope.launch {
            c.e2eeManager.getPeerVerificationInfo(currentUserId, peerUid)
                .onSuccess { info ->
                    _peerVerification.value = PeerVerificationUiState(peerUid = peerUid, loading = false, info = info)
                }
                .onFailure { err ->
                    _peerVerification.value = PeerVerificationUiState(
                        peerUid = peerUid,
                        loading = false,
                        error = friendlyErrorMessage(err, "Could not load contact's encryption key.")
                    )
                }
        }
    }

    fun updatePeerTrust(peerUid: String, verified: Boolean, acknowledgeChange: Boolean) {
        val c = container ?: return
        _peerVerification.update { it?.copy(updating = true) }
        viewModelScope.launch {
            c.e2eeManager.updatePeerTrust(currentUserId, peerUid, verified, acknowledgeChange)
                .onSuccess {
                    _feedback.value = if (verified) "Safety number marked as verified." else "Contact key updated."
                    openPeerVerification(peerUid)
                }
                .onFailure { err ->
                    _peerVerification.update { it?.copy(updating = false) }
                    _feedback.value = friendlyErrorMessage(err, "Could not update verification status.")
                }
        }
    }

    fun setReplyTo(message: Message?) {
        _editingMessage.value = null
        _replyTo.value = message
    }

    fun startEditing(message: Message) {
        _replyTo.value = null
        _editingMessage.value = message
        _composerText.value = message.body
    }

    fun cancelEditing() {
        _editingMessage.value = null
        _composerText.value = ""
    }

    fun onComposerChanged(text: String, sendTypingEnabled: Boolean) {
        _composerText.value = text.take(4000)
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            delay(350L)
            if (_editingMessage.value == null) {
                if (text.isBlank()) {
                    draftDao.deleteDraft(currentUserId, conversationId)
                } else {
                    draftDao.upsertDraft(
                        DraftEntity(conversationId, currentUserId, text.take(4000), System.currentTimeMillis())
                    )
                }
            }
        }
        val members = conversation.value?.memberUids.orEmpty()
        if (sendTypingEnabled && members.size > 1) {
            val nextActivity = if (text.isNotBlank()) LiveActivity.TYPING else LiveActivity.IDLE
            if (typingThrottle.shouldSend(conversationId, nextActivity)) {
                lastActivitySent = nextActivity
                typingJob?.cancel()
                typingJob = viewModelScope.launch {
                    messaging.setActivity(conversationId, currentUserName, members, nextActivity.raw)
                    if (nextActivity == LiveActivity.TYPING) {
                        delay(PresenceConstants.TYPING_AUTO_CLEAR_MS)
                        if (typingThrottle.shouldSend(conversationId, LiveActivity.IDLE)) {
                            lastActivitySent = LiveActivity.IDLE
                            messaging.setActivity(conversationId, currentUserName, members, LiveActivity.IDLE.raw)
                        }
                    }
                }
            }
        }
    }

    fun broadcastActivity(activity: LiveActivity, sendTypingEnabled: Boolean = true) {
        val members = conversation.value?.memberUids.orEmpty()
        if (members.size <= 1) return
        if (activity != LiveActivity.IDLE && !sendTypingEnabled) return
        if (!typingThrottle.shouldSend(conversationId, activity) && activity != LiveActivity.IDLE) return
        if (activity == LiveActivity.IDLE && lastActivitySent == LiveActivity.IDLE) return
        lastActivitySent = activity
        typingJob?.cancel()
        typingJob = viewModelScope.launch {
            messaging.setActivity(conversationId, currentUserName, members, activity.raw)
            if (activity != LiveActivity.IDLE) {
                delay(PresenceConstants.TYPING_STALE_TTL_MS - 1000L)
                if (lastActivitySent == activity) {
                    lastActivitySent = LiveActivity.IDLE
                    typingThrottle.shouldSend(conversationId, LiveActivity.IDLE)
                    messaging.setActivity(conversationId, currentUserName, members, LiveActivity.IDLE.raw)
                }
            }
        }
    }

    override fun onCleared() {
        val members = conversation.value?.memberUids.orEmpty()
        if (members.size > 1 && lastActivitySent != LiveActivity.IDLE) {
            val repo = messaging
            val name = currentUserName
            val convId = conversationId
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { repo.setActivity(convId, name, members, LiveActivity.IDLE.raw) }
            }
        }
        super.onCleared()
    }

    fun acknowledgeDelivered(messages: List<Message>) {
        viewModelScope.launch {
            val toDeliver = receiptMutex.withLock {
                messages
                    .asSequence()
                    .filter {
                        it.senderId != currentUserId &&
                            currentUserId !in it.deliveredToUids &&
                            it.id !in markedDeliveredIds
                    }
                    .map { it.id }
                    .toList()
                    .takeLast(50)
                    .also { markedDeliveredIds.addAll(it) }
            }
            if (toDeliver.isEmpty()) return@launch
            val result = messaging.markMessagesDelivered(conversationId, toDeliver)
            if (result.isFailure) {
                receiptMutex.withLock { markedDeliveredIds.removeAll(toDeliver.toSet()) }
            }
        }
    }

    fun acknowledgeRead(messages: List<Message>, sendReadReceipts: Boolean) {
        viewModelScope.launch {
            val incoming = messages.filter { it.senderId != currentUserId }
            if (incoming.isEmpty()) return@launch

            if (sendReadReceipts) {
                val (toRead, newlyDelivered) = receiptMutex.withLock {
                    val candidates = incoming
                        .filter { currentUserId !in it.readByUids && it.id !in markedReadIds }
                        .takeLast(50)
                    val readIds = candidates.map { it.id }
                    val delivIds = candidates
                        .filter { currentUserId !in it.deliveredToUids && it.id !in markedDeliveredIds }
                        .map { it.id }
                    markedReadIds.addAll(readIds)
                    markedDeliveredIds.addAll(delivIds)
                    readIds to delivIds
                }
                if (toRead.isNotEmpty()) {
                    val res = messaging.markMessagesRead(conversationId, toRead, sendReadReceipts = true)
                    if (res.isFailure) {
                        receiptMutex.withLock {
                            markedReadIds.removeAll(toRead.toSet())
                            markedDeliveredIds.removeAll(newlyDelivered.toSet())
                        }
                    }
                }
            } else {
                // Still send delivery receipts when read receipts are turned off.
                val toDeliver = receiptMutex.withLock {
                    incoming
                        .filter { currentUserId !in it.deliveredToUids && it.id !in markedDeliveredIds }
                        .takeLast(50)
                        .map { it.id }
                        .also { markedDeliveredIds.addAll(it) }
                }
                if (toDeliver.isNotEmpty()) {
                    val res = messaging.markMessagesDelivered(conversationId, toDeliver)
                    if (res.isFailure) {
                        receiptMutex.withLock { markedDeliveredIds.removeAll(toDeliver.toSet()) }
                    }
                }
            }

            // Update owner-only unread watermark only when there is actually a newer incoming message.
            val latestIncomingTs = incoming.lastOrNull { it.createdAt != null }?.createdAt
            val pref = chatPref.value
            val currentWatermark = listOfNotNull(pref?.lastReadAt, lastMarkedPrefAt)
                .maxWithOrNull { a, b -> compareTimestamps(a, b) }
            val hasUnreadCount = (pref?.unreadCount ?: 0L) > 0L
            val hasNewerIncoming = latestIncomingTs != null && compareTimestamps(latestIncomingTs, currentWatermark) > 0
            if (hasUnreadCount || hasNewerIncoming) {
                val res = messaging.updateChatPref(
                    conversationId = conversationId,
                    unreadCount = 0L,
                    markReadNow = true
                )
                if (res.isSuccess && latestIncomingTs != null) {
                    lastMarkedPrefAt = latestIncomingTs
                }
            }
        }
    }

    fun sendCurrentText(scheduledDelayMs: Long? = null) {
        val text = _composerText.value.trim()
        if (text.isEmpty()) return
        val editing = _editingMessage.value
        if (editing != null) {
            if (isSavingEdit) return
            isSavingEdit = true
            viewModelScope.launch {
                try {
                    messaging.editMessage(conversationId, editing, text)
                        .onSuccess {
                            _editingMessage.value = null
                            _composerText.value = ""
                        }
                        .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not edit message.") }
                } finally {
                    isSavingEdit = false
                }
            }
            return
        }
        val reply = _replyTo.value
        val conv = conversation.value
        val memberUids = conv?.memberUids.orEmpty()
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }
        val scheduledFor = scheduledDelayMs?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it }
        val replyPreview = reply?.let { "${it.senderName}: ${it.body}".take(200) }

        draftJob?.cancel()
        typingJob?.cancel()
        _composerText.value = ""
        _replyTo.value = null
        _smartReplies.value = emptyList()

        viewModelScope.launch {
            draftDao.deleteDraft(currentUserId, conversationId)
            if (memberUids.size > 1) {
                lastActivitySent = LiveActivity.SENDING_MESSAGE
                typingThrottle.shouldSend(conversationId, LiveActivity.SENDING_MESSAGE)
                messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.SENDING_MESSAGE.raw)
            }
            syncManager.enqueueAndSend(
                conversationId = conversationId,
                memberUids = memberUids,
                body = text,
                replyToId = reply?.id,
                replyToPreview = replyPreview,
                expiresAtMs = expiresAt,
                scheduledForMs = scheduledFor
            )
            if (memberUids.size > 1) {
                lastActivitySent = LiveActivity.IDLE
                typingThrottle.shouldSend(conversationId, LiveActivity.IDLE)
                messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.IDLE.raw)
            }
        }
    }

    fun retryPending(entity: PendingMessageEntity) {
        viewModelScope.launch {
            syncManager.retryMessage(entity.messageId)
        }
    }

    fun discardPending(messageId: String) {
        viewModelScope.launch { pendingDao.deleteByIdForUser(currentUserId, messageId) }
    }

    fun retryAllPendingIfOnline() {
        syncManager.requestFlush()
        val c = container ?: return
        viewModelScope.launch {
            c.mediaUploadManager.requeuePendingForUser(currentUserId)
        }
    }

    fun sendPickedMedia(uri: Uri) {
        val c = container ?: return
        val conv = conversation.value
        val memberUids = conv?.memberUids?.ifEmpty { listOf(currentUserId) } ?: listOf(currentUserId)
        val caption = if (_editingMessage.value == null) _composerText.value.trim() else ""
        val reply = _replyTo.value
        val replyPreview = reply?.let { formatReplyPreview(it) }
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }

        val mimeHint = container?.applicationContext?.contentResolver?.getType(uri).orEmpty().lowercase()
        val activityKind = when {
            mimeHint.startsWith("image/") -> LiveActivity.UPLOADING_PHOTO
            mimeHint.startsWith("video/") -> LiveActivity.SENDING_VIDEO
            else -> LiveActivity.UPLOADING_DOCUMENT
        }
        viewModelScope.launch {
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, activityKind.raw) }
            }
            c.mediaUploadManager.enqueueUri(
                ownerUid = currentUserId,
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = memberUids,
                uri = uri,
                caption = caption,
                replyToId = reply?.id,
                replyToPreview = replyPreview,
                expiresAtMs = expiresAt
            ).onSuccess {
                if (caption.isNotEmpty() && _editingMessage.value == null) {
                    _composerText.value = ""
                    draftDao.deleteDraft(currentUserId, conversationId)
                }
                if (reply != null) _replyTo.value = null
            }.onFailure { err ->
                _feedback.value = friendlyErrorMessage(err, "Could not prepare attachment.")
            }
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.IDLE.raw) }
            }
        }
    }

    fun sendCameraPhoto(file: File) {
        val c = container ?: return
        val conv = conversation.value
        val memberUids = conv?.memberUids?.ifEmpty { listOf(currentUserId) } ?: listOf(currentUserId)
        val caption = if (_editingMessage.value == null) _composerText.value.trim() else ""
        val reply = _replyTo.value
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }

        viewModelScope.launch {
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.UPLOADING_PHOTO.raw) }
            }
            c.mediaUploadManager.enqueueLocalFile(
                ownerUid = currentUserId,
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = memberUids,
                sourceFile = file,
                mimeType = "image/jpeg",
                displayName = file.name,
                deleteSource = true,
                caption = caption,
                replyToId = reply?.id,
                replyToPreview = reply?.let { formatReplyPreview(it) },
                expiresAtMs = expiresAt
            ).onSuccess {
                if (caption.isNotEmpty() && _editingMessage.value == null) {
                    _composerText.value = ""
                    draftDao.deleteDraft(currentUserId, conversationId)
                }
                if (reply != null) _replyTo.value = null
            }.onFailure { err ->
                _feedback.value = friendlyErrorMessage(err, "Could not prepare photo.")
            }
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.IDLE.raw) }
            }
        }
    }

    fun sendVideoMessage(file: File, durationSec: Long = 0L) {
        val c = container ?: return
        val conv = conversation.value
        val memberUids = conv?.memberUids?.ifEmpty { listOf(currentUserId) } ?: listOf(currentUserId)
        val caption = if (_editingMessage.value == null) _composerText.value.trim() else ""
        val reply = _replyTo.value
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }

        viewModelScope.launch {
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.SENDING_VIDEO.raw) }
            }
            c.mediaUploadManager.enqueueLocalFile(
                ownerUid = currentUserId,
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = memberUids,
                sourceFile = file,
                mimeType = "video/mp4",
                displayName = file.name,
                durationSecOverride = durationSec.takeIf { it > 0L },
                deleteSource = true,
                caption = caption,
                replyToId = reply?.id,
                replyToPreview = reply?.let { formatReplyPreview(it) },
                expiresAtMs = expiresAt
            ).onSuccess {
                if (caption.isNotEmpty() && _editingMessage.value == null) {
                    _composerText.value = ""
                    draftDao.deleteDraft(currentUserId, conversationId)
                }
                if (reply != null) _replyTo.value = null
            }.onFailure { err ->
                _feedback.value = friendlyErrorMessage(err, "Could not prepare video message.")
            }
            if (memberUids.size > 1) {
                runCatching { messaging.setActivity(conversationId, currentUserName, memberUids, LiveActivity.IDLE.raw) }
            }
        }
    }

    fun sendSticker(stickerId: String) {
        val conv = conversation.value ?: return
        val sticker = NexaStickers.findById(stickerId) ?: return
        val reply = _replyTo.value
        val expiresAt = conv.disappearingSeconds.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }
        _replyTo.value = null
        viewModelScope.launch {
            messaging.sendMessage(
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = conv.memberUids,
                body = "${sticker.emoji} ${sticker.label}",
                type = "sticker",
                replyToId = reply?.id,
                replyToPreview = reply?.let { formatReplyPreview(it) },
                expiresAtMs = expiresAt,
                stickerId = sticker.id
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Could not send sticker.") }
        }
    }

    fun sendVoiceRecording(recorded: RecordedVoiceNote) {
        val c = container ?: return
        val conv = conversation.value
        val memberUids = conv?.memberUids?.ifEmpty { listOf(currentUserId) } ?: listOf(currentUserId)
        val reply = _replyTo.value
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { System.currentTimeMillis() + it * 1000L }

        viewModelScope.launch {
            c.mediaUploadManager.enqueueLocalFile(
                ownerUid = currentUserId,
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = memberUids,
                sourceFile = recorded.file,
                mimeType = "audio/mp4",
                displayName = recorded.fileName,
                durationSecOverride = recorded.durationSeconds,
                isVoiceNote = true,
                deleteSource = true,
                replyToId = reply?.id,
                replyToPreview = reply?.let { formatReplyPreview(it) },
                expiresAtMs = expiresAt
            ).onSuccess {
                if (reply != null) _replyTo.value = null
            }.onFailure { err ->
                _feedback.value = friendlyErrorMessage(err, "Could not prepare voice message.")
            }
        }
    }

    fun retryMediaUpload(uploadId: String) {
        val c = container ?: return
        viewModelScope.launch {
            c.mediaUploadManager.retryUpload(uploadId, ownerUid = currentUserId)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not retry upload.") }
        }
    }

    fun cancelMediaUpload(uploadId: String) {
        val c = container ?: return
        viewModelScope.launch {
            c.mediaUploadManager.cancelAndDiscard(uploadId, ownerUid = currentUserId)
        }
    }

    fun cachedMediaFile(message: Message): File? =
        container?.mediaDownloader?.cachedFileIfPresent(message.id, message.mediaMimeType)

    fun downloadMediaForMessage(message: Message, onReady: ((File) -> Unit)? = null) {
        val c = container ?: return
        if (message.e2eeStatus == E2eeDecryptionStatus.FAILED) {
            _feedback.value = "Cannot decrypt this attachment because the message key could not be unwrapped."
            return
        }
        val existing = c.mediaDownloader.cachedFileIfPresent(message.id, message.mediaMimeType)
        if (existing != null) {
            onReady?.invoke(existing)
            return
        }
        val url = message.mediaUrl?.takeIf { Validators.isSafeMediaUrl(it) } ?: run {
            _feedback.value = "Media link is unavailable."
            return
        }
        if (message.id in _downloadStates.value) return
        viewModelScope.launch {
            _downloadStates.update { it + (message.id to 0f) }
            val result = if (message.e2eeMediaEncrypted) {
                val keyB64 = message.e2eeMediaKeyB64
                val shaB64 = message.e2eeMediaSha256B64
                if (keyB64.isNullOrBlank() || shaB64.isNullOrBlank()) {
                    Result.failure(IllegalStateException("Missing media decryption key."))
                } else {
                    c.mediaDownloader.downloadAndDecrypt(
                        url = url,
                        conversationId = message.conversationId.ifBlank { conversationId },
                        messageId = message.id,
                        originalMimeType = message.mediaMimeType,
                        mediaKeyB64 = keyB64,
                        expectedSha256B64 = shaB64
                    ) { prog ->
                        _downloadStates.update { it + (message.id to prog.fraction) }
                    }
                }
            } else {
                c.mediaDownloader.download(
                    url = url,
                    cacheKey = message.id,
                    mimeType = message.mediaMimeType
                ) { prog ->
                    _downloadStates.update { it + (message.id to prog.fraction) }
                }
            }
            _downloadStates.update { it - message.id }
            result.onSuccess { file -> onReady?.invoke(file) }
                .onFailure { err ->
                    _feedback.value = friendlyErrorMessage(err, if (message.e2eeMediaEncrypted) "Could not download or decrypt media." else "Could not download file.")
                }
        }
    }

    fun downloadAndOpenDocument(context: Context, message: Message) {
        val c = container ?: return
        downloadMediaForMessage(message) { file ->
            c.mediaDownloader.openWithExternalViewer(context, file, message.mediaMimeType)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not open file.") }
        }
    }

    fun requestRemoteAudioTranscription(message: Message) {
        val durationLabel = DateFormatters.formatDuration(message.mediaDurationSec ?: 0L)
        downloadMediaForMessage(message) { file ->
            requestAudioTranscription(file, durationLabel, message.mediaMimeType)
        }
    }

    private fun formatReplyPreview(msg: Message): String {
        val label = msg.body.takeIf { it.isNotBlank() } ?: when (msg.type) {
            "image" -> "Photo"
            "video" -> "Video"
            "voice_note" -> "Voice message"
            "audio" -> msg.mediaFileName ?: "Audio"
            "document" -> msg.mediaFileName ?: "Document"
            "location" -> msg.locationLabel ?: "Location"
            "poll" -> msg.pollQuestion ?: "Poll"
            "sticker" -> NexaStickers.findById(msg.stickerId)?.let { "${it.emoji} ${it.label}" } ?: "Sticker"
            else -> "Message"
        }
        return "${msg.senderName}: $label".take(200)
    }

    fun sendLocation(lat: Double, lng: Double, label: String) {
        val conv = conversation.value ?: return
        viewModelScope.launch {
            messaging.sendMessage(
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = conv.memberUids,
                body = label.ifBlank { "Shared location" },
                type = "location",
                locationLat = lat,
                locationLng = lng,
                locationLabel = label.ifBlank { String.format(java.util.Locale.US, "%.4f, %.4f", lat, lng) }
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Could not share location.") }
        }
    }

    fun sendPoll(
        question: String,
        options: List<String>,
        quizCorrectOption: Int? = null,
        quizExplanation: String? = null
    ) {
        val conv = conversation.value ?: return
        val cleanQ = question.trim()
        val cleanOpts = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(10)
        if (cleanQ.isEmpty() || cleanOpts.size < 2) {
            _feedback.value = "Provide a question and at least two options."
            return
        }
        val validCorrect = quizCorrectOption?.takeIf { it in cleanOpts.indices }
        val cleanExplanation = quizExplanation?.trim()?.take(300)?.takeIf { it.isNotEmpty() && validCorrect != null }
        viewModelScope.launch {
            messaging.sendMessage(
                conversationId = conversationId,
                senderName = currentUserName,
                memberUids = conv.memberUids,
                body = cleanQ,
                type = "poll",
                pollQuestion = cleanQ,
                pollOptions = cleanOpts,
                quizCorrectOption = validCorrect,
                quizExplanation = cleanExplanation
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Could not create poll.") }
        }
    }

    fun saveAndAttachLocalMedia(entity: LocalMediaEntity, postInSavedChat: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            localMediaDao.upsert(entity)
            if (postInSavedChat) {
                val conv = conversation.value
                if (conv != null && conv.type == "saved") {
                    messaging.sendMessage(
                        conversationId = conversationId,
                        senderName = currentUserName,
                        memberUids = conv.memberUids,
                        body = entity.fileName,
                        type = if (entity.kind == "voice") "voice_note" else "local_attachment",
                        localMediaId = entity.mediaId
                    )
                }
            }
            onSaved()
        }
    }

    fun toggleReaction(message: Message, emoji: String) {
        viewModelScope.launch {
            messaging.toggleReaction(conversationId, message, emoji)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update reaction.") }
        }
    }

    fun deleteForMe(message: Message) {
        viewModelScope.launch {
            messaging.deleteMessageForMe(conversationId, message)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not hide message.") }
        }
    }

    fun deleteForEveryone(message: Message) {
        viewModelScope.launch {
            messaging.deleteMessageForEveryone(conversationId, message.id)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not delete message.") }
        }
    }

    fun togglePin(message: Message) {
        viewModelScope.launch {
            messaging.togglePinMessage(conversationId, message)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update pin.") }
        }
    }

    fun bookmark(message: Message) {
        val c = container ?: return
        val storedBody = if (message.isEncrypted) "Encrypted message — tap to open chat" else message.body
        viewModelScope.launch {
            c.userRepository.addBookmark(conversationId, message.id, message.senderName, storedBody)
                .onSuccess { _feedback.value = "Saved to bookmarks." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not bookmark.") }
        }
    }

    fun votePoll(message: Message, optionIndex: Int) {
        viewModelScope.launch {
            messaging.votePoll(conversationId, message, optionIndex)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not vote.") }
        }
    }

    fun forwardMessage(message: Message, targetConversation: Conversation) {
        if (message.e2eeStatus == E2eeDecryptionStatus.FAILED) {
            _feedback.value = "Cannot forward a message that could not be decrypted."
            return
        }
        val hasSafeMedia = !message.mediaUrl.isNullOrBlank() && Validators.isSafeMediaUrl(message.mediaUrl)
        val mediaTypes = setOf("image", "video", "audio", "document", "voice_note")
        val forwardAsMedia = hasSafeMedia && message.type in mediaTypes
        if (forwardAsMedia && message.e2eeMediaEncrypted) {
            _feedback.value = "Encrypted media cannot be forwarded directly. Save and resend it in the new chat so it receives a fresh encryption key."
            return
        }
        viewModelScope.launch {
            messaging.sendMessage(
                conversationId = targetConversation.id,
                senderName = currentUserName,
                memberUids = targetConversation.memberUids,
                body = message.body,
                type = if (forwardAsMedia) message.type else "text",
                forwarded = true,
                mediaUrl = if (forwardAsMedia) message.mediaUrl else null,
                mediaStoragePath = if (forwardAsMedia) message.mediaStoragePath else null,
                mediaMimeType = if (forwardAsMedia) message.mediaMimeType else null,
                mediaFileName = if (forwardAsMedia) message.mediaFileName else null,
                mediaSizeBytes = if (forwardAsMedia) message.mediaSizeBytes else null,
                mediaDurationSec = if (forwardAsMedia) message.mediaDurationSec else null
            ).onSuccess { _feedback.value = "Message forwarded." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Forward failed.") }
        }
    }

    fun setDisappearingTimer(seconds: Long) {
        viewModelScope.launch {
            messaging.updateDisappearingTimer(conversationId, seconds)
                .onSuccess { _feedback.value = if (seconds == 0L) "Disappearing messages turned off." else "Disappearing timer updated." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update timer.") }
        }
    }

    fun toggleMute() {
        viewModelScope.launch {
            val next = chatPref.value?.muted != true
            messaging.updateChatPref(conversationId, muted = next)
                .onSuccess { _feedback.value = if (next) "Notifications muted." else "Notifications unmuted." }
        }
    }

    fun toggleChatPin() {
        viewModelScope.launch {
            val next = chatPref.value?.pinned != true
            messaging.updateChatPref(conversationId, pinned = next)
                .onSuccess { _feedback.value = if (next) "Conversation pinned." else "Conversation unpinned." }
        }
    }

    fun clearHistoryForMe() {
        viewModelScope.launch {
            messaging.updateChatPref(conversationId, clearedBeforeMs = System.currentTimeMillis())
                .onSuccess { _feedback.value = "Chat history cleared for you." }
        }
    }

    private suspend fun isAiCurrentlyEnabled(): Boolean {
        val provider = aiEnabledProvider
        if (provider != null) return runCatching { provider() }.getOrDefault(false)
        val c = container ?: return aiService != null
        return runCatching { c.preferencesRepository.preferencesFlow.first().aiEnabled }.getOrDefault(false)
    }

    fun requestAiTask(
        task: AiChatTask,
        targetText: String? = null,
        targetLanguage: String? = null,
        aiEnabledHint: Boolean = true
    ) {
        if (!aiEnabledHint) {
            onAiDisabled()
            _feedback.value = "AI Assistant is turned off in Settings."
            return
        }
        val resolvedLang = if (task == AiChatTask.TRANSLATE) {
            targetLanguage?.takeIf { it in AI_TRANSLATION_LANGUAGES } ?: "English"
        } else null

        _aiError.value = null
        when (task) {
            AiChatTask.SUMMARIZE, AiChatTask.SMART_REPLIES -> {
                val windowSize = if (task == AiChatTask.SUMMARIZE) 25 else 6
                val allVisible = ((messagesState.value as? UiState.Success)?.data ?: emptyList())
                    .filter { !it.deletedForEveryone }
                val window = allVisible.takeLast(windowSize)
                val skippedUndecryptable = window.count { it.e2eeStatus == E2eeDecryptionStatus.FAILED }
                val skippedMedia = window.count { it.type != "text" && it.e2eeStatus != E2eeDecryptionStatus.FAILED }
                val usable = window.filter {
                    it.type == "text" && it.body.isNotBlank() && it.e2eeStatus != E2eeDecryptionStatus.FAILED
                }
                if (usable.isEmpty()) {
                    _feedback.value = if (skippedUndecryptable > 0) {
                        "No decrypted text messages available to analyze."
                    } else {
                        "No text messages available to analyze."
                    }
                    return
                }
                val preview = PrivacySanitizer.anonymizeTranscript(usable.map { it.senderId to it.body })
                _aiConsent.value = AiConsentRequest(
                    task = task,
                    previewText = preview,
                    includedMessageCount = usable.size,
                    skippedMediaCount = skippedMedia,
                    skippedUndecryptableCount = skippedUndecryptable
                )
            }
            AiChatTask.TRANSCRIBE_AUDIO -> {
                _feedback.value = "Select a voice note or audio file to transcribe."
            }
            else -> {
                val source = targetText ?: _composerText.value
                if (source.isBlank()) {
                    _feedback.value = "Enter or select a message first."
                    return
                }
                val preview = PrivacySanitizer.redactSensitiveText(source.trim())
                _aiConsent.value = AiConsentRequest(
                    task = task,
                    previewText = preview,
                    targetLanguage = resolvedLang,
                    includedMessageCount = 1
                )
            }
        }
    }

    fun requestAudioTranscription(
        audioFile: File,
        durationLabel: String,
        mimeType: String? = null,
        aiEnabledHint: Boolean = true
    ) {
        if (!aiEnabledHint) {
            onAiDisabled()
            _feedback.value = "AI Assistant is turned off in Settings."
            return
        }
        val normalizedMime = normalizeAiAudioMime(mimeType, audioFile.name) ?: "audio/mp4"
        val sizeBytes = runCatching { audioFile.length() }.getOrDefault(0L)
        _aiError.value = null
        val preview = buildString {
            append("Audio clip: ${audioFile.name}\n")
            append("Format: $normalizedMime · Duration: $durationLabel")
            if (sizeBytes > 0L) append(" · Size: ${DateFormatters.formatFileSize(sizeBytes)}")
            append("\n\nThis audio file will be sent directly to Gemini on Google servers via Firebase AI Logic for transcription. It is not stored in Firestore.")
        }
        _aiConsent.value = AiConsentRequest(
            task = AiChatTask.TRANSCRIBE_AUDIO,
            previewText = preview,
            audioFile = audioFile,
            audioMimeType = normalizedMime,
            audioDurationLabel = durationLabel,
            audioSizeBytes = sizeBytes
        )
    }

    fun retryLastAiConsent() {
        val last = lastConsentRequest ?: return
        _aiError.value = null
        _aiConsent.value = last
    }

    fun approveAiConsent() {
        val service = aiService ?: return
        val req = _aiConsent.value ?: return
        _aiConsent.value = null
        _aiError.value = null

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch {
            if (!isAiCurrentlyEnabled()) {
                onAiDisabled()
                _feedback.value = "AI Assistant is turned off in Settings."
                return@launch
            }
            lastConsentRequest = req
            _aiBusy.value = true
            _aiStreamingText.value = ""

            if (req.audioFile != null) {
                val res = service.transcribeVoiceNote(
                    audioFile = req.audioFile,
                    mimeType = req.audioMimeType ?: "audio/mp4",
                    onChunk = { partial -> _aiStreamingText.value = partial }
                )
                _aiBusy.value = false
                _aiStreamingText.value = ""
                res.onSuccess { transcript ->
                    _aiOutputTitle.value = "Voice transcript"
                    _aiOutputText.value = transcript
                }.onFailure { err ->
                    _aiError.value = friendlyAiErrorMessage(err, "Transcription failed. Messaging is unaffected.")
                }
                return@launch
            }
            when (req.task) {
                AiChatTask.SMART_REPLIES -> {
                    val res = service.generateSmartReplies(req.previewText)
                    _aiBusy.value = false
                    _aiStreamingText.value = ""
                    res.onSuccess { _smartReplies.value = it }
                        .onFailure { err ->
                            _aiError.value = friendlyAiErrorMessage(err, "Smart replies failed. Messaging is unaffected.")
                        }
                }
                else -> {
                    val prompt = "${req.task.effectiveInstruction(req.targetLanguage)}\n\n---\n${req.previewText}\n---"
                    val res = service.streamTextTask(prompt) { partial ->
                        _aiStreamingText.value = partial
                    }
                    _aiBusy.value = false
                    _aiStreamingText.value = ""
                    res.onSuccess { out ->
                        _aiOutputTitle.value = req.task.effectiveLabel(req.targetLanguage)
                        _aiOutputText.value = out
                    }.onFailure { err ->
                        _aiError.value = friendlyAiErrorMessage(err, "AI request failed. Messaging is unaffected.")
                    }
                }
            }
        }
    }

    fun insertAiOutputIntoComposer() {
        val text = _aiOutputText.value ?: return
        _composerText.value = text.take(4000)
        clearAiOutput()
    }

    fun updateGroupDetails(title: String, desc: String, announcement: String, disappearingSec: Long) {
        viewModelScope.launch {
            messaging.updateGroupDetails(conversationId, title, desc, announcement, disappearingSec)
                .onSuccess { _feedback.value = "Group updated." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update group.") }
        }
    }

    fun addMemberByUsername(rawUsername: String, onCacheUser: (PublicUser) -> Unit) {
        val c = container ?: return
        val conv = conversation.value ?: return
        viewModelScope.launch {
            val lookup = c.userRepository.findUserByUsername(rawUsername)
            val user = lookup.getOrNull()
            if (user == null) {
                _feedback.value = lookup.exceptionOrNull()?.let { friendlyErrorMessage(it, "Lookup failed.") }
                    ?: "User @${Validators.normalizeUsername(rawUsername)} not found."
                return@launch
            }
            onCacheUser(user)
            if (user.effectiveUid in conv.memberUids) {
                _feedback.value = "@${user.username} is already a member."
                return@launch
            }
            messaging.updateGroupMembership(
                conversationId = conv.id,
                memberUids = conv.memberUids + user.effectiveUid,
                adminUids = conv.adminUids,
                moderatorUids = conv.moderatorUids
            ).onSuccess {
                _feedback.value = "Added @${user.username}."
            }.onFailure {
                _feedback.value = friendlyErrorMessage(it, "Could not add member.")
            }
        }
    }

    fun removeMember(targetUid: String) {
        val conv = conversation.value ?: return
        viewModelScope.launch {
            messaging.updateGroupMembership(
                conversationId = conv.id,
                memberUids = conv.memberUids.filter { it != targetUid },
                adminUids = conv.adminUids.filter { it != targetUid },
                moderatorUids = conv.moderatorUids.filter { it != targetUid }
            ).onSuccess { _feedback.value = "Member removed." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not remove member.") }
        }
    }

    fun setMemberRole(targetUid: String, role: String) {
        val conv = conversation.value ?: return
        val admins = conv.adminUids.filter { it != targetUid }.toMutableList()
        val mods = conv.moderatorUids.filter { it != targetUid }.toMutableList()
        when (role) {
            "admin" -> admins.add(targetUid)
            "moderator" -> mods.add(targetUid)
        }
        viewModelScope.launch {
            messaging.updateGroupMembership(conv.id, conv.memberUids, admins, mods)
                .onSuccess { _feedback.value = "Role updated." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update role.") }
        }
    }

    fun generateInviteCode(onCreated: (String) -> Unit = {}) {
        val conv = conversation.value ?: return
        viewModelScope.launch {
            messaging.createGroupInvite(conv)
                .onSuccess { code ->
                    _feedback.value = "Invite code created: $code"
                    onCreated(code)
                }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not create invite.") }
        }
    }

    fun reviewJoinRequest(req: JoinRequest, approve: Boolean) {
        val conv = conversation.value ?: return
        viewModelScope.launch {
            messaging.reviewJoinRequest(conv, req, approve)
                .onSuccess { _feedback.value = if (approve) "Approved @${req.username}." else "Declined request." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not update request.") }
        }
    }

    fun leaveGroup(onLeft: () -> Unit) {
        val conv = conversation.value ?: return
        viewModelScope.launch {
            messaging.leaveGroup(conv)
                .onSuccess { onLeft() }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not leave group.") }
        }
    }

    fun toggleContact(targetUid: String, username: String, displayName: String, currentlyContact: Boolean) {
        val c = container ?: return
        viewModelScope.launch {
            val res = if (currentlyContact) {
                c.userRepository.removeContact(targetUid)
            } else {
                c.userRepository.addContact(targetUid, username, displayName)
            }
            res.onSuccess {
                _feedback.value = if (currentlyContact) "Removed from contacts." else "Added to contacts."
            }.onFailure {
                _feedback.value = friendlyErrorMessage(it, "Could not update contacts.")
            }
        }
    }

    fun report(targetUid: String, messageId: String?, reason: String, details: String) {
        val c = container ?: return
        viewModelScope.launch {
            c.userRepository.submitReport(targetUid, conversationId, messageId, reason, details)
                .onSuccess { _feedback.value = "Report submitted." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not submit report.") }
        }
    }

    fun block(targetUid: String, username: String) {
        val c = container ?: return
        viewModelScope.launch {
            c.userRepository.blockUser(targetUid, username)
                .onSuccess { _feedback.value = "User blocked." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not block user.") }
        }
    }
}
