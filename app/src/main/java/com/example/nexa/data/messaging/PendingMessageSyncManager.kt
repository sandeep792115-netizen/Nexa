package com.example.nexa.data.messaging

import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.database.PendingMessageDao
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.security.ConnectivityStateProvider
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PendingMessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * Write-ahead FIFO outbox manager for text messages.
 *
 * Scoped to a signed-in user session so queued messages drain across all conversations
 * on startup, on connectivity restoration, and after navigating away from a chat.
 * Guarded by a [Mutex] so concurrent triggers never send duplicates or reorder messages
 * within the same conversation.
 */
class PendingMessageSyncManager(
    private val uid: String,
    private val senderNameProvider: () -> String,
    private val gateway: MessagingGateway,
    private val pendingDao: PendingMessageDao,
    private val connectivity: ConnectivityStateProvider,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val backoffDelaysMs: List<Long> = listOf(2_000L, 5_000L, 12_000L)
) {
    private val flushMutex = Mutex()
    private val seqCounter = AtomicLong(0L)
    private var backoffJob: Job? = null
    private var observerJob: Job? = null
    private val maxAutoAttempts: Int get() = backoffDelaysMs.size + 1

    fun start() {
        if (observerJob?.isActive == true) return
        observerJob = scope.launch {
            runCatching { pendingDao.resetStuckSending(uid) }
            connectivity.onlineFlow
                .catch { emit(connectivity.isCurrentlyOnline()) }
                .collect { online ->
                    if (online) {
                        backoffJob?.cancel()
                        runCatching { pendingDao.resetTransientRetryCounts(uid) }
                        flushNow()
                    } else {
                        backoffJob?.cancel()
                    }
                }
        }
    }

    fun stop() {
        backoffJob?.cancel()
        observerJob?.cancel()
    }

    suspend fun enqueueAndSend(
        conversationId: String,
        memberUids: List<String>,
        body: String,
        replyToId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null,
        scheduledForMs: Long? = null
    ): String {
        val nowMs = clockMs()
        val seq = seqCounter.incrementAndGet()
        val messageId = Validators.generateSortableMessageId(nowMs, seq)
        val online = connectivity.isCurrentlyOnline()
        val entity = PendingMessageEntity(
            messageId = messageId,
            ownerUid = uid,
            conversationId = conversationId,
            body = body,
            replyToId = replyToId,
            replyToPreview = replyToPreview?.take(200),
            failedReason = if (online) null else "Waiting for connection",
            createdAtMs = nowMs,
            status = PendingMessageStatus.QUEUED,
            retryCount = 0,
            clientSeq = seq,
            expiresAtMs = expiresAtMs,
            scheduledForMs = scheduledForMs,
            memberUidsCsv = memberUids.distinct().joinToString(",")
        )
        pendingDao.upsert(entity)
        if (online) {
            requestFlush()
        }
        return messageId
    }

    fun requestFlush() {
        if (!connectivity.isCurrentlyOnline()) return
        scope.launch { flushNow() }
    }

    suspend fun retryMessage(messageId: String) {
        val ready = flushMutex.withLock {
            val entity = pendingDao.getById(messageId) ?: return
            if (entity.ownerUid != uid) return
            if (entity.status == PendingMessageStatus.PERMANENT_FAILED) return
            pendingDao.updateStatus(messageId, PendingMessageStatus.QUEUED, null, 0)
            true
        }
        if (ready && connectivity.isCurrentlyOnline()) {
            flushNow()
        }
    }

    /**
     * Deletes any local pending row whose message has been confirmed committed by the server.
     * Rows still marked `pendingWrite = true` are kept in Room until server confirmation
     * (the UI suppresses duplicate rendering via `filterUnconfirmedPendingMessages`).
     */
    suspend fun onRemoteMessagesObserved(messages: List<Message>) {
        if (messages.isEmpty()) return
        val confirmedIds = messages.mapNotNullTo(HashSet()) { msg ->
            if (!msg.pendingWrite) msg.id else null
        }
        if (confirmedIds.isEmpty()) return
        val localPending = runCatching { pendingDao.getAllForUser(uid) }.getOrDefault(emptyList())
        for (item in localPending) {
            if (item.messageId in confirmedIds) {
                runCatching { pendingDao.deleteById(item.messageId) }
            }
        }
    }

    suspend fun flushNow() {
        var nextBackoffDelayMs: Long? = null
        flushMutex.withLock {
            if (!connectivity.isCurrentlyOnline()) return
            val attempted = HashSet<String>()
            val blockedConversations = HashSet<String>()

            while (connectivity.isCurrentlyOnline()) {
                val snapshot = runCatching { pendingDao.getAllForUser(uid) }.getOrDefault(emptyList())
                val next = snapshot.firstOrNull { item ->
                    item.messageId !in attempted &&
                        item.conversationId !in blockedConversations &&
                        isAutoEligible(item)
                } ?: break

                attempted.add(next.messageId)

                val resolvedMembers = resolveMembers(next)
                if (resolvedMembers == null) {
                    if (!connectivity.isCurrentlyOnline()) {
                        pendingDao.updateStatus(next.messageId, PendingMessageStatus.QUEUED, "Waiting for connection", next.retryCount)
                        break
                    }
                    val nextRetry = next.retryCount + 1
                    pendingDao.updateStatus(
                        next.messageId,
                        PendingMessageStatus.FAILED,
                        "Conversation unavailable — tap to retry",
                        nextRetry
                    )
                    blockedConversations.add(next.conversationId)
                    nextBackoffDelayMs = minDelay(nextBackoffDelayMs, delayForRetry(nextRetry))
                    continue
                }

                if (uid !in resolvedMembers) {
                    pendingDao.updateStatus(
                        next.messageId,
                        PendingMessageStatus.PERMANENT_FAILED,
                        "You are no longer a member of this conversation.",
                        next.retryCount + 1
                    )
                    continue
                }

                // Re-check row still exists in case user discarded it while waiting for the lock
                if (pendingDao.getById(next.messageId) == null) continue

                pendingDao.updateStatus(next.messageId, PendingMessageStatus.SENDING, null, next.retryCount)

                val result = try {
                    gateway.sendMessage(
                        conversationId = next.conversationId,
                        senderName = senderNameProvider().ifBlank { "Member" },
                        memberUids = resolvedMembers,
                        body = next.body,
                        type = "text",
                        messageId = next.messageId,
                        replyToId = next.replyToId,
                        replyToPreview = next.replyToPreview,
                        expiresAtMs = next.expiresAtMs,
                        scheduledForMs = next.scheduledForMs,
                        clientCreatedAtMs = next.createdAtMs,
                        clientSeq = next.clientSeq
                    )
                } catch (e: TimeoutCancellationException) {
                    Result.failure(e)
                } catch (e: CancellationException) {
                    runCatching {
                        pendingDao.updateStatus(next.messageId, PendingMessageStatus.QUEUED, null, next.retryCount)
                    }
                    throw e
                }

                result.onSuccess {
                    runCatching { pendingDao.deleteById(next.messageId) }
                }.onFailure { err ->
                    when {
                        err is PermanentSendException || err is IllegalArgumentException -> {
                            pendingDao.updateStatus(
                                next.messageId,
                                PendingMessageStatus.PERMANENT_FAILED,
                                err.message?.takeIf { it.isNotBlank() } ?: "Message could not be sent.",
                                next.retryCount + 1
                            )
                        }
                        !connectivity.isCurrentlyOnline() -> {
                            pendingDao.updateStatus(
                                next.messageId,
                                PendingMessageStatus.QUEUED,
                                "Waiting for connection",
                                next.retryCount
                            )
                            blockedConversations.add(next.conversationId)
                        }
                        else -> {
                            val nextRetry = next.retryCount + 1
                            val reason = friendlyErrorMessage(err, "Failed to send — tap to retry")
                            pendingDao.updateStatus(
                                next.messageId,
                                PendingMessageStatus.FAILED,
                                reason,
                                nextRetry
                            )
                            // Preserve FIFO ordering inside the failing conversation
                            blockedConversations.add(next.conversationId)
                            nextBackoffDelayMs = minDelay(nextBackoffDelayMs, delayForRetry(nextRetry))
                        }
                    }
                }
            }
        }

        val delayMs = nextBackoffDelayMs
        if (delayMs != null && connectivity.isCurrentlyOnline()) {
            backoffJob?.cancel()
            backoffJob = scope.launch {
                delay(delayMs)
                if (connectivity.isCurrentlyOnline()) {
                    flushNow()
                }
            }
        }
    }

    private suspend fun resolveMembers(item: PendingMessageEntity): List<String>? {
        val cached = item.parsedMemberUids()
        if (cached.isNotEmpty()) return cached
        val fresh = runCatching { gateway.getConversationFresh(item.conversationId) }.getOrNull()
        return fresh?.memberUids?.takeIf { it.isNotEmpty() }
    }

    private fun isAutoEligible(item: PendingMessageEntity): Boolean = when (item.status) {
        PendingMessageStatus.QUEUED -> true
        PendingMessageStatus.FAILED -> item.retryCount < maxAutoAttempts
        else -> false
    }

    private fun delayForRetry(nextRetry: Int): Long? {
        if (nextRetry >= maxAutoAttempts || backoffDelaysMs.isEmpty()) return null
        val index = (nextRetry - 1).coerceIn(0, backoffDelaysMs.lastIndex)
        return backoffDelaysMs[index]
    }

    private fun minDelay(current: Long?, candidate: Long?): Long? = when {
        current == null -> candidate
        candidate == null -> current
        else -> minOf(current, candidate)
    }
}
