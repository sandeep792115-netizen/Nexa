package com.example.nexa.feature.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.database.DraftDao
import com.example.nexa.core.database.DraftEntity
import com.example.nexa.core.database.PendingMessageDao
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.PendingMessageStatus
import com.example.nexa.domain.model.TypingStatus
import com.example.nexa.domain.model.compareTimestamps
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ChatFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    GROUPS("Groups"),
    ARCHIVED("Archived")
}

data class ConversationRowItem(
    val conversation: Conversation,
    val pref: ChatPref?,
    val draft: String?,
    val pendingPreview: String? = null,
    val hasFailedPending: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatsViewModel(
    private val messaging: MessagingGateway,
    private val draftDao: DraftDao,
    private val pendingDao: PendingMessageDao,
    val currentUserId: String
) : ViewModel() {

    constructor(container: AppContainer, currentUserId: String) : this(
        messaging = container.messagingRepository,
        draftDao = container.localDatabase.draftDao(),
        pendingDao = container.localDatabase.pendingMessageDao(),
        currentUserId = currentUserId
    )

    private val _filter = MutableStateFlow(ChatFilter.ALL)
    val filter: StateFlow<ChatFilter> = _filter.asStateFlow()

    private val _selectedFolder = MutableStateFlow<String?>(null)
    val selectedFolder: StateFlow<String?> = _selectedFolder.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    val conversationsState: StateFlow<UiState<List<ConversationRowItem>>> = combine(
        messaging.observeConversations(currentUserId),
        messaging.observeChatPrefs(currentUserId).catch {
            unwrapFirestoreErrorOrRethrow(it)
            emit(emptyMap())
        },
        draftDao.observeDrafts(currentUserId).catch {
            emit(emptyList<DraftEntity>())
        },
        pendingDao.observeAllForUser(currentUserId).catch {
            emit(emptyList<PendingMessageEntity>())
        }
    ) { conversations, prefs, drafts, pending ->
        val draftMap = drafts.associateBy { it.conversationId }
        val pendingByConv = pending.groupBy { it.conversationId }
        val rows = conversations.map { conv ->
            val convPending = pendingByConv[conv.id].orEmpty()
            val firstFailed = convPending.firstOrNull {
                it.status == PendingMessageStatus.FAILED || it.status == PendingMessageStatus.PERMANENT_FAILED
            }
            val hasFailed = firstFailed != null
            val displayPending = firstFailed ?: convPending.lastOrNull()
            val pendingPreview = displayPending?.let { item ->
                val prefix = when (item.status) {
                    PendingMessageStatus.FAILED, PendingMessageStatus.PERMANENT_FAILED -> "Failed"
                    PendingMessageStatus.SENDING -> "Sending"
                    else -> "Queued"
                }
                val countSuffix = if (convPending.size > 1) " (+${convPending.size - 1})" else ""
                "$prefix: ${item.body}$countSuffix"
            }
            ConversationRowItem(
                conversation = conv,
                pref = prefs[conv.id],
                draft = draftMap[conv.id]?.body?.takeIf { it.isNotBlank() },
                pendingPreview = pendingPreview,
                hasFailedPending = hasFailed
            )
        }.sortedWith { a, b ->
            val pinCmp = (b.pref?.pinned == true).compareTo(a.pref?.pinned == true)
            if (pinCmp != 0) pinCmp
            else {
                val aTs = a.conversation.lastMessageAt ?: a.conversation.updatedAt ?: a.conversation.createdAt
                val bTs = b.conversation.lastMessageAt ?: b.conversation.updatedAt ?: b.conversation.createdAt
                compareTimestamps(bTs, aTs)
            }
        }
        UiState.Success(rows) as UiState<List<ConversationRowItem>>
    }.catch { error ->
        val root = unwrapFirestoreErrorOrRethrow(error)
        emit(UiState.Error(friendlyErrorMessage(root, "Could not load conversations.")))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    /**
     * Bounded live typing/activity indicators for the top 16 active conversations.
     */
    val typingByConversation: StateFlow<Map<String, List<TypingStatus>>> = conversationsState
        .map { state ->
            (state as? UiState.Success)?.data
                ?.filter { it.pref?.archived != true && it.conversation.parsedType != ConversationType.SAVED }
                ?.take(16)
                ?.map { it.conversation.id }
                .orEmpty()
        }
        .distinctUntilChanged()
        .flatMapLatest { convIds ->
            if (convIds.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val flows = convIds.map { id ->
                    messaging.observeTyping(id, currentUserId)
                        .catch { emit(emptyList()) }
                        .map { list -> id to list }
                }
                combine(flows) { pairs -> pairs.toMap() }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    fun setFilter(filter: ChatFilter) {
        _filter.value = filter
        _selectedFolder.value = null
    }

    fun selectFolder(folder: String?) {
        _selectedFolder.value = folder
        if (folder != null) _filter.value = ChatFilter.ALL
    }

    fun setQuery(q: String) {
        _query.value = q
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun openSavedMessages(onReady: (String) -> Unit) {
        viewModelScope.launch {
            messaging.getOrCreateSavedConversation()
                .onSuccess(onReady)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not open Saved Messages.") }
        }
    }

    fun togglePin(item: ConversationRowItem) {
        viewModelScope.launch {
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                pinned = item.pref?.pinned != true
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Failed to update pin.") }
        }
    }

    fun toggleArchive(item: ConversationRowItem) {
        viewModelScope.launch {
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                archived = item.pref?.archived != true
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Failed to update archive.") }
        }
    }

    fun toggleMute(item: ConversationRowItem) {
        viewModelScope.launch {
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                muted = item.pref?.muted != true
            ).onFailure { _feedback.value = friendlyErrorMessage(it, "Failed to update mute.") }
        }
    }

    fun assignFolder(item: ConversationRowItem, folder: String?) {
        viewModelScope.launch {
            val clean = folder?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                folder = clean,
                clearFolder = clean == null
            ).onSuccess {
                _feedback.value = if (clean == null) "Removed from folder." else "Moved to \"$clean\"."
            }.onFailure {
                _feedback.value = friendlyErrorMessage(it, "Failed to update folder.")
            }
        }
    }

    fun markRead(item: ConversationRowItem) {
        viewModelScope.launch {
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                unreadCount = 0L,
                markReadNow = true
            )
        }
    }

    fun clearHistory(item: ConversationRowItem) {
        viewModelScope.launch {
            messaging.updateChatPref(
                conversationId = item.conversation.id,
                clearedBeforeMs = System.currentTimeMillis(),
                unreadCount = 0L
            ).onSuccess { _feedback.value = "Conversation history cleared locally." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not clear history.") }
        }
    }

    fun filterRows(
        rows: List<ConversationRowItem>,
        filter: ChatFilter,
        query: String,
        folder: String? = null,
        resolveTitle: (Conversation) -> String
    ): List<ConversationRowItem> {
        val needle = query.trim().lowercase()
        return rows.filter { row ->
            val archived = row.pref?.archived == true
            val isUnread = isRowUnread(row)
            val matchesFilter = when {
                folder != null -> !archived && row.pref?.folder == folder
                else -> when (filter) {
                    ChatFilter.ALL -> !archived
                    ChatFilter.UNREAD -> !archived && isUnread
                    ChatFilter.GROUPS -> !archived && row.conversation.parsedType == ConversationType.GROUP
                    ChatFilter.ARCHIVED -> archived
                }
            }
            if (!matchesFilter) return@filter false
            if (needle.isEmpty()) true
            else resolveTitle(row.conversation).lowercase().contains(needle) ||
                row.conversation.lastMessageText.lowercase().contains(needle) ||
                row.conversation.topic.orEmpty().lowercase().contains(needle)
        }
    }

    fun isRowUnread(row: ConversationRowItem): Boolean {
        val pref = row.pref
        if ((pref?.unreadCount ?: 0L) > 0L) return true
        val conv = row.conversation
        if (conv.lastMessageSenderId.isBlank() || conv.lastMessageSenderId == currentUserId) return false
        val lastMsg = conv.lastMessageAt ?: return false
        return compareTimestamps(lastMsg, pref?.lastReadAt) > 0
    }
}
