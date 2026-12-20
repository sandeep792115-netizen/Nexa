package com.example.nexa.data.messaging

import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.security.ConnectivityStateProvider
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.compareTimestamps
import com.google.firebase.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * App-wide delivery receipt tracker for an authenticated user.
 *
 * Marks incoming messages as delivered (without sending read receipts) as soon as
 * a conversation's latest message reaches this device while online — even when the
 * user is viewing the Chats list or another tab.
 */
class MessageDeliveryTracker(
    private val uid: String,
    private val gateway: MessagingGateway,
    private val connectivity: ConnectivityStateProvider,
    private val scope: CoroutineScope
) {
    private val stateMutex = Mutex()
    private val lastAckedAt = HashMap<String, Timestamp>()
    private val latestSeenAt = HashMap<String, Timestamp>()
    private val inFlightConversations = HashSet<String>()
    private var trackerJob: Job? = null

    fun start() {
        if (trackerJob?.isActive == true) return
        trackerJob = scope.launch {
            combine(
                gateway.observeConversations(uid).catch { err ->
                    unwrapFirestoreErrorOrRethrow(err)
                    emit(emptyList())
                },
                connectivity.onlineFlow.catch { emit(connectivity.isCurrentlyOnline()) }
            ) { conversations, online ->
                if (online) conversations else emptyList()
            }.collect { conversations ->
                if (conversations.isEmpty()) return@collect
                for (conv in conversations) {
                    val lastAt = conv.lastMessageAt ?: continue
                    if (conv.lastMessageSenderId.isBlank() || conv.lastMessageSenderId == uid) continue
                    val shouldStart = stateMutex.withLock {
                        val prevSeen = latestSeenAt[conv.id]
                        if (prevSeen == null || compareTimestamps(lastAt, prevSeen) > 0) {
                            latestSeenAt[conv.id] = lastAt
                        }
                        val prevAcked = lastAckedAt[conv.id]
                        if (conv.id in inFlightConversations) false
                        else if (prevAcked != null && compareTimestamps(latestSeenAt[conv.id], prevAcked) <= 0) false
                        else {
                            inFlightConversations.add(conv.id)
                            true
                        }
                    }
                    if (shouldStart) {
                        scope.launch { acknowledgeConversation(conv.id) }
                    }
                }
            }
        }
    }

    fun stop() {
        trackerJob?.cancel()
    }

    private suspend fun acknowledgeConversation(conversationId: String) {
        try {
            while (connectivity.isCurrentlyOnline()) {
                val targetWatermark = stateMutex.withLock {
                    val seen = latestSeenAt[conversationId]
                    val acked = lastAckedAt[conversationId]
                    if (seen == null || (acked != null && compareTimestamps(seen, acked) <= 0)) {
                        inFlightConversations.remove(conversationId)
                        return
                    }
                    seen
                }
                val undelivered = gateway.fetchUndeliveredIncomingIds(conversationId, uid, limit = 50L)
                val ok = if (undelivered.isEmpty()) {
                    true
                } else {
                    gateway.markMessagesDelivered(conversationId, undelivered).isSuccess
                }
                if (ok) {
                    stateMutex.withLock {
                        val current = lastAckedAt[conversationId]
                        if (current == null || compareTimestamps(targetWatermark, current) > 0) {
                            lastAckedAt[conversationId] = targetWatermark
                        }
                    }
                } else {
                    // Leave watermark unchanged so the next online snapshot retries delivery ACK.
                    break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Leave watermark unchanged so the next online snapshot retries delivery ACK.
        } finally {
            stateMutex.withLock {
                inFlightConversations.remove(conversationId)
            }
        }
    }
}
