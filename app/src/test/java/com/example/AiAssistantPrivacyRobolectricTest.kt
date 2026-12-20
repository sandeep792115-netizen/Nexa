package com.example

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.nexa.core.common.UiState
import com.example.nexa.core.crypto.E2eeDecryptionStatus
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.core.security.ConnectivityStateProvider
import com.example.nexa.data.ai.AiTurn
import com.example.nexa.data.ai.NexaAiService
import com.example.nexa.data.ai.friendlyAiErrorMessage
import com.example.nexa.data.ai.normalizeAiAudioMime
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.data.messaging.PendingMessageSyncManager
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.TypingStatus
import com.example.nexa.feature.assistant.AiAssistantViewModel
import com.example.nexa.feature.assistant.AssistantToolMode
import com.example.nexa.feature.assistant.PendingAssistantAudio
import com.example.nexa.feature.conversation.AiChatTask
import com.example.nexa.feature.conversation.ConversationViewModel
import com.google.firebase.Timestamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class AiAssistantPrivacyRobolectricTest {

    private val testDispatcher = StandardTestDispatcher()
    private val openDbs = mutableListOf<NexaDatabase>()
    private val openStores = mutableListOf<ViewModelStore>()
    private val openScopes = mutableListOf<CoroutineScope>()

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

    private fun newDb(): NexaDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
    }

    private fun newConversationVm(
        messaging: FakeMessagingGateway,
        aiService: FakeNexaAiService,
        aiEnabled: () -> Boolean
    ): ConversationViewModel {
        val db = newDb()
        val scope = CoroutineScope(SupervisorJob() + testDispatcher).also { openScopes.add(it) }
        val syncManager = PendingMessageSyncManager(
            uid = "alice",
            senderNameProvider = { "Alice" },
            gateway = messaging,
            pendingDao = db.pendingMessageDao(),
            connectivity = object : ConnectivityStateProvider {
                override val onlineFlow: Flow<Boolean> = flowOf(true)
                override fun isCurrentlyOnline(): Boolean = true
            },
            scope = scope
        )
        return ConversationViewModel(
            messaging = messaging,
            draftDao = db.draftDao(),
            pendingDao = db.pendingMessageDao(),
            localMediaDao = db.localMediaDao(),
            syncManager = syncManager,
            container = null,
            currentUserId = "alice",
            conversationId = "dm_alice_bob",
            currentUserName = "Alice",
            mediaUploadDao = db.mediaUploadDao(),
            aiService = aiService,
            aiEnabledProvider = { aiEnabled() }
        ).also { vm ->
            val store = ViewModelStore().also { openStores.add(it) }
            store.put("conv", vm)
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.awaitMessagesLoaded(vm: ConversationViewModel) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (vm.messagesState.value !is UiState.Success && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            if (vm.messagesState.value is UiState.Success) return
            Thread.sleep(15L)
        }
        advanceUntilIdle()
    }

    private suspend fun kotlinx.coroutines.test.TestScope.awaitSent(messaging: FakeMessagingGateway, body: String) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (body !in messaging.sentBodies && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            if (body in messaging.sentBodies) return
            Thread.sleep(15L)
        }
        advanceUntilIdle()
    }

    @Test
    fun noPrivateContentSentUntilExplicitApprovalAndDismissCancelsCleanly() = runTest(testDispatcher) {
        val messaging = FakeMessagingGateway(
            initialMessages = listOf(
                textMsg("m1", "alice", "Meet me at alice@example.com or 555-123-4567"),
                textMsg("m2", "bob", "Sounds good, see you at 5pm!")
            )
        )
        val ai = FakeNexaAiService()
        val vm = newConversationVm(messaging, ai) { true }
        val collector = backgroundScope.launch { vm.messagesState.collect {} }
        awaitMessagesLoaded(vm)

        vm.requestAiTask(AiChatTask.SUMMARIZE)
        val consent = vm.aiConsent.value
        assertNotNull(consent)
        assertEquals(0, ai.totalCalls.get())
        assertTrue(consent!!.previewText.contains("Speaker 1"))
        assertTrue(consent.previewText.contains("Speaker 2"))
        assertFalse(consent.previewText.contains("alice@example.com"))
        assertFalse(consent.previewText.contains("555-123-4567"))

        // Dismiss leaves AI call count at zero.
        vm.dismissAiConsent()
        advanceUntilIdle()
        assertNull(vm.aiConsent.value)
        assertEquals(0, ai.totalCalls.get())

        // Request smart replies and explicitly approve.
        vm.requestAiTask(AiChatTask.SMART_REPLIES)
        assertNotNull(vm.aiConsent.value)
        assertEquals(0, ai.totalCalls.get())

        vm.approveAiConsent()
        advanceUntilIdle()
        assertEquals(1, ai.smartReplyCalls.get())
        assertEquals(listOf("Sounds great!", "On my way", "Let's confirm later"), vm.smartReplies.value)
        collector.cancel()
    }

    @Test
    fun summarizeExcludesDeletedMediaAndUndecryptableMessages() = runTest(testDispatcher) {
        val messaging = FakeMessagingGateway(
            initialMessages = listOf(
                textMsg("m1", "alice", "Hello team"),
                textMsg("m2", "bob", "Secret deleted message").copy(deletedForEveryone = true),
                textMsg("m3", "bob", "Photo caption").copy(type = "image"),
                textMsg("m4", "bob", "Unreadable ciphertext").copy(e2eeStatus = E2eeDecryptionStatus.FAILED),
                textMsg("m5", "carol", "Let's ship on Friday")
            )
        )
        val ai = FakeNexaAiService()
        val vm = newConversationVm(messaging, ai) { true }
        val collector = backgroundScope.launch { vm.messagesState.collect {} }
        awaitMessagesLoaded(vm)

        vm.requestAiTask(AiChatTask.SUMMARIZE)
        val consent = vm.aiConsent.value
        assertNotNull(consent)
        assertEquals(2, consent!!.includedMessageCount)
        assertEquals(1, consent.skippedMediaCount)
        assertEquals(1, consent.skippedUndecryptableCount)
        assertTrue(consent.previewText.contains("Hello team"))
        assertTrue(consent.previewText.contains("Let's ship on Friday"))
        assertFalse(consent.previewText.contains("Secret deleted message"))
        assertFalse(consent.previewText.contains("Photo caption"))
        assertFalse(consent.previewText.contains("Unreadable ciphertext"))
        collector.cancel()
    }

    @Test
    fun disablingAiBlocksEvenPendingConsentAndOrdinaryMessagingStillWorksOnAiFailure() = runTest(testDispatcher) {
        var enabled = true
        val messaging = FakeMessagingGateway()
        val ai = FakeNexaAiService(
            textTaskResult = Result.failure(IllegalStateException("App Check token invalid (403)"))
        )
        val vm = newConversationVm(messaging, ai) { enabled }
        val convCollector = backgroundScope.launch { vm.conversation.collect {} }
        val collector = backgroundScope.launch { vm.messagesState.collect {} }
        awaitMessagesLoaded(vm)

        // Stage consent while enabled, then disable AI before approving.
        vm.requestAiTask(AiChatTask.GRAMMAR, targetText = "Helo world", aiEnabledHint = true)
        assertNotNull(vm.aiConsent.value)
        enabled = false
        vm.approveAiConsent()
        advanceUntilIdle()
        assertEquals(0, ai.totalCalls.get())
        assertEquals("AI Assistant is turned off in Settings.", vm.feedback.value)

        // Ordinary messaging works even when AI is turned off.
        vm.onComposerChanged("Regular chat message", sendTypingEnabled = false)
        vm.sendCurrentText()
        awaitSent(messaging, "Regular chat message")
        assertTrue(messaging.sentBodies.contains("Regular chat message"))

        // Even when AI is enabled and fails with App Check error, messaging still succeeds.
        enabled = true
        vm.requestAiTask(AiChatTask.TRANSLATE, targetText = "Good morning", targetLanguage = "French", aiEnabledHint = true)
        vm.approveAiConsent()
        advanceUntilIdle()
        assertEquals(1, ai.textTaskCalls.get())
        assertTrue(vm.aiError.value.orEmpty().contains("App Check"))
        assertTrue(vm.aiError.value.orEmpty().contains("unaffected"))

        vm.onComposerChanged("Still works without AI", sendTypingEnabled = false)
        vm.sendCurrentText()
        awaitSent(messaging, "Still works without AI")
        assertTrue(messaging.sentBodies.contains("Still works without AI"))
        assertTrue(vm.messagesState.value is UiState.Success)
        convCollector.cancel()
        collector.cancel()
    }

    @Test
    fun audioTranscriptionUsesDedicatedTaskNormalizedMimeAndDisclosure() = runTest(testDispatcher) {
        val tempAudio = File.createTempFile("voice_test_", ".m4a").apply {
            writeBytes(ByteArray(128) { 0x11 })
            deleteOnExit()
        }
        val messaging = FakeMessagingGateway()
        val ai = FakeNexaAiService()
        val vm = newConversationVm(messaging, ai) { true }
        advanceUntilIdle()

        vm.requestAudioTranscription(tempAudio, durationLabel = "0:08", mimeType = "audio/m4a", aiEnabledHint = true)
        val consent = vm.aiConsent.value
        assertNotNull(consent)
        assertEquals(AiChatTask.TRANSCRIBE_AUDIO, consent!!.task)
        assertEquals("audio/mp4", consent.audioMimeType)
        assertTrue(consent.previewText.contains("Gemini on Google servers"))
        assertEquals(0, ai.transcribeCalls.get())

        vm.approveAiConsent()
        advanceUntilIdle()
        assertEquals(1, ai.transcribeCalls.get())
        assertEquals("audio/mp4", ai.lastTranscribedMime)
        assertEquals("Voice transcript", vm.aiOutputTitle.value)
        assertEquals("Hello from voice note", vm.aiOutputText.value)
        tempAudio.delete()
    }

    @Test
    fun translatePreservesTargetLanguageAndDoesNotOverwriteComposerWithoutInsert() = runTest(testDispatcher) {
        val messaging = FakeMessagingGateway()
        val ai = FakeNexaAiService(textTaskResult = Result.success("こんにちは"))
        val vm = newConversationVm(messaging, ai) { true }
        advanceUntilIdle()

        vm.onComposerChanged("Hello", sendTypingEnabled = false)
        vm.requestAiTask(AiChatTask.TRANSLATE, targetLanguage = "Japanese", aiEnabledHint = true)
        val consent = vm.aiConsent.value
        assertNotNull(consent)
        assertEquals("Japanese", consent!!.targetLanguage)
        assertEquals("Translate to Japanese", consent.task.effectiveLabel(consent.targetLanguage))

        vm.approveAiConsent()
        advanceUntilIdle()
        assertTrue(ai.lastTextPrompt.orEmpty().contains("Japanese"))
        assertEquals("Hello", vm.composerText.value) // not silently overwritten
        assertEquals("Translate to Japanese", vm.aiOutputTitle.value)
        assertEquals("こんにちは", vm.aiOutputText.value)

        vm.insertAiOutputIntoComposer()
        assertEquals("こんにちは", vm.composerText.value)
        assertNull(vm.aiOutputText.value)
    }

    @Test
    fun assistantViewModelAudioConsentDeletesTempFileAndFormatsModes() = runTest(testDispatcher) {
        val ai = FakeNexaAiService()
        val vm = AiAssistantViewModel(ai)
        val store = ViewModelStore().also { openStores.add(it) }
        store.put("assistant", vm)

        val formatted = vm.formatPromptForMode("I am late", AssistantToolMode.TRANSLATE, "German")
        assertTrue(formatted.contains("German"))
        assertTrue(formatted.contains("I am late"))

        // Disabled AI refuses send.
        vm.send("Test prompt", aiEnabled = false)
        advanceUntilIdle()
        assertEquals(0, ai.totalCalls.get())

        // Staged audio is not sent before approval and is deleted after transcription.
        val tempFile = File.createTempFile("assistant_audio_", ".mp3").apply {
            writeBytes(ByteArray(64) { 0x22 })
        }
        vm.stageAudioForConsent(
            PendingAssistantAudio(tempFile, "clip.mp3", "audio/mpeg", 64L),
            aiEnabled = true
        )
        assertEquals(0, ai.transcribeCalls.get())
        assertTrue(tempFile.exists())

        vm.approveAudioTranscription(aiEnabled = true)
        advanceUntilIdle()
        assertEquals(1, ai.transcribeCalls.get())
        assertEquals("audio/mpeg", ai.lastTranscribedMime)
        assertFalse(tempFile.exists())
        assertEquals("Hello from voice note", vm.turns.value.last().text)
    }

    @Test
    fun mimeNormalizationAndFriendlyErrorsBehaveSafely() {
        assertEquals("audio/mp4", normalizeAiAudioMime("audio/m4a", "note.m4a"))
        assertEquals("audio/mpeg", normalizeAiAudioMime("audio/mp3", "clip.mp3"))
        assertEquals("audio/ogg", normalizeAiAudioMime(null, "memo.opus"))
        assertNull(normalizeAiAudioMime("application/pdf", "doc.pdf"))
        assertTrue(friendlyAiErrorMessage(IllegalStateException("App Check failed"), "err").contains("App Check"))
        assertTrue(friendlyAiErrorMessage(IllegalStateException("429 quota exceeded"), "err").contains("quota"))
        assertTrue(friendlyAiErrorMessage(IllegalStateException("network offline"), "err").contains("offline"))
    }

    private fun textMsg(id: String, senderId: String, body: String): Message = Message(
        id = id,
        conversationId = "dm_alice_bob",
        senderId = senderId,
        senderName = senderId.replaceFirstChar { it.uppercase() },
        type = "text",
        body = body,
        clientCreatedAtMs = 1_000L,
        createdAt = Timestamp(10, 0),
        e2eeStatus = E2eeDecryptionStatus.DECRYPTED
    )

    private class FakeNexaAiService(
        private val chatResult: Result<String> = Result.success("Assistant reply"),
        private val textTaskResult: Result<String> = Result.success("Processed text"),
        private val smartReplyResult: Result<List<String>> = Result.success(
            listOf("Sounds great!", "On my way", "Let's confirm later")
        ),
        private val transcribeResult: Result<String> = Result.success("Hello from voice note")
    ) : NexaAiService {
        val totalCalls = AtomicInteger(0)
        val chatCalls = AtomicInteger(0)
        val textTaskCalls = AtomicInteger(0)
        val smartReplyCalls = AtomicInteger(0)
        val transcribeCalls = AtomicInteger(0)
        var lastTextPrompt: String? = null
        var lastTranscribedMime: String? = null

        override suspend fun streamChatReply(
            history: List<AiTurn>,
            prompt: String,
            onChunk: (String) -> Unit
        ): Result<String> {
            totalCalls.incrementAndGet()
            chatCalls.incrementAndGet()
            chatResult.getOrNull()?.let { onChunk(it) }
            return chatResult
        }

        override suspend fun streamTextTask(prompt: String, onChunk: (String) -> Unit): Result<String> {
            totalCalls.incrementAndGet()
            textTaskCalls.incrementAndGet()
            lastTextPrompt = prompt
            textTaskResult.getOrNull()?.let { onChunk(it) }
            return textTaskResult
        }

        override suspend fun generateSmartReplies(sanitizedContext: String): Result<List<String>> {
            totalCalls.incrementAndGet()
            smartReplyCalls.incrementAndGet()
            return smartReplyResult
        }

        override suspend fun transcribeVoiceNote(
            audioFile: File,
            mimeType: String,
            onChunk: (String) -> Unit
        ): Result<String> {
            totalCalls.incrementAndGet()
            transcribeCalls.incrementAndGet()
            lastTranscribedMime = mimeType
            transcribeResult.getOrNull()?.let { onChunk(it) }
            return transcribeResult
        }
    }

    private class FakeMessagingGateway(
        initialMessages: List<Message> = emptyList()
    ) : MessagingGateway {
        private val convFlow = MutableStateFlow<Conversation?>(
            Conversation(
                id = "dm_alice_bob",
                type = "direct",
                memberUids = listOf("alice", "bob")
            )
        )
        private val msgsFlow = MutableStateFlow(initialMessages)
        val sentBodies = mutableListOf<String>()

        override fun observeConversations(uid: String): Flow<List<Conversation>> = flowOf(listOfNotNull(convFlow.value))
        override fun observeConversation(conversationId: String, uid: String): Flow<Conversation?> = convFlow
        override fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> = flowOf(emptyMap())
        override fun observeMessages(conversationId: String, uid: String, limit: Long): Flow<List<Message>> = msgsFlow
        override fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>> = flowOf(emptyList())
        override suspend fun getConversationFresh(conversationId: String): Conversation? = convFlow.value
        override suspend fun getOrCreateDirectConversation(otherUid: String): Result<String> = Result.success("dm_alice_bob")
        override suspend fun getOrCreateSavedConversation(): Result<String> = Result.success("saved_alice")
        override suspend fun createGroupConversation(
            title: String,
            description: String,
            initialMemberUids: List<String>,
            creatorName: String,
            communityId: String?
        ): Result<String> = Result.success("grp_1")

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
            sentBodies.add(body)
            val newMsg = Message(
                id = messageId,
                conversationId = conversationId,
                senderId = "alice",
                senderName = senderName,
                type = type,
                body = body,
                clientCreatedAtMs = clientCreatedAtMs,
                createdAt = Timestamp.now(),
                e2eeStatus = E2eeDecryptionStatus.DECRYPTED
            )
            msgsFlow.value = msgsFlow.value + newMsg
            return Result.success(messageId)
        }

        override suspend fun editMessage(conversationId: String, message: Message, newBody: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMessageForEveryone(conversationId: String, messageId: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMessageForMe(conversationId: String, message: Message): Result<Unit> = Result.success(Unit)
        override suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit> = Result.success(Unit)
        override suspend fun togglePinMessage(conversationId: String, message: Message): Result<Unit> = Result.success(Unit)
        override suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int): Result<Unit> = Result.success(Unit)
        override suspend fun fetchUndeliveredIncomingIds(conversationId: String, uid: String, limit: Long): List<String> = emptyList()
        override suspend fun markMessagesDelivered(conversationId: String, messageIds: List<String>): Result<Unit> = Result.success(Unit)
        override suspend fun markMessagesRead(conversationId: String, messageIds: List<String>, sendReadReceipts: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun setTyping(conversationId: String, displayName: String, memberUids: List<String>, typing: Boolean) {}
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
        ): Result<Unit> = Result.success(Unit)
        override suspend fun updateGroupDetails(
            conversationId: String,
            title: String,
            description: String,
            announcement: String?,
            disappearingSeconds: Long
        ): Result<Unit> = Result.success(Unit)
        override suspend fun updateDisappearingTimer(conversationId: String, seconds: Long): Result<Unit> = Result.success(Unit)
        override suspend fun updateGroupMembership(
            conversationId: String,
            memberUids: List<String>,
            adminUids: List<String>,
            moderatorUids: List<String>
        ): Result<Unit> = Result.success(Unit)
        override suspend fun leaveGroup(conversation: Conversation): Result<Unit> = Result.success(Unit)
        override suspend fun createGroupInvite(conversation: Conversation): Result<String> = Result.success("INVITE123")
        override suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String): Result<String> = Result.success("grp_1")
        override fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>> = flowOf(emptyList())
        override suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun searchMessagesInConversations(
            conversations: List<Conversation>,
            uid: String,
            query: String
        ): List<Pair<Conversation, Message>> = emptyList()
    }
}
