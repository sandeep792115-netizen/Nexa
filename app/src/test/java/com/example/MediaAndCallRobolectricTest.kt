package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.nexa.core.calls.AudioRoute
import com.example.nexa.core.calls.CallEngine
import com.example.nexa.core.calls.CallForegroundBridge
import com.example.nexa.core.calls.CallSessionController
import com.example.nexa.core.calls.EngineIceState
import com.example.nexa.core.calls.IceCandidateData
import com.example.nexa.core.calls.IceServerSpec
import com.example.nexa.core.calls.SessionDescriptionData
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.data.calls.CallSignalingGateway
import com.example.nexa.data.media.MediaUploadProcessor
import com.example.nexa.data.media.MediaUploadTransport
import com.example.nexa.data.media.PermanentUploadException
import com.example.nexa.data.media.UploadAttemptOutcome
import com.example.nexa.data.media.UploadResult
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.domain.model.CallSession
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.IceCandidateRecord
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.MediaUploadStatus
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.TypingStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaAndCallRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: NexaDatabase
    private val tempFiles = mutableListOf<File>()
    private val scopesToCancel = mutableListOf<CoroutineScope>()

    private val stunOnly = listOf(IceServerSpec(listOf("stun:stun.l.google.com:19302")))

    private val validStorageUrl =
        "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/conversations%2Fc1%2Fmessages%2Falice%2Fup1.jpg?alt=media&token=tok1"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        scopesToCancel.forEach { it.cancel() }
        scopesToCancel.clear()
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        db.close()
    }

    private fun newTempFile(name: String, bytes: ByteArray = ByteArray(1024) { 7 }): File =
        File(context.cacheDir, "test_${System.nanoTime()}_$name").apply {
            writeBytes(bytes)
            tempFiles.add(this)
        }

    private fun newUploadEntity(
        uploadId: String,
        file: File,
        status: String = MediaUploadStatus.QUEUED
    ) = MediaUploadEntity(
        uploadId = uploadId,
        ownerUid = "alice",
        conversationId = "c1",
        senderName = "Alice",
        memberUidsCsv = "alice,bob",
        messageType = "image",
        localFilePath = file.absolutePath,
        fileName = "sunset.jpg",
        mimeType = "image/jpeg",
        sizeBytes = file.length(),
        durationSec = 0L,
        caption = "Look!",
        replyToId = null,
        replyToPreview = null,
        expiresAtMs = null,
        status = status,
        bytesTransferred = 0L,
        totalBytes = file.length(),
        downloadUrl = null,
        storagePath = null,
        retryCount = 0,
        errorMessage = null,
        createdAtMs = 1_000L,
        updatedAtMs = 1_000L
    )

    // --- MediaUploadProcessor tests ---

    @Test
    fun `upload processor records progress, sends message metadata, caches copy, and deletes row and file`() = runBlocking {
        val file = newTempFile("sunset.jpg")
        val entity = newUploadEntity("up1", file)
        db.mediaUploadDao().upsert(entity)

        val observedBytes = mutableListOf<Long>()
        val transport = FakeMediaUploadTransport { _, _, _, _, _, onProgress ->
            onProgress(256L, 1024L)
            observedBytes.add(db.mediaUploadDao().getById("up1")?.bytesTransferred ?: -1L)
            onProgress(768L, 1024L)
            observedBytes.add(db.mediaUploadDao().getById("up1")?.bytesTransferred ?: -1L)
            UploadResult(validStorageUrl, "conversations/c1/messages/alice/up1.jpg", 1024L)
        }
        val messaging = FakeMessagingGateway()
        var cachedCalled = false
        var deletedPath: String? = null

        val processor = MediaUploadProcessor(
            dao = db.mediaUploadDao(),
            transport = transport,
            messaging = messaging,
            onCacheSentMedia = { _, _, _ -> cachedCalled = true },
            onDeleteManagedFile = { path ->
                deletedPath = path
                File(path).delete()
            },
            nowMs = { 2_000L }
        )

        val outcome = processor.runAttempt("up1")
        assertEquals(UploadAttemptOutcome.Success, outcome)
        assertEquals(listOf(256L, 768L), observedBytes)
        assertEquals(1, transport.uploadCalls)
        assertEquals(1, messaging.sentMessages.size)
        val sent = messaging.sentMessages.single()
        assertEquals("up1", sent.messageId)
        assertEquals(validStorageUrl, sent.mediaUrl)
        assertEquals("conversations/c1/messages/alice/up1.jpg", sent.mediaStoragePath)
        assertEquals("image/jpeg", sent.mediaMimeType)
        assertEquals("sunset.jpg", sent.mediaFileName)
        assertEquals(1024L, sent.mediaSizeBytes)
        assertEquals("Look!", sent.body)
        assertTrue(cachedCalled)
        assertEquals(file.absolutePath, deletedPath)
        assertFalse(file.exists())
        assertNull(db.mediaUploadDao().getById("up1"))
    }

    @Test
    fun `upload processor skips re-upload on retry when message send failed transiently`() = runBlocking {
        val file = newTempFile("retry.jpg")
        db.mediaUploadDao().upsert(newUploadEntity("up_idem", file))

        val transport = FakeMediaUploadTransport { _, _, _, _, _, _ ->
            UploadResult(validStorageUrl, "conversations/c1/messages/alice/up_idem.jpg", 1024L)
        }
        val messaging = FakeMessagingGateway(failFirstNSends = 1)
        val processor = MediaUploadProcessor(
            dao = db.mediaUploadDao(),
            transport = transport,
            messaging = messaging,
            onDeleteManagedFile = { File(it).delete() },
            nowMs = { 3_000L }
        )

        val first = processor.runAttempt("up_idem")
        assertTrue(first is UploadAttemptOutcome.Retry)
        val saved = db.mediaUploadDao().getById("up_idem")
        assertNotNull(saved)
        assertEquals(MediaUploadStatus.FAILED, saved?.status)
        assertEquals(validStorageUrl, saved?.downloadUrl)
        assertEquals(1, saved?.retryCount)

        val second = processor.runAttempt("up_idem")
        assertEquals(UploadAttemptOutcome.Success, second)
        assertEquals(1, transport.uploadCalls)
        assertEquals(1, messaging.sentMessages.size)
        assertNull(db.mediaUploadDao().getById("up_idem"))
    }

    @Test
    fun `upload processor marks permanent failure on PermanentUploadException`() = runBlocking {
        val file = newTempFile("perm.jpg")
        db.mediaUploadDao().upsert(newUploadEntity("up_perm", file))

        val transport = FakeMediaUploadTransport { _, _, _, _, _, _ ->
            throw PermanentUploadException("Bucket not configured.")
        }
        val messaging = FakeMessagingGateway()
        val processor = MediaUploadProcessor(db.mediaUploadDao(), transport, messaging)

        val outcome = processor.runAttempt("up_perm")
        assertTrue(outcome is UploadAttemptOutcome.PermanentFailure)
        val saved = db.mediaUploadDao().getById("up_perm")
        assertEquals(MediaUploadStatus.PERMANENT_FAILED, saved?.status)
        assertEquals("Bucket not configured.", saved?.errorMessage)
        assertEquals(0, messaging.sentMessages.size)
    }

    @Test
    fun `upload processor returns Cancelled and skips sending when upload is cancelled`() = runBlocking {
        val file = newTempFile("cancel.jpg")
        db.mediaUploadDao().upsert(newUploadEntity("up_cancel", file))

        val transport = FakeMediaUploadTransport { _, _, _, _, _, onProgress ->
            db.mediaUploadDao().updateStatus("up_cancel", MediaUploadStatus.CANCELLED, 0, null, 4_000L)
            onProgress(128L, 1024L)
            throw CancellationException("Cancelled")
        }
        val messaging = FakeMessagingGateway()
        val processor = MediaUploadProcessor(db.mediaUploadDao(), transport, messaging)

        val outcome = processor.runAttempt("up_cancel")
        assertEquals(UploadAttemptOutcome.Cancelled, outcome)
        assertTrue("up_cancel" in transport.cancelledIds)
        assertEquals(0, messaging.sentMessages.size)
    }

    // --- CallSessionController two-account tests ---

    private fun newTestScope(dispatcher: kotlinx.coroutines.test.TestDispatcher): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatcher).also { scopesToCancel.add(it) }

    @Test
    fun `two-account handshake buffers remote ICE until remote description, deduplicates, and ticks timer only when connected`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val aliceEngine = FakeCallEngine("alice")
            val bobEngine = FakeCallEngine("bob")
            val aliceBridge = FakeForegroundBridge()
            val bobBridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val alice = CallSessionController(broker.gatewayFor("alice"), { aliceEngine }, aliceBridge, scope)
            val bob = CallSessionController(broker.gatewayFor("bob"), { bobEngine }, bobBridge, scope)

            val callId = alice.startOutgoingCall(
                myUid = "alice",
                myName = "Alice",
                conversationId = "dm_alice_bob",
                calleeId = "bob",
                calleeName = "Bob",
                callType = "audio",
                iceServers = stunOnly
            ).getOrThrow()
            dispatcher.scheduler.runCurrent()

            assertEquals("ringing", alice.state.value.status)
            assertNotNull(broker.call(callId)?.offerSdp)
            assertEquals(1, aliceBridge.startCount)

            // Inject remote ICE candidates (with duplicates) before Bob answers
            broker.injectCandidate(callId, IceCandidateRecord("cand_b1", "bob", "callee", listOf("alice", "bob"), "0", 0, "candidate:b1"))
            broker.injectCandidate(callId, IceCandidateRecord("cand_b1", "bob", "callee", listOf("alice", "bob"), "0", 0, "candidate:b1"))
            broker.injectCandidate(callId, IceCandidateRecord("cand_b2", "bob", "callee", listOf("alice", "bob"), "0", 0, "candidate:b2"))
            broker.injectCandidate(callId, IceCandidateRecord("cand_a1", "alice", "caller", listOf("alice", "bob"), "0", 0, "candidate:a1"))
            broker.injectCandidate(callId, IceCandidateRecord("cand_a1", "alice", "caller", listOf("alice", "bob"), "0", 0, "candidate:a1"))
            dispatcher.scheduler.runCurrent()

            // Alice has not received Bob's answer yet, so candidates must stay buffered
            assertTrue(aliceEngine.addedCandidates.isEmpty())

            bob.attachToCall(callId, "bob", stunOnly)
            dispatcher.scheduler.runCurrent()
            bob.acceptIncomingCall(enableCamera = false, iceServers = stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            assertEquals(0, aliceEngine.candidatesAddedBeforeRemoteDesc)
            assertEquals(0, bobEngine.candidatesAddedBeforeRemoteDesc)
            assertEquals(listOf("candidate:b1", "candidate:b2"), aliceEngine.addedCandidates.map { it.sdp })
            assertEquals(listOf("candidate:a1"), bobEngine.addedCandidates.map { it.sdp })

            // Timer must not tick while merely connecting
            dispatcher.scheduler.advanceTimeBy(3_000L)
            dispatcher.scheduler.runCurrent()
            assertEquals(0L, alice.state.value.durationSeconds)
            assertEquals(0L, bob.state.value.durationSeconds)

            aliceEngine.emitIceState(EngineIceState.CONNECTED)
            bobEngine.emitIceState(EngineIceState.CONNECTED)
            dispatcher.scheduler.runCurrent()
            assertEquals("connected", alice.state.value.status)
            assertEquals("connected", bob.state.value.status)

            dispatcher.scheduler.advanceTimeBy(3_000L)
            dispatcher.scheduler.runCurrent()
            assertEquals(3L, alice.state.value.durationSeconds)
            assertEquals(3L, bob.state.value.durationSeconds)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `callee buffers remote ICE candidates when accepting before offer SDP arrives`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val bobEngine = FakeCallEngine("bob")
            val bobBridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val callId = broker.gatewayFor("alice").startCall("dm_alice_bob", "Alice", "bob", "Bob", "audio").getOrThrow()
            broker.injectCandidate(callId, IceCandidateRecord("early_a1", "alice", "caller", listOf("alice", "bob"), "0", 0, "candidate:early"))

            val bob = CallSessionController(broker.gatewayFor("bob"), { bobEngine }, bobBridge, scope)
            bob.attachToCall(callId, "bob", stunOnly)
            dispatcher.scheduler.runCurrent()
            bob.acceptIncomingCall(enableCamera = false, iceServers = stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            assertTrue(bobEngine.addedCandidates.isEmpty())

            broker.gatewayFor("alice").publishOffer(callId, "v=0 offer-delayed", iceRestartCount = 0L, markReconnecting = false)
            dispatcher.scheduler.runCurrent()

            assertEquals(0, bobEngine.candidatesAddedBeforeRemoteDesc)
            assertEquals(listOf("candidate:early"), bobEngine.addedCandidates.map { it.sdp })
            assertNotNull(broker.call(callId)?.answerSdp)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `call controls propagate mute, camera, switchCamera, and audioRoute to engine and foreground bridge`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val engine = FakeCallEngine("alice")
            val bridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val controller = CallSessionController(broker.gatewayFor("alice"), { engine }, bridge, scope)
            controller.startOutgoingCall("alice", "Alice", "dm_alice_bob", "bob", "Bob", "video", stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            controller.toggleMute()
            dispatcher.scheduler.runCurrent()
            assertFalse(engine.micEnabled)
            assertTrue(controller.state.value.isMuted)
            assertEquals(true, bridge.lastMuted)

            controller.setCameraEnabled(false)
            dispatcher.scheduler.runCurrent()
            assertFalse(engine.cameraEnabled)
            assertFalse(controller.state.value.isCameraEnabled)
            assertEquals(false, bridge.lastCameraActive)

            controller.switchCamera()
            assertEquals(1, engine.switchCameraCount)

            controller.setAudioRoute(AudioRoute.BLUETOOTH)
            dispatcher.scheduler.runCurrent()
            assertEquals(AudioRoute.BLUETOOTH, engine.currentAudioRoute)
            assertEquals(AudioRoute.BLUETOOTH, controller.state.value.audioRoute)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `ICE disconnected waits for grace period then triggers caller ICE restart and callee re-answer`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val aliceEngine = FakeCallEngine("alice")
            val bobEngine = FakeCallEngine("bob")
            val scope = newTestScope(dispatcher)
            try {

            val alice = CallSessionController(broker.gatewayFor("alice"), { aliceEngine }, FakeForegroundBridge(), scope, disconnectGraceMs = 4_000L)
            val bob = CallSessionController(broker.gatewayFor("bob"), { bobEngine }, FakeForegroundBridge(), scope, disconnectGraceMs = 4_000L)

            val callId = alice.startOutgoingCall("alice", "Alice", "dm_alice_bob", "bob", "Bob", "audio", stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()
            bob.attachToCall(callId, "bob", stunOnly)
            dispatcher.scheduler.runCurrent()
            bob.acceptIncomingCall(enableCamera = false, iceServers = stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            aliceEngine.emitIceState(EngineIceState.CONNECTED)
            bobEngine.emitIceState(EngineIceState.CONNECTED)
            dispatcher.scheduler.runCurrent()

            aliceEngine.emitIceState(EngineIceState.DISCONNECTED)
            dispatcher.scheduler.runCurrent()

            dispatcher.scheduler.advanceTimeBy(2_000L)
            dispatcher.scheduler.runCurrent()
            assertEquals("connected", alice.state.value.status)
            assertEquals(0L, broker.call(callId)?.iceRestartCount)

            dispatcher.scheduler.advanceTimeBy(2_500L)
            dispatcher.scheduler.runCurrent()
            assertEquals(1L, broker.call(callId)?.iceRestartCount)
            assertEquals("reconnecting", broker.call(callId)?.status)
            assertEquals("reconnecting", alice.state.value.status)
            assertEquals(true, aliceEngine.offerIceRestartFlags.last())
            assertEquals(2, bobEngine.remoteOffers.size)
            assertEquals(2, aliceEngine.remoteAnswers.size)

            aliceEngine.emitIceState(EngineIceState.CONNECTED)
            dispatcher.scheduler.runCurrent()
            assertEquals("connected", alice.state.value.status)
            assertEquals("connected", broker.call(callId)?.status)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `ICE failed after MAX_ICE_RESTARTS ends call with TURN hint when TURN is not configured`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val aliceEngine = FakeCallEngine("alice")
            val bobEngine = FakeCallEngine("bob")
            val aliceBridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val alice = CallSessionController(broker.gatewayFor("alice"), { aliceEngine }, aliceBridge, scope)
            val bob = CallSessionController(broker.gatewayFor("bob"), { bobEngine }, FakeForegroundBridge(), scope)

            val callId = alice.startOutgoingCall("alice", "Alice", "dm_alice_bob", "bob", "Bob", "audio", stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()
            bob.attachToCall(callId, "bob", stunOnly)
            dispatcher.scheduler.runCurrent()
            bob.acceptIncomingCall(enableCamera = false, iceServers = stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            aliceEngine.emitIceState(EngineIceState.CONNECTED)
            dispatcher.scheduler.runCurrent()

            // Restart 1 + Bob re-answer
            aliceEngine.emitIceState(EngineIceState.FAILED)
            dispatcher.scheduler.runCurrent()
            assertEquals(1L, broker.call(callId)?.iceRestartCount)

            // Restart 2 + Bob re-answer
            aliceEngine.emitIceState(EngineIceState.FAILED)
            dispatcher.scheduler.runCurrent()
            assertEquals(CallSessionController.MAX_ICE_RESTARTS, broker.call(callId)?.iceRestartCount)

            // 3rd failure exceeds MAX_ICE_RESTARTS -> terminates with TURN hint
            aliceEngine.emitIceState(EngineIceState.FAILED)
            dispatcher.scheduler.runCurrent()
            assertEquals("ended", alice.state.value.status)
            assertTrue(alice.state.value.endReason.orEmpty().contains("TURN", ignoreCase = true))
            assertTrue(aliceEngine.disposed)
            assertEquals(1, aliceBridge.stopCount)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `ringing timeout marks call missed and stops foreground service`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val engine = FakeCallEngine("alice")
            val bridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val alice = CallSessionController(broker.gatewayFor("alice"), { engine }, bridge, scope, ringingTimeoutMs = 45_000L)
            val callId = alice.startOutgoingCall("alice", "Alice", "dm_alice_bob", "bob", "Bob", "audio", stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()

            dispatcher.scheduler.advanceTimeBy(44_000L)
            dispatcher.scheduler.runCurrent()
            assertEquals("ringing", alice.state.value.status)

            dispatcher.scheduler.advanceTimeBy(1_500L)
            dispatcher.scheduler.runCurrent()
            assertEquals("missed", alice.state.value.status)
            assertEquals("missed", broker.call(callId)?.status)
            assertTrue(engine.disposed)
            assertEquals(1, bridge.stopCount)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `decline terminates both sides, cleans up resources, and enforces terminal lock`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val broker = FakeCallBroker()
            val aliceEngine = FakeCallEngine("alice")
            val aliceBridge = FakeForegroundBridge()
            val scope = newTestScope(dispatcher)
            try {

            val alice = CallSessionController(broker.gatewayFor("alice"), { aliceEngine }, aliceBridge, scope)
            val bob = CallSessionController(broker.gatewayFor("bob"), { FakeCallEngine("bob") }, FakeForegroundBridge(), scope)

            val callId = alice.startOutgoingCall("alice", "Alice", "dm_alice_bob", "bob", "Bob", "audio", stunOnly).getOrThrow()
            dispatcher.scheduler.runCurrent()
            bob.attachToCall(callId, "bob", stunOnly)
            dispatcher.scheduler.runCurrent()

            bob.declineIncomingCall()
            dispatcher.scheduler.runCurrent()

            assertEquals("rejected", bob.state.value.status)
            assertEquals("rejected", alice.state.value.status)
            assertTrue(aliceEngine.disposed)
            assertEquals(1, aliceBridge.stopCount)

            val afterTerminal = broker.gatewayFor("alice").updateCallStatus(callId, "connected", 5L)
            assertTrue(afterTerminal.isFailure)
            assertEquals("rejected", broker.call(callId)?.status)
            } finally {
                scope.cancel()
            }
        }
    }

    // --- Fakes ---

    private class FakeMediaUploadTransport(
        private val handler: suspend (
            uploadId: String,
            conversationId: String,
            uploaderUid: String,
            localFile: File,
            mimeType: String,
            onProgress: suspend (Long, Long) -> Unit
        ) -> UploadResult
    ) : MediaUploadTransport {
        var uploadCalls = 0
        val cancelledIds = mutableListOf<String>()

        override suspend fun uploadFile(
            uploadId: String,
            conversationId: String,
            uploaderUid: String,
            localFile: File,
            mimeType: String,
            onProgress: suspend (Long, Long) -> Unit
        ): UploadResult {
            uploadCalls++
            return handler(uploadId, conversationId, uploaderUid, localFile, mimeType, onProgress)
        }

        override fun cancel(uploadId: String) {
            cancelledIds.add(uploadId)
        }
    }

    private data class SentMediaCall(
        val messageId: String,
        val body: String,
        val type: String,
        val mediaUrl: String?,
        val mediaStoragePath: String?,
        val mediaMimeType: String?,
        val mediaFileName: String?,
        val mediaSizeBytes: Long?
    )

    private class FakeMessagingGateway(private var failFirstNSends: Int = 0) : MessagingGateway {
        val sentMessages = mutableListOf<SentMediaCall>()

        override fun observeConversations(uid: String): Flow<List<Conversation>> = emptyFlow()
        override fun observeConversation(conversationId: String, uid: String): Flow<Conversation?> = emptyFlow()
        override fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> = emptyFlow()
        override fun observeMessages(conversationId: String, uid: String, limit: Long): Flow<List<Message>> = emptyFlow()
        override fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>> = emptyFlow()
        override suspend fun getConversationFresh(conversationId: String): Conversation? = null
        override suspend fun getOrCreateDirectConversation(otherUid: String): Result<String> = Result.success("")
        override suspend fun getOrCreateSavedConversation(): Result<String> = Result.success("")
        override suspend fun createGroupConversation(
            title: String,
            description: String,
            initialMemberUids: List<String>,
            creatorName: String,
            communityId: String?
        ): Result<String> = Result.success("")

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
            if (failFirstNSends > 0) {
                failFirstNSends--
                return Result.failure(IOException("Temporary network drop"))
            }
            sentMessages.add(
                SentMediaCall(messageId, body, type, mediaUrl, mediaStoragePath, mediaMimeType, mediaFileName, mediaSizeBytes)
            )
            return Result.success(messageId)
        }

        override suspend fun editMessage(conversationId: String, message: Message, newBody: String) = Result.success(Unit)
        override suspend fun deleteMessageForEveryone(conversationId: String, messageId: String) = Result.success(Unit)
        override suspend fun deleteMessageForMe(conversationId: String, message: Message) = Result.success(Unit)
        override suspend fun toggleReaction(conversationId: String, message: Message, emoji: String) = Result.success(Unit)
        override suspend fun togglePinMessage(conversationId: String, message: Message) = Result.success(Unit)
        override suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int) = Result.success(Unit)
        override suspend fun fetchUndeliveredIncomingIds(conversationId: String, uid: String, limit: Long) = emptyList<String>()
        override suspend fun markMessagesDelivered(conversationId: String, messageIds: List<String>) = Result.success(Unit)
        override suspend fun markMessagesRead(conversationId: String, messageIds: List<String>, sendReadReceipts: Boolean) = Result.success(Unit)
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
        ) = Result.success(Unit)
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
        ) = Result.success(Unit)
        override suspend fun leaveGroup(conversation: Conversation) = Result.success(Unit)
        override suspend fun createGroupInvite(conversation: Conversation) = Result.success("")
        override suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String) = Result.success("")
        override fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>> = emptyFlow()
        override suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean) = Result.success(Unit)
        override suspend fun searchMessagesInConversations(
            conversations: List<Conversation>,
            uid: String,
            query: String
        ) = emptyList<Pair<Conversation, Message>>()
    }

    private class FakeCallBroker {
        private val calls = MutableStateFlow<Map<String, CallSession>>(emptyMap())
        private val candidates = MutableStateFlow<Map<String, List<IceCandidateRecord>>>(emptyMap())
        private val idSeq = AtomicInteger(1)

        fun call(callId: String): CallSession? = calls.value[callId]

        fun injectCandidate(callId: String, record: IceCandidateRecord) {
            candidates.update { map ->
                val list = map[callId].orEmpty() + record
                map + (callId to list)
            }
        }

        fun gatewayFor(actorUid: String): CallSignalingGateway = object : CallSignalingGateway {
            override fun observeCalls(uid: String): Flow<List<CallSession>> =
                calls.map { map -> map.values.filter { uid in it.participantUids } }

            override fun observeCall(callId: String, uid: String): Flow<CallSession?> =
                calls.map { map -> map[callId]?.takeIf { uid in it.participantUids } }

            override suspend fun startCall(
                conversationId: String,
                callerName: String,
                calleeId: String,
                calleeName: String,
                callType: String
            ): Result<String> {
                val id = "call_${idSeq.getAndIncrement()}"
                val session = CallSession(
                    id = id,
                    conversationId = conversationId,
                    callerId = actorUid,
                    callerName = callerName,
                    calleeId = calleeId,
                    calleeName = calleeName,
                    participantUids = listOf(actorUid, calleeId).distinct(),
                    callType = callType,
                    status = "ringing",
                    iceRestartCount = 0L
                )
                calls.update { it + (id to session) }
                return Result.success(id)
            }

            override suspend fun publishOffer(
                callId: String,
                sdp: String,
                iceRestartCount: Long,
                markReconnecting: Boolean
            ): Result<Unit> {
                val existing = calls.value[callId] ?: return Result.failure(IllegalStateException("Missing call"))
                if (existing.terminal || existing.callerId != actorUid || iceRestartCount < existing.iceRestartCount) {
                    return Result.failure(SecurityException("Offer rejected"))
                }
                val nextStatus = if (markReconnecting) "reconnecting" else existing.status
                calls.update {
                    it + (callId to existing.copy(offerSdp = sdp, offerType = "offer", iceRestartCount = iceRestartCount, status = nextStatus))
                }
                return Result.success(Unit)
            }

            override suspend fun publishAnswer(callId: String, sdp: String, acceptCall: Boolean): Result<Unit> {
                val existing = calls.value[callId] ?: return Result.failure(IllegalStateException("Missing call"))
                if (existing.terminal || existing.calleeId != actorUid) {
                    return Result.failure(SecurityException("Answer rejected"))
                }
                val nextStatus = if (acceptCall) "signaling_active" else existing.status
                calls.update {
                    it + (callId to existing.copy(answerSdp = sdp, answerType = "answer", status = nextStatus))
                }
                return Result.success(Unit)
            }

            override suspend fun addIceCandidate(
                callId: String,
                participantUids: List<String>,
                role: String,
                sdpMid: String,
                sdpMLineIndex: Int,
                candidate: String
            ): Result<Unit> {
                val existing = calls.value[callId] ?: return Result.failure(IllegalStateException("Missing call"))
                if (existing.terminal || actorUid !in existing.participantUids) {
                    return Result.failure(SecurityException("Candidate rejected"))
                }
                injectCandidate(
                    callId,
                    IceCandidateRecord(
                        id = "ice_${idSeq.getAndIncrement()}",
                        senderId = actorUid,
                        role = role,
                        participantUids = participantUids,
                        sdpMid = sdpMid,
                        sdpMLineIndex = sdpMLineIndex,
                        candidate = candidate
                    )
                )
                return Result.success(Unit)
            }

            override fun observeIceCandidates(callId: String, uid: String): Flow<List<IceCandidateRecord>> =
                candidates.map { map -> map[callId].orEmpty() }

            override suspend fun updateCallStatus(callId: String, newStatus: String, durationSeconds: Long): Result<Unit> {
                val existing = calls.value[callId] ?: return Result.failure(IllegalStateException("Missing call"))
                if (existing.terminal || actorUid !in existing.participantUids) {
                    return Result.failure(SecurityException("Call is terminal or unauthorized"))
                }
                calls.update { it + (callId to existing.copy(status = newStatus, durationSeconds = durationSeconds)) }
                return Result.success(Unit)
            }
        }
    }

    private class FakeCallEngine(private val tag: String) : CallEngine {
        private var listener: CallEngine.Listener? = null
        private var offerSeq = 0
        private var answerSeq = 0
        private var hasRemoteDesc = false

        val offerIceRestartFlags = mutableListOf<Boolean>()
        val remoteOffers = mutableListOf<String>()
        val remoteAnswers = mutableListOf<String>()
        val addedCandidates = mutableListOf<IceCandidateData>()
        var candidatesAddedBeforeRemoteDesc = 0
        var micEnabled = true
        var cameraEnabled = false
        var switchCameraCount = 0
        var currentAudioRoute = AudioRoute.EARPIECE
        var disposed = false

        override suspend fun initialize(
            iceServers: List<IceServerSpec>,
            isVideo: Boolean,
            enableCamera: Boolean,
            listener: CallEngine.Listener
        ): Result<Unit> {
            this.listener = listener
            this.cameraEnabled = enableCamera
            this.currentAudioRoute = if (isVideo) AudioRoute.SPEAKER else AudioRoute.EARPIECE
            return Result.success(Unit)
        }

        override suspend fun createOffer(iceRestart: Boolean): Result<SessionDescriptionData> {
            offerSeq++
            offerIceRestartFlags.add(iceRestart)
            return Result.success(SessionDescriptionData("offer", "v=0 offer-$tag-$offerSeq-restart=$iceRestart"))
        }

        override suspend fun createAnswer(): Result<SessionDescriptionData> {
            answerSeq++
            return Result.success(SessionDescriptionData("answer", "v=0 answer-$tag-$answerSeq"))
        }

        override suspend fun setLocalDescription(description: SessionDescriptionData): Result<Unit> = Result.success(Unit)

        override suspend fun setRemoteDescription(description: SessionDescriptionData): Result<Unit> {
            hasRemoteDesc = true
            if (description.type == "offer") remoteOffers.add(description.sdp)
            if (description.type == "answer") remoteAnswers.add(description.sdp)
            return Result.success(Unit)
        }

        override suspend fun addIceCandidate(candidate: IceCandidateData): Result<Unit> {
            if (!hasRemoteDesc) candidatesAddedBeforeRemoteDesc++
            addedCandidates.add(candidate)
            return Result.success(Unit)
        }

        override fun setMicrophoneEnabled(enabled: Boolean) {
            micEnabled = enabled
        }

        override fun setCameraEnabled(enabled: Boolean): Result<Unit> {
            cameraEnabled = enabled
            return Result.success(Unit)
        }

        override fun switchCamera() {
            switchCameraCount++
        }

        override fun setAudioRoute(route: AudioRoute) {
            currentAudioRoute = route
        }

        override fun dispose() {
            disposed = true
            listener = null
        }

        fun emitIceState(state: EngineIceState) {
            listener?.onIceConnectionStateChanged(state)
        }
    }

    private class FakeForegroundBridge : CallForegroundBridge {
        var startCount = 0
        var updateCount = 0
        var stopCount = 0
        var lastMuted: Boolean? = null
        var lastCameraActive: Boolean? = null
        var lastStatusText: String? = null

        override fun start(
            callId: String,
            peerName: String,
            statusText: String,
            isVideo: Boolean,
            cameraActive: Boolean,
            isMuted: Boolean,
            useProximity: Boolean
        ) {
            startCount++
            lastMuted = isMuted
            lastCameraActive = cameraActive
            lastStatusText = statusText
        }

        override fun update(
            callId: String,
            peerName: String,
            statusText: String,
            isVideo: Boolean,
            cameraActive: Boolean,
            isMuted: Boolean,
            useProximity: Boolean
        ) {
            updateCount++
            lastMuted = isMuted
            lastCameraActive = cameraActive
            lastStatusText = statusText
        }

        override fun stop() {
            stopCount++
        }
    }
}
