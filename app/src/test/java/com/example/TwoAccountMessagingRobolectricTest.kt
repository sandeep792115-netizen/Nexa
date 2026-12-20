package com.example

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.security.ConnectivityStateProvider
import com.example.nexa.data.messaging.MessageDeliveryTracker
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.data.messaging.PendingMessageSyncManager
import com.example.nexa.data.messaging.PermanentSendException
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PendingMessageStatus
import com.example.nexa.domain.model.TypingStatus
import com.example.nexa.domain.model.compareTimestamps
import com.example.nexa.domain.model.sortMessagesChronologically
import com.example.nexa.feature.chats.ChatsViewModel
import com.example.nexa.feature.conversation.ConversationViewModel
import com.google.firebase.Timestamp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Multi-account (Alice, Bob, Carol) JVM/Robolectric integration tests exercising the real
 * [ConversationViewModel], [ChatsViewModel], [PendingMessageSyncManager], [MessageDeliveryTracker],
 * and Room [NexaDatabase] against an in-memory broker enforcing [firestore.rules] semantics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class TwoAccountMessagingRobolectricTest {

    private val testDispatcher = StandardTestDispatcher()
    private val openDbs = mutableListOf<NexaDatabase>()
    private val openStores = mutableListOf<ViewModelStore>()
    private val openScopes = mutableListOf<CoroutineScope>()

    private fun newSessionScope(): CoroutineScope =
        CoroutineScope(kotlinx.coroutines.SupervisorJob() + testDispatcher).also { openScopes.add(it) }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        openScopes.forEach { it.cancel() }
        openScopes.clear()
        openStores.forEach { it.clear() }
        openStores.clear()
        openDbs.forEach { it.close() }
        openDbs.clear()
        Dispatchers.resetMain()
    }

    private fun newUserDb(): NexaDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
            .also { openDbs.add(it) }
    }

    private fun createConversationVm(
        gateway: MessagingGateway,
        db: NexaDatabase,
        syncManager: PendingMessageSyncManager,
        uid: String,
        conversationId: String,
        displayName: String
    ): Pair<ConversationViewModel, ViewModelStore> {
        val store = ViewModelStore().also { openStores.add(it) }
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V =
                    ConversationViewModel(
                        messaging = gateway,
                        draftDao = db.draftDao(),
                        pendingDao = db.pendingMessageDao(),
                        localMediaDao = db.localMediaDao(),
                        syncManager = syncManager,
                        container = null,
                        currentUserId = uid,
                        conversationId = conversationId,
                        currentUserName = displayName
                    ) as V
            }
        )[ConversationViewModel::class.java]
        return vm to store
    }

    private fun createChatsVm(
        gateway: MessagingGateway,
        db: NexaDatabase,
        uid: String
    ): Pair<ChatsViewModel, ViewModelStore> {
        val store = ViewModelStore().also { openStores.add(it) }
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V =
                    ChatsViewModel(
                        messaging = gateway,
                        draftDao = db.draftDao(),
                        pendingDao = db.pendingMessageDao(),
                        currentUserId = uid
                    ) as V
            }
        )[ChatsViewModel::class.java]
        return vm to store
    }

    private fun TestScope.drain(advanceAll: Boolean = true) {
        repeat(6) {
            if (advanceAll) advanceUntilIdle() else runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private suspend fun TestScope.awaitCondition(
        advanceAll: Boolean = true,
        message: String = "Condition was not met in time",
        detail: suspend () -> String = { "" },
        predicate: suspend () -> Boolean
    ) {
        repeat(80) {
            drain(advanceAll = advanceAll)
            if (predicate()) return
            Thread.sleep(5)
        }
        val extra = detail()
        assertTrue(if (extra.isEmpty()) message else "$message | $extra", predicate())
    }

    private class FakeConnectivity(initialOnline: Boolean = true) : ConnectivityStateProvider {
        private val state = MutableStateFlow(initialOnline)
        override fun isCurrentlyOnline(): Boolean = state.value
        override val onlineFlow: Flow<Boolean> = state
        fun setOnline(online: Boolean) {
            state.value = online
        }
    }

    private data class BrokerSnapshot(
        val version: Long = 0L,
        val conversations: Map<String, Conversation> = emptyMap(),
        val messages: Map<String, Map<String, Message>> = emptyMap(),
        val chatPrefs: Map<String, Map<String, ChatPref>> = emptyMap()
    )

    private class InMemoryMessagingBroker {
        private val version = AtomicLong(0L)
        private val clockSec = AtomicLong(1_700_000_000L)
        private val clockNano = AtomicInteger(0)
        private val conversations = LinkedHashMap<String, Conversation>()
        private val messages = LinkedHashMap<String, LinkedHashMap<String, Message>>()
        private val chatPrefs = LinkedHashMap<String, LinkedHashMap<String, ChatPref>>()
        private val stateFlow = MutableStateFlow(BrokerSnapshot())

        @Volatile var forceSameSecondNanos: List<Int>? = null
        private val sameSecIdx = AtomicInteger(0)
        @Volatile var failNextSends = AtomicInteger(0)
        @Volatile var dropNextAckAfterCommit = AtomicInteger(0)
        @Volatile var holdSendGate: CompletableDeferred<Unit>? = null
        @Volatile var holdDeliveryFetchGate: CompletableDeferred<Unit>? = null
        @Volatile var delayObserveConvForUid: String? = null
        @Volatile var suppressMessageStreamForUid: String? = null
        @Volatile var sendAttempts = AtomicInteger(0)

        fun nextTimestamp(): Timestamp {
            val fixed = forceSameSecondNanos
            if (fixed != null) {
                val idx = sameSecIdx.getAndIncrement()
                if (idx < fixed.size) {
                    return Timestamp(clockSec.get(), fixed[idx])
                }
                forceSameSecondNanos = null
            }
            val nano = clockNano.addAndGet(1_000_000)
            if (nano >= 1_000_000_000) {
                clockNano.set(0)
                return Timestamp(clockSec.incrementAndGet(), 0)
            }
            return Timestamp(clockSec.get(), nano)
        }

        private fun publish() {
            stateFlow.value = BrokerSnapshot(
                version = version.incrementAndGet(),
                conversations = conversations.toMap(),
                messages = messages.mapValues { (_, inner) -> inner.toMap() },
                chatPrefs = chatPrefs.mapValues { (_, inner) -> inner.toMap() }
            )
        }

        fun snapshots(): Flow<BrokerSnapshot> = stateFlow

        @Synchronized
        fun getConversation(id: String): Conversation? = conversations[id]

        @Synchronized
        fun getMessage(convId: String, msgId: String): Message? = messages[convId]?.get(msgId)

        @Synchronized
        fun allMessages(convId: String): List<Message> =
            sortMessagesChronologically(messages[convId]?.values?.toList().orEmpty())

        @Synchronized
        fun getOrCreateDirect(uid: String, otherUid: String): String {
            val convId = Validators.directConversationId(uid, otherUid)
            if (convId !in conversations) {
                val now = nextTimestamp()
                conversations[convId] = Conversation(
                    id = convId,
                    type = "direct",
                    createdBy = uid,
                    memberUids = listOf(uid, otherUid).sorted(),
                    adminUids = listOf(uid),
                    createdAt = now,
                    updatedAt = now
                )
                publish()
            }
            return convId
        }

        @Synchronized
        fun createGroup(uid: String, title: String, initialMembers: List<String>, creatorName: String): String {
            val members = (initialMembers + uid).distinct().sorted()
            val convId = "grp_${version.incrementAndGet()}_${title.lowercase().replace(" ", "_")}"
            val now = nextTimestamp()
            conversations[convId] = Conversation(
                id = convId,
                type = "group",
                title = title,
                createdBy = uid,
                memberUids = members,
                adminUids = listOf(uid),
                lastMessageText = "$creatorName created \"$title\"",
                lastMessageSenderId = uid,
                lastMessageAt = now,
                createdAt = now,
                updatedAt = now
            )
            publish()
            return convId
        }

        @Synchronized
        fun updateGroupMembership(
            actorUid: String,
            conversationId: String,
            memberUids: List<String>,
            adminUids: List<String>,
            moderatorUids: List<String>
        ): Result<Unit> {
            val conv = conversations[conversationId]
                ?: return Result.failure(IllegalStateException("Conversation not found"))
            if (actorUid !in conv.adminUids) {
                return Result.failure(SecurityException("PERMISSION_DENIED: not admin"))
            }
            val safeMembers = memberUids.distinct().sorted()
            val prevMembers = conv.memberUids.toSet()
            conversations[conversationId] = conv.copy(
                memberUids = safeMembers,
                adminUids = adminUids.filter { it in safeMembers },
                moderatorUids = moderatorUids.filter { it in safeMembers },
                updatedAt = nextTimestamp()
            )
            val removed = prevMembers - safeMembers.toSet()
            val added = safeMembers.toSet() - prevMembers
            if (removed.isNotEmpty() && added.isEmpty()) {
                val map = messages[conversationId]
                map?.forEach { (id, msg) ->
                    if (msg.memberUids.any { it in removed }) {
                        map[id] = msg.copy(memberUids = safeMembers, updatedAt = nextTimestamp())
                    }
                }
            }
            publish()
            return Result.success(Unit)
        }

        @Synchronized
        fun emitOptimisticMessage(convId: String, msg: Message) {
            val map = messages.getOrPut(convId) { LinkedHashMap() }
            map[msg.id] = msg.copy(pendingWrite = true)
            publish()
        }

        @Synchronized
        fun confirmOptimisticMessage(convId: String, msgId: String) {
            val map = messages[convId] ?: return
            val existing = map[msgId] ?: return
            map[msgId] = existing.copy(pendingWrite = false, updatedAt = nextTimestamp())
            publish()
        }

        /**
         * Enforces Firestore rules on create (membership, sameUidSet, no duplicate overwrite)
         * and mirrors [com.example.nexa.data.messaging.MessagingRepository.sendMessage] recovery.
         */
        @Synchronized
        fun commitMessageWithRules(
            uid: String,
            conversationId: String,
            senderName: String,
            memberUids: List<String>,
            body: String,
            type: String,
            messageId: String,
            replyToId: String?,
            replyToPreview: String?,
            forwarded: Boolean,
            pollQuestion: String?,
            pollOptions: List<String>?,
            expiresAtMs: Long?,
            scheduledForMs: Long?,
            clientCreatedAtMs: Long,
            clientSeq: Long
        ): Result<String> {
            val conv = conversations[conversationId]
                ?: return Result.failure(PermanentSendException("This conversation is no longer available."))

            // 1. Idempotent ACK-drop check: duplicate messageId owned by same sender
            val existing = messages[conversationId]?.get(messageId)
            if (existing != null && !existing.pendingWrite) {
                if (existing.senderId == uid && uid in existing.memberUids) {
                    return Result.success(messageId)
                }
                return Result.failure(SecurityException("PERMISSION_DENIED: duplicate messageId"))
            }

            // 2. Caller must be in conversation.memberUids
            if (uid !in conv.memberUids) {
                return Result.failure(PermanentSendException("You are no longer a member of this group."))
            }

            // 3. Stale memberUids -> Firestore sameUidSet fails, repository refreshes once and retries
            val targetMembers = if (memberUids.toSet() == conv.memberUids.toSet()) {
                memberUids.distinct()
            } else {
                conv.memberUids
            }

            val now = nextTimestamp()
            val msg = Message(
                id = messageId,
                conversationId = conversationId,
                senderId = uid,
                senderName = senderName,
                type = type,
                body = body.trim(),
                replyToId = replyToId,
                replyToPreview = replyToPreview,
                forwarded = forwarded,
                deliveredToUids = listOf(uid),
                readByUids = listOf(uid),
                reactions = emptyMap(),
                pollQuestion = pollQuestion,
                pollOptions = pollOptions,
                pollVotes = if (type == "poll") emptyMap() else null,
                expiresAtMs = expiresAtMs,
                scheduledForMs = scheduledForMs,
                memberUids = targetMembers,
                clientCreatedAtMs = clientCreatedAtMs,
                clientSeq = clientSeq,
                createdAt = now,
                updatedAt = now,
                pendingWrite = false
            )
            // Atomic batch: message + conversation preview
            messages.getOrPut(conversationId) { LinkedHashMap() }[messageId] = msg
            conversations[conversationId] = conv.copy(
                lastMessageText = if (type == "poll") "Poll: ${pollQuestion ?: body}" else body.trim().take(300),
                lastMessageSenderId = uid,
                lastMessageAt = now,
                updatedAt = now
            )
            publish()
            return Result.success(messageId)
        }

        private fun checkOnlyAddsSelf(uid: String, before: List<String>, after: List<String>): Boolean {
            if (after == before) return true
            return after.containsAll(before) &&
                before.plus(uid).containsAll(after) &&
                after.size == before.size + 1 &&
                uid in after &&
                uid !in before
        }

        @Synchronized
        fun markReceipts(uid: String, conversationId: String, messageIds: List<String>, markRead: Boolean): Result<Unit> {
            val map = messages[conversationId] ?: return Result.success(Unit)
            val now = nextTimestamp()
            for (id in messageIds.distinct()) {
                val msg = map[id] ?: return Result.failure(IllegalStateException("Message missing: $id"))
                if (uid !in msg.memberUids) return Result.failure(SecurityException("PERMISSION_DENIED"))
                val nextDelivered = if (uid in msg.deliveredToUids) msg.deliveredToUids else msg.deliveredToUids + uid
                val nextRead = if (!markRead || uid in msg.readByUids) msg.readByUids else msg.readByUids + uid
                if (!checkOnlyAddsSelf(uid, msg.deliveredToUids, nextDelivered) ||
                    !checkOnlyAddsSelf(uid, msg.readByUids, nextRead)
                ) {
                    return Result.failure(SecurityException("PERMISSION_DENIED: onlyAddsSelf"))
                }
                map[id] = msg.copy(deliveredToUids = nextDelivered, readByUids = nextRead, updatedAt = now)
            }
            publish()
            return Result.success(Unit)
        }

        @Synchronized
        fun attemptRawReceiptUpdate(
            uid: String,
            conversationId: String,
            messageId: String,
            newDelivered: List<String>? = null,
            newRead: List<String>? = null
        ): Boolean {
            val map = messages[conversationId] ?: return false
            val msg = map[messageId] ?: return false
            if (uid !in msg.memberUids) return false
            val d = newDelivered ?: msg.deliveredToUids
            val r = newRead ?: msg.readByUids
            if (!checkOnlyAddsSelf(uid, msg.deliveredToUids, d) || !checkOnlyAddsSelf(uid, msg.readByUids, r)) {
                return false
            }
            map[messageId] = msg.copy(deliveredToUids = d, readByUids = r, updatedAt = nextTimestamp())
            publish()
            return true
        }

        @Synchronized
        fun toggleReaction(uid: String, conversationId: String, messageId: String, emoji: String): Result<Unit> {
            val map = messages[conversationId] ?: return Result.failure(IllegalStateException("Missing conv"))
            val msg = map[messageId] ?: return Result.failure(IllegalStateException("Missing msg"))
            if (uid !in msg.memberUids) return Result.failure(SecurityException("PERMISSION_DENIED"))
            val updated = LinkedHashMap<String, MutableList<String>>()
            msg.reactions.forEach { (k, v) -> if (v.isNotEmpty()) updated[k] = v.toMutableList() }
            val list = updated.getOrPut(emoji) { mutableListOf() }
            if (uid in list) list.remove(uid) else list.add(uid)
            if (list.isEmpty()) updated.remove(emoji)
            map[messageId] = msg.copy(reactions = updated.mapValues { it.value.toList() }, updatedAt = nextTimestamp())
            publish()
            return Result.success(Unit)
        }

        @Synchronized
        fun votePoll(uid: String, conversationId: String, messageId: String, optionIndex: Int): Result<Unit> {
            val map = messages[conversationId] ?: return Result.failure(IllegalStateException("Missing conv"))
            val msg = map[messageId] ?: return Result.failure(IllegalStateException("Missing msg"))
            if (uid !in msg.memberUids) return Result.failure(SecurityException("PERMISSION_DENIED"))
            val updated = LinkedHashMap(msg.pollVotes.orEmpty())
            updated[uid] = optionIndex.toLong()
            map[messageId] = msg.copy(pollVotes = updated, updatedAt = nextTimestamp())
            publish()
            return Result.success(Unit)
        }

        @Synchronized
        fun updateChatPref(uid: String, conversationId: String, unreadCount: Long?, markReadNow: Boolean): Result<Unit> {
            val userMap = chatPrefs.getOrPut(uid) { LinkedHashMap() }
            val prev = userMap[conversationId] ?: ChatPref(id = conversationId, conversationId = conversationId)
            val now = nextTimestamp()
            userMap[conversationId] = prev.copy(
                unreadCount = unreadCount ?: prev.unreadCount,
                lastReadAt = if (markReadNow) now else prev.lastReadAt,
                updatedAt = now
            )
            publish()
            return Result.success(Unit)
        }

        @Synchronized
        fun getChatPref(uid: String, conversationId: String): ChatPref? = chatPrefs[uid]?.get(conversationId)

        @Synchronized
        fun queryMessages(uid: String, conversationId: String, limit: Long): List<Message> {
            val clamped = limit.coerceIn(20L, 500L).toInt()
            val visible = messages[conversationId]?.values
                ?.filter { uid in it.memberUids && uid !in it.hiddenForUids }
                .orEmpty()
                // Mirrors Firestore orderBy(__name__).limitToLast(clamped)
                .sortedBy { it.id }
                .takeLast(clamped)
            return sortMessagesChronologically(visible)
        }
    }

    private class BrokerGateway(
        private val uid: String,
        private val broker: InMemoryMessagingBroker
    ) : MessagingGateway {

        override fun observeConversations(uid: String): Flow<List<Conversation>> =
            broker.snapshots().map { snap ->
                snap.conversations.values
                    .filter { uid in it.memberUids }
                    .sortedWith { a, b ->
                        compareTimestamps(
                            b.lastMessageAt ?: b.updatedAt ?: b.createdAt,
                            a.lastMessageAt ?: a.updatedAt ?: a.createdAt
                        )
                    }
            }

        override fun observeConversation(conversationId: String, uid: String): Flow<Conversation?> =
            broker.snapshots().map { snap ->
                if (broker.delayObserveConvForUid == uid) null
                else snap.conversations[conversationId]?.takeIf { uid in it.memberUids }
            }

        override fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> =
            broker.snapshots().map { snap -> snap.chatPrefs[uid].orEmpty() }

        override fun observeMessages(conversationId: String, uid: String, limit: Long): Flow<List<Message>> =
            broker.snapshots().map {
                if (broker.suppressMessageStreamForUid == uid) emptyList()
                else broker.queryMessages(uid, conversationId, limit)
            }

        override fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>> =
            MutableStateFlow(emptyList())

        override suspend fun getConversationFresh(conversationId: String): Conversation? =
            broker.getConversation(conversationId)?.takeIf { uid in it.memberUids }

        override suspend fun getOrCreateDirectConversation(otherUid: String): Result<String> =
            Result.success(broker.getOrCreateDirect(uid, otherUid))

        override suspend fun getOrCreateSavedConversation(): Result<String> =
            Result.success(Validators.savedConversationId(uid))

        override suspend fun createGroupConversation(
            title: String,
            description: String,
            initialMemberUids: List<String>,
            creatorName: String,
            communityId: String?
        ): Result<String> =
            Result.success(broker.createGroup(uid, title, initialMemberUids, creatorName))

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
            broker.sendAttempts.incrementAndGet()
            broker.holdSendGate?.await()
            if (broker.failNextSends.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                return try {
                    withTimeout(1L) { delay(50L) }
                    Result.failure(IOException("timeout"))
                } catch (e: TimeoutCancellationException) {
                    Result.failure(e)
                }
            }
            val res = broker.commitMessageWithRules(
                uid = uid,
                conversationId = conversationId,
                senderName = senderName,
                memberUids = memberUids,
                body = body,
                type = type,
                messageId = messageId,
                replyToId = replyToId,
                replyToPreview = replyToPreview,
                forwarded = forwarded,
                pollQuestion = pollQuestion,
                pollOptions = pollOptions,
                expiresAtMs = expiresAtMs,
                scheduledForMs = scheduledForMs,
                clientCreatedAtMs = clientCreatedAtMs,
                clientSeq = clientSeq
            )
            if (res.isSuccess && broker.dropNextAckAfterCommit.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                return Result.failure(IOException("Simulated dropped ACK after server commit"))
            }
            return res
        }

        override suspend fun editMessage(conversationId: String, message: Message, newBody: String) = Result.success(Unit)
        override suspend fun deleteMessageForEveryone(conversationId: String, messageId: String) = Result.success(Unit)
        override suspend fun deleteMessageForMe(conversationId: String, message: Message) = Result.success(Unit)
        override suspend fun toggleReaction(conversationId: String, message: Message, emoji: String) =
            broker.toggleReaction(uid, conversationId, message.id, emoji)
        override suspend fun togglePinMessage(conversationId: String, message: Message) = Result.success(Unit)
        override suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int) =
            broker.votePoll(uid, conversationId, message.id, optionIndex)

        override suspend fun fetchUndeliveredIncomingIds(conversationId: String, uid: String, limit: Long): List<String> {
            broker.holdDeliveryFetchGate?.await()
            return broker.queryMessages(uid, conversationId, limit)
                .filter { it.senderId != uid && uid !in it.deliveredToUids }
                .map { it.id }
        }

        override suspend fun markMessagesDelivered(conversationId: String, messageIds: List<String>): Result<Unit> =
            broker.markReceipts(uid, conversationId, messageIds, markRead = false)

        override suspend fun markMessagesRead(
            conversationId: String,
            messageIds: List<String>,
            sendReadReceipts: Boolean
        ): Result<Unit> =
            broker.markReceipts(uid, conversationId, messageIds, markRead = sendReadReceipts)

        override suspend fun setTyping(conversationId: String, displayName: String, memberUids: List<String>, typing: Boolean) = Unit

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
        ): Result<Unit> = broker.updateChatPref(uid, conversationId, unreadCount, markReadNow)

        override suspend fun updateGroupDetails(
            conversationId: String,
            title: String,
            description: String,
            announcement: String?,
            disappearingSeconds: Long
        ) = Result.success(Unit)

        override suspend fun updateDisappearingTimer(conversationId: String, seconds: Long) = Result.success(Unit)

        override suspend fun updateGroupMembership(
            conversationId: String,
            memberUids: List<String>,
            adminUids: List<String>,
            moderatorUids: List<String>
        ): Result<Unit> = broker.updateGroupMembership(uid, conversationId, memberUids, adminUids, moderatorUids)

        override suspend fun leaveGroup(conversation: Conversation) = Result.success(Unit)
        override suspend fun createGroupInvite(conversation: Conversation) = Result.success("CODE1234")
        override suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String) = Result.success("grp")
        override fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>> =
            MutableStateFlow(emptyList())
        override suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean) = Result.success(Unit)
        override suspend fun searchMessagesInConversations(conversations: List<Conversation>, uid: String, query: String) =
            emptyList<Pair<Conversation, Message>>()
    }

    private fun newSyncManager(
        uid: String,
        name: String,
        gateway: MessagingGateway,
        db: NexaDatabase,
        connectivity: FakeConnectivity,
        scope: CoroutineScope,
        clockMs: () -> Long = { 1_700_000_000_000L },
        backoffDelaysMs: List<Long> = listOf(100L, 250L)
    ) = PendingMessageSyncManager(
        uid = uid,
        senderNameProvider = { name },
        gateway = gateway,
        pendingDao = db.pendingMessageDao(),
        connectivity = connectivity,
        scope = newSessionScope(),
        clockMs = clockMs,
        backoffDelaysMs = backoffDelaysMs
    )

    @Test
    fun `one-to-one concurrent DM creation sync rapid ordering and same-second unread`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val bobGw = BrokerGateway("bob", broker)
        val aliceDb = newUserDb()
        val bobDb = newUserDb()
        val aliceNet = FakeConnectivity(true)
        val bobNet = FakeConnectivity(true)

        val (aliceConv, bobConv) = awaitAll(
            async { aliceGw.getOrCreateDirectConversation("bob").getOrThrow() },
            async { bobGw.getOrCreateDirectConversation("alice").getOrThrow() }
        )
        assertEquals(aliceConv, bobConv)

        // Force Bob's lastReadAt and Alice's 3 rapid messages into the exact same second with rising nanos
        broker.forceSameSecondNanos = listOf(100, 200, 300, 400)
        bobGw.updateChatPref(aliceConv, unreadCount = 0L, markReadNow = true)

        val aliceSync = newSyncManager("alice", "Alice", aliceGw, aliceDb, aliceNet, backgroundScope).also { it.start() }
        val bobSync = newSyncManager("bob", "Bob", bobGw, bobDb, bobNet, backgroundScope).also { it.start() }
        val (aliceVm, _) = createConversationVm(aliceGw, aliceDb, aliceSync, "alice", aliceConv, "Alice")
        val (bobChatsVm, _) = createChatsVm(bobGw, bobDb, "bob")

        backgroundScope.launch { aliceVm.conversation.collect {} }
        backgroundScope.launch { aliceVm.messagesState.collect {} }
        backgroundScope.launch { bobChatsVm.conversationsState.collect {} }
        drain()

        listOf("One", "Two", "Three").forEach { text ->
            aliceVm.onComposerChanged(text, sendTypingEnabled = false)
            aliceVm.sendCurrentText()
            drain()
        }

        val (bobVm, _) = createConversationVm(bobGw, bobDb, bobSync, "bob", aliceConv, "Bob")
        backgroundScope.launch { bobVm.messagesState.collect {} }
        awaitCondition(message = "Bob should receive all 3 messages in exact order") {
            val msgs = (bobVm.messagesState.value as? UiState.Success)?.data
            msgs?.map { it.body } == listOf("One", "Two", "Three")
        }

        // Verify ChatsViewModel detects same-second unread when lastMessageAt.nanos > lastReadAt.nanos
        val row = (bobChatsVm.conversationsState.value as UiState.Success).data.single()
        val olderSameSecondPref = ChatPref(conversationId = aliceConv, lastReadAt = Timestamp(1_700_000_000L, 100))
        val sameSecondRow = row.copy(
            conversation = row.conversation.copy(lastMessageAt = Timestamp(1_700_000_000L, 400)),
            pref = olderSameSecondPref
        )
        assertTrue(bobChatsVm.isRowUnread(sameSecondRow))
        assertFalse(bobChatsVm.isRowUnread(sameSecondRow.copy(pref = olderSameSecondPref.copy(lastReadAt = Timestamp(1_700_000_000L, 400)))))
    }

    @Test
    fun `pagination over 100 messages returns newest 100 and loads older via loadMore`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val bobGw = BrokerGateway("bob", broker)
        val bobDb = newUserDb()
        val bobNet = FakeConnectivity(true)
        val convId = aliceGw.getOrCreateDirectConversation("bob").getOrThrow()

        for (i in 1..115) {
            val id = Validators.generateSortableMessageId(1_700_000_000_000L + i, i.toLong())
            aliceGw.sendMessage(
                conversationId = convId,
                senderName = "Alice",
                memberUids = listOf("alice", "bob"),
                body = "Msg $i",
                messageId = id,
                clientCreatedAtMs = 1_700_000_000_000L + i,
                clientSeq = i.toLong()
            ).getOrThrow()
        }

        val bobSync = newSyncManager("bob", "Bob", bobGw, bobDb, bobNet, backgroundScope)
        val (bobVm, _) = createConversationVm(bobGw, bobDb, bobSync, "bob", convId, "Bob")
        backgroundScope.launch { bobVm.messagesState.collect {} }

        awaitCondition(message = "Initial page should show newest 100 messages (16..115)") {
            val msgs = (bobVm.messagesState.value as? UiState.Success)?.data
            msgs?.size == 100 && msgs.first().body == "Msg 16" && msgs.last().body == "Msg 115"
        }

        bobVm.loadMore()
        awaitCondition(message = "loadMore should load all 115 messages in order") {
            val msgs = (bobVm.messagesState.value as? UiState.Success)?.data
            msgs?.size == 115 && msgs.first().body == "Msg 1" && msgs.last().body == "Msg 115"
        }
    }

    @Test
    fun `delivery receipt fires before opening chat and read receipt respects privacy toggle`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val bobGw = BrokerGateway("bob", broker)
        val bobDb = newUserDb()
        val bobNet = FakeConnectivity(true)
        val convId = aliceGw.getOrCreateDirectConversation("bob").getOrThrow()

        // Bob is online on Chats (MessageDeliveryTracker active, ConversationViewModel NOT open)
        val bobTracker = MessageDeliveryTracker("bob", bobGw, bobNet, newSessionScope()).also { it.start() }
        drain()

        // Hold fetch while Alice sends 2 messages to verify the in-flight watermark loop catches both
        val gate = CompletableDeferred<Unit>()
        broker.holdDeliveryFetchGate = gate

        val m1 = aliceGw.sendMessage(convId, "Alice", listOf("alice", "bob"), "First").getOrThrow()
        drain()
        val m2 = aliceGw.sendMessage(convId, "Alice", listOf("alice", "bob"), "Second").getOrThrow()
        gate.complete(Unit)
        broker.holdDeliveryFetchGate = null

        awaitCondition(
            message = "Both messages should be marked delivered before Bob opens the chat",
            detail = {
                val msg1 = broker.getMessage(convId, m1)
                val msg2 = broker.getMessage(convId, m2)
                "m1.del=${msg1?.deliveredToUids} m2.del=${msg2?.deliveredToUids} convLast=${broker.getConversation(convId)?.lastMessageText} ts=${broker.getConversation(convId)?.lastMessageAt}"
            }
        ) {
            val msg1 = broker.getMessage(convId, m1)
            val msg2 = broker.getMessage(convId, m2)
            msg1 != null && "bob" in msg1.deliveredToUids && "bob" !in msg1.readByUids &&
                msg2 != null && "bob" in msg2.deliveredToUids && "bob" !in msg2.readByUids
        }

        // Bob opens chat with read receipts OFF
        val bobSync = newSyncManager("bob", "Bob", bobGw, bobDb, bobNet, backgroundScope)
        val (bobVm, _) = createConversationVm(bobGw, bobDb, bobSync, "bob", convId, "Bob")
        backgroundScope.launch { bobVm.messagesState.collect {} }
        backgroundScope.launch { bobVm.chatPref.collect {} }
        drain()

        val currentMsgs = (bobVm.messagesState.value as UiState.Success).data
        bobVm.acknowledgeRead(currentMsgs, sendReadReceipts = false)
        drain()

        assertTrue("bob" in broker.getMessage(convId, m1)!!.deliveredToUids)
        assertFalse("bob" in broker.getMessage(convId, m1)!!.readByUids)
        assertNotNull(broker.getChatPref("bob", convId)?.lastReadAt)
        assertTrue(
            compareTimestamps(
                broker.getChatPref("bob", convId)?.lastReadAt,
                broker.getMessage(convId, m2)?.createdAt
            ) >= 0
        )

        // Bob enables read receipts -> Alice sees bob in readByUids
        bobVm.acknowledgeRead(currentMsgs, sendReadReceipts = true)
        drain()

        assertTrue("bob" in broker.getMessage(convId, m1)!!.readByUids)
        assertTrue("bob" in broker.getMessage(convId, m2)!!.readByUids)

        // Verify rule enforcement: Bob cannot remove Alice's receipt or forge Carol's
        assertFalse(broker.attemptRawReceiptUpdate("bob", convId, m1, newRead = listOf("bob")))
        assertFalse(broker.attemptRawReceiptUpdate("bob", convId, m1, newDelivered = listOf("alice", "bob", "carol")))
        bobTracker.stop()
    }

    @Test
    fun `group concurrent receipts reactions and poll votes preserve all members updates`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val bobGw = BrokerGateway("bob", broker)
        val carolGw = BrokerGateway("carol", broker)

        val groupId = aliceGw.createGroupConversation("Core", "", listOf("bob", "carol"), "Alice").getOrThrow()
        val members = listOf("alice", "bob", "carol")
        val msgId = aliceGw.sendMessage(groupId, "Alice", members, "Launch day!").getOrThrow()
        val pollId = aliceGw.sendMessage(
            conversationId = groupId,
            senderName = "Alice",
            memberUids = members,
            body = "Lunch?",
            type = "poll",
            pollQuestion = "Lunch?",
            pollOptions = listOf("Ramen", "Tacos")
        ).getOrThrow()

        val msg = broker.getMessage(groupId, msgId)!!
        val poll = broker.getMessage(groupId, pollId)!!

        // Bob and Carol concurrently deliver, react, and vote
        awaitAll(
            async { bobGw.markMessagesDelivered(groupId, listOf(msgId)) },
            async { carolGw.markMessagesDelivered(groupId, listOf(msgId)) },
            async { bobGw.toggleReaction(groupId, msg, "🎉") },
            async { carolGw.toggleReaction(groupId, msg, "🎉") },
            async { bobGw.votePoll(groupId, poll, 0) },
            async { carolGw.votePoll(groupId, poll, 1) }
        )

        val afterDeliver = broker.getMessage(groupId, msgId)!!
        assertEquals(setOf("alice", "bob", "carol"), afterDeliver.deliveredToUids.toSet())
        assertEquals(setOf("alice"), afterDeliver.readByUids.toSet())
        assertEquals(setOf("bob", "carol"), afterDeliver.reactions["🎉"]?.toSet())

        val afterPoll = broker.getMessage(groupId, pollId)!!
        assertEquals(mapOf("bob" to 0L, "carol" to 1L), afterPoll.pollVotes)

        // Only Bob reads -> not yet read by all (1 of 2 others)
        bobGw.markMessagesRead(groupId, listOf(msgId), sendReadReceipts = true)
        val afterBobRead = broker.getMessage(groupId, msgId)!!
        assertEquals(1, afterBobRead.readByUids.count { it != "alice" })

        // Carol reads -> read by all (2 of 2 others)
        carolGw.markMessagesRead(groupId, listOf(msgId), sendReadReceipts = true)
        val afterCarolRead = broker.getMessage(groupId, msgId)!!
        assertEquals(2, afterCarolRead.readByUids.count { it != "alice" })
    }

    @Test
    fun `offline queue preserves FIFO and metadata across chats after leaving chat and recovers stuck sending`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val aliceDb = newUserDb()
        val aliceNet = FakeConnectivity(false)
        val clock = AtomicLong(1_700_000_000_000L)

        val chatA = aliceGw.getOrCreateDirectConversation("bob").getOrThrow()
        val chatB = aliceGw.getOrCreateDirectConversation("carol").getOrThrow()
        val seedId = aliceGw.sendMessage(chatA, "Alice", listOf("alice", "bob"), "Seed").getOrThrow()
        val seedMsg = broker.getMessage(chatA, seedId)!!
        // Enable disappears timer on chatA to confirm expiresAtMs preservation
        broker.updateGroupMembership("alice", chatA, listOf("alice", "bob"), listOf("alice"), emptyList())

        val aliceSync = newSyncManager("alice", "Alice", aliceGw, aliceDb, aliceNet, backgroundScope, clockMs = { clock.get() })
        aliceSync.start()
        val (chatsVm, _) = createChatsVm(aliceGw, aliceDb, "alice")
        val (vmA, storeA) = createConversationVm(aliceGw, aliceDb, aliceSync, "alice", chatA, "Alice")

        backgroundScope.launch { chatsVm.conversationsState.collect {} }
        backgroundScope.launch { vmA.conversation.collect {} }
        backgroundScope.launch { vmA.messagesState.collect {} }
        backgroundScope.launch { vmA.visiblePendingMessages.collect {} }
        drain()

        // Queue 3 messages in Chat A (first with reply + schedule) while offline
        vmA.setReplyTo(seedMsg)
        vmA.onComposerChanged("A1", sendTypingEnabled = false)
        vmA.sendCurrentText(scheduledDelayMs = 60_000L)
        drain()

        vmA.onComposerChanged("A2", sendTypingEnabled = false)
        vmA.sendCurrentText()
        drain()

        vmA.onComposerChanged("A3", sendTypingEnabled = false)
        vmA.sendCurrentText()
        drain()

        // Queue 1 message in Chat B with explicit expiresAtMs
        aliceSync.enqueueAndSend(chatB, listOf("alice", "carol"), "B1", expiresAtMs = 9_999_999_999_999L)
        drain()

        awaitCondition(message = "ChatsViewModel should show Queued preview for Chat A") {
            val rows = (chatsVm.conversationsState.value as? UiState.Success)?.data.orEmpty()
            val rowA = rows.firstOrNull { it.conversation.id == chatA }
            rowA?.pendingPreview?.startsWith("Queued:") == true && rowA.pendingPreview.contains("(+2)")
        }

        // Simulate navigating away from Chat A (clears vmA)
        storeA.clear()
        drain()
        assertEquals(4, aliceDb.pendingMessageDao().getAllForUser("alice").size)

        // Simulate app restart with a row stuck in SENDING
        val stuck = PendingMessageEntity(
            messageId = Validators.generateSortableMessageId(1_700_000_000_500L, 99L),
            ownerUid = "alice",
            conversationId = chatB,
            body = "B2-recovered",
            replyToId = null,
            replyToPreview = null,
            failedReason = null,
            createdAtMs = 1_700_000_000_500L,
            status = PendingMessageStatus.SENDING,
            memberUidsCsv = "alice,carol"
        )
        aliceDb.pendingMessageDao().upsert(stuck)
        aliceSync.stop()
        val restartedSync = newSyncManager("alice", "Alice", aliceGw, aliceDb, aliceNet, backgroundScope, clockMs = { clock.get() })
        restartedSync.start()
        drain()
        assertEquals(PendingMessageStatus.QUEUED, aliceDb.pendingMessageDao().getById(stuck.messageId)?.status)

        // Reconnect -> all 5 drain in strict FIFO order without reopening Chat A
        aliceNet.setOnline(true)
        awaitCondition(
            message = "All queued messages should drain after reconnect",
            detail = {
                val rows = aliceDb.pendingMessageDao().getAllForUser("alice")
                "online=${aliceNet.isCurrentlyOnline()} attempts=${broker.sendAttempts.get()} rows=${rows.map { "${it.body}:${it.status}" }}"
            }
        ) {
            aliceDb.pendingMessageDao().getAllForUser("alice").isEmpty()
        }

        val msgsA = broker.allMessages(chatA)
        assertEquals(listOf("Seed", "A1", "A2", "A3"), msgsA.map { it.body })
        val a1 = msgsA[1]
        assertEquals(seedId, a1.replyToId)
        assertEquals("Alice: Seed", a1.replyToPreview)
        assertNotNull(a1.scheduledForMs)

        val msgsB = broker.allMessages(chatB)
        assertEquals(listOf("B1", "B2-recovered"), msgsB.map { it.body })
        assertEquals(9_999_999_999_999L, msgsB[0].expiresAtMs)

        awaitCondition(message = "ChatsViewModel should clear pendingPreview after drain") {
            val rows = (chatsVm.conversationsState.value as? UiState.Success)?.data.orEmpty()
            rows.all { it.pendingPreview == null }
        }
    }

    @Test
    fun `no duplicate messages on optimistic snapshot dropped ACK and concurrent retries`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val aliceDb = newUserDb()
        val aliceNet = FakeConnectivity(false)
        val convId = aliceGw.getOrCreateDirectConversation("bob").getOrThrow()

        val aliceSync = newSyncManager("alice", "Alice", aliceGw, aliceDb, aliceNet, backgroundScope)
        aliceSync.start()
        val (aliceVm, _) = createConversationVm(aliceGw, aliceDb, aliceSync, "alice", convId, "Alice")
        backgroundScope.launch { aliceVm.messagesState.collect {} }
        backgroundScope.launch { aliceVm.pendingMessages.collect {} }
        backgroundScope.launch { aliceVm.visiblePendingMessages.collect {} }
        drain()

        // Part 1: Optimistic pendingWrite snapshot hides duplicate Room bubble, keeps Room row until confirmed
        val msgId = aliceSync.enqueueAndSend(convId, listOf("alice", "bob"), "Optimistic")
        drain()
        assertEquals(listOf(msgId), aliceVm.visiblePendingMessages.value.map { it.messageId })

        broker.emitOptimisticMessage(
            convId,
            Message(id = msgId, conversationId = convId, senderId = "alice", senderName = "Alice", body = "Optimistic", memberUids = listOf("alice", "bob"), createdAt = broker.nextTimestamp())
        )
        awaitCondition(message = "visiblePendingMessages must hide optimistic ID so rendered count is 1") {
            val remote = (aliceVm.messagesState.value as? UiState.Success)?.data.orEmpty()
            remote.count { it.id == msgId } == 1 && aliceVm.visiblePendingMessages.value.none { it.messageId == msgId }
        }
        // Room row is still retained while pendingWrite == true
        assertNotNull(aliceDb.pendingMessageDao().getById(msgId))

        // Once server confirms (!pendingWrite), Room row is deleted
        broker.confirmOptimisticMessage(convId, msgId)
        awaitCondition(message = "Room row should be removed once server confirms !pendingWrite") {
            aliceDb.pendingMessageDao().getById(msgId) == null
        }

        // Part 2: Dropped ACK after server commit (before realtime stream catches up) + concurrent retries
        aliceNet.setOnline(true)
        drain()
        broker.suppressMessageStreamForUid = "alice"
        broker.dropNextAckAfterCommit.set(1)
        val ackDropId = aliceSync.enqueueAndSend(convId, listOf("alice", "bob"), "AckDropped")
        awaitCondition(
            advanceAll = false,
            message = "First attempt should fail locally after server commit",
            detail = {
                "attempts=${broker.sendAttempts.get()} row=${aliceDb.pendingMessageDao().getById(ackDropId)}"
            }
        ) {
            aliceDb.pendingMessageDao().getById(ackDropId)?.status == PendingMessageStatus.FAILED
        }
        // Fire concurrent flushNow + retryMessage while stream is still suppressed
        awaitAll(
            async { aliceSync.flushNow() },
            async { aliceSync.retryMessage(ackDropId) },
            async { aliceSync.flushNow() }
        )
        broker.suppressMessageStreamForUid = null
        drain()

        assertNull(aliceDb.pendingMessageDao().getById(ackDropId))
        val stored = broker.allMessages(convId).filter { it.body == "AckDropped" }
        assertEquals(1, stored.size)
        assertEquals(ackDropId, stored.single().id)
    }

    @Test
    fun `backoff retries transient failures refreshes stale memberUids marks removal permanent and handles null conversation`() = runTest(testDispatcher) {
        val broker = InMemoryMessagingBroker()
        val aliceGw = BrokerGateway("alice", broker)
        val bobGw = BrokerGateway("bob", broker)
        val aliceDb = newUserDb()
        val aliceNet = FakeConnectivity(false)

        val groupId = bobGw.createGroupConversation("Team", "", listOf("alice"), "Bob").getOrThrow()
        val aliceSync = newSyncManager(
            uid = "alice",
            name = "Alice",
            gateway = aliceGw,
            db = aliceDb,
            connectivity = aliceNet,
            scope = backgroundScope,
            backoffDelaysMs = listOf(100L, 250L)
        )
        aliceSync.start()
        drain(advanceAll = false)

        // 1. Null conversation while loading -> queued safely with empty memberUidsCsv and sent once fresh fetched
        broker.delayObserveConvForUid = "alice"
        val (aliceVm, _) = createConversationVm(aliceGw, aliceDb, aliceSync, "alice", groupId, "Alice")
        backgroundScope.launch { aliceVm.conversation.collect {} }
        drain(advanceAll = false)
        assertNull(aliceVm.conversation.value)

        aliceVm.onComposerChanged("BeforeLoaded", sendTypingEnabled = false)
        aliceVm.sendCurrentText()
        drain(advanceAll = false)
        val queuedNullConv = aliceDb.pendingMessageDao().getAllForUser("alice").single()
        assertEquals("", queuedNullConv.memberUidsCsv)
        broker.delayObserveConvForUid = null

        // 2. Stale memberUids: queue with [alice, bob], Bob adds Carol while Alice is offline
        val staleId = aliceSync.enqueueAndSend(groupId, listOf("alice", "bob"), "AfterCarolJoined")
        bobGw.updateGroupMembership(groupId, listOf("alice", "bob", "carol"), listOf("bob"), emptyList()).getOrThrow()

        // 3. Transient timeout on first attempt -> FIFO blocks second, backoff retries and succeeds
        broker.failNextSends.set(1)
        aliceNet.setOnline(true)
        advanceTimeBy(10L)
        drain(advanceAll = false)

        assertEquals(PendingMessageStatus.FAILED, aliceDb.pendingMessageDao().getById(queuedNullConv.messageId)?.status)
        assertEquals(PendingMessageStatus.QUEUED, aliceDb.pendingMessageDao().getById(staleId)?.status)

        // Advance past 100ms backoff delay
        advanceTimeBy(120L)
        drain()
        assertTrue(aliceDb.pendingMessageDao().getAllForUser("alice").isEmpty())
        val groupMsgs = broker.allMessages(groupId)
        assertEquals(listOf("BeforeLoaded", "AfterCarolJoined"), groupMsgs.map { it.body })
        assertEquals(setOf("alice", "bob", "carol"), groupMsgs.last().memberUids.toSet())

        // 4. Permanent failure when removed from group while offline
        aliceNet.setOnline(false)
        drain(advanceAll = false)
        val removedMsgId = aliceSync.enqueueAndSend(groupId, listOf("alice", "bob", "carol"), "AfterRemoved")
        bobGw.updateGroupMembership(groupId, listOf("bob", "carol"), listOf("bob"), emptyList()).getOrThrow()

        val attemptsBefore = broker.sendAttempts.get()
        aliceNet.setOnline(true)
        drain()
        val permRow = aliceDb.pendingMessageDao().getById(removedMsgId)
        assertNotNull(permRow)
        assertEquals(
            "attemptsBefore=$attemptsBefore attemptsAfter=${broker.sendAttempts.get()} online=${aliceNet.isCurrentlyOnline()} row=$permRow",
            PendingMessageStatus.PERMANENT_FAILED,
            permRow?.status
        )
        val attemptsAfterFirst = broker.sendAttempts.get()
        assertEquals(attemptsBefore + 1, attemptsAfterFirst)

        // Subsequent reconnect and manual retry must NOT re-attempt a permanent failure
        aliceNet.setOnline(false)
        drain()
        aliceNet.setOnline(true)
        aliceSync.retryMessage(removedMsgId)
        drain()
        assertEquals(attemptsAfterFirst, broker.sendAttempts.get())
    }
}
