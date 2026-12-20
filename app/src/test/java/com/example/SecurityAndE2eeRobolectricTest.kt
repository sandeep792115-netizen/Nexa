package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.nexa.core.common.Validators
import com.example.nexa.core.crypto.DecryptedMessagePayload
import com.example.nexa.core.crypto.E2eeConstants
import com.example.nexa.core.crypto.E2eeCryptoEngine
import com.example.nexa.core.crypto.E2eeDecryptionStatus
import com.example.nexa.core.crypto.E2eeManager
import com.example.nexa.core.crypto.EncryptedEnvelope
import com.example.nexa.core.crypto.KeyBundleGateway
import com.example.nexa.core.crypto.LocalKeyWrapper
import com.example.nexa.core.crypto.MissingRecipientKeyException
import com.example.nexa.core.crypto.PeerKeyChangedException
import com.example.nexa.core.crypto.PublicKeyBundle
import com.example.nexa.core.database.DraftEntity
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.data.media.MediaUploadProcessor
import com.example.nexa.data.media.MediaUploadTransport
import com.example.nexa.data.media.UploadAttemptOutcome
import com.example.nexa.data.media.UploadResult
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.domain.model.ChatPref
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.MediaUploadStatus
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.TypingStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndE2eeRobolectricTest {

    private lateinit var context: Context
    private val openDbs = mutableListOf<NexaDatabase>()
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "sec_e2ee_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        tempDir.deleteRecursively()
    }

    private fun newDb(): NexaDatabase =
        Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

    private fun EnvelopeToWireMessage(
        convId: String,
        msgId: String,
        senderId: String,
        members: List<String>,
        envelope: EncryptedEnvelope,
        type: String = "text"
    ): Message = Message(
        id = msgId,
        conversationId = convId,
        senderId = senderId,
        senderName = senderId,
        type = type,
        body = "",
        memberUids = members,
        e2eeVersion = envelope.version,
        e2eeCiphertext = envelope.ciphertextB64,
        e2eeRecipients = envelope.recipients,
        e2eeSignature = envelope.signatureB64,
        e2eeSenderKeyVersion = envelope.senderKeyVersion,
        e2eeSenderFingerprint = envelope.senderFingerprint
    )

    @Test
    fun `one-to-one E2EE round-trip hides plaintext, blocks non-recipient, and decrypts for sender without cache`() = runBlocking {
        val gateway = FakeKeyBundleGateway()
        val aliceMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val bobMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val carolMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())

        assertTrue(aliceMgr.ensureIdentityReady("alice", forcePublish = true).isSuccess)
        assertTrue(bobMgr.ensureIdentityReady("bob", forcePublish = true).isSuccess)
        assertTrue(carolMgr.ensureIdentityReady("carol", forcePublish = true).isSuccess)

        val secret = "Top secret rendezvous at 21:00 UTC — code 948271"
        val envelope = aliceMgr.encryptMessageForMembers(
            senderUid = "alice",
            conversationId = "dm_alice_bob",
            messageId = "msg_001",
            messageType = "text",
            memberUids = listOf("alice", "bob"),
            payload = DecryptedMessagePayload(body = secret, replyToPreview = "Previous secret")
        ).getOrThrow()

        assertEquals(E2eeConstants.PROTOCOL_VERSION, envelope.version)
        assertFalse(envelope.ciphertextB64.contains("rendezvous", ignoreCase = true))
        assertFalse(envelope.ciphertextB64.contains("948271"))
        assertEquals(setOf("alice", "bob"), envelope.recipients.keys)

        val wire = EnvelopeToWireMessage("dm_alice_bob", "msg_001", "alice", listOf("alice", "bob"), envelope)

        val bobDecrypted = bobMgr.decryptMessage("bob", wire)
        assertEquals(E2eeDecryptionStatus.DECRYPTED, bobDecrypted.e2eeStatus)
        assertEquals(secret, bobDecrypted.body)
        assertEquals("Previous secret", bobDecrypted.replyToPreview)

        val carolAttempt = carolMgr.decryptMessage("carol", wire)
        assertEquals(E2eeDecryptionStatus.FAILED, carolAttempt.e2eeStatus)
        assertFalse(carolAttempt.body.contains("948271"))
        assertNull(carolAttempt.replyToPreview)

        // Clear Alice's decrypted cache to prove Alice genuinely unwraps her own HPKE copy.
        aliceMgr.deleteCachedMessage("alice", "msg_001")
        val aliceDecrypted = aliceMgr.decryptMessage("alice", wire)
        assertEquals(E2eeDecryptionStatus.DECRYPTED, aliceDecrypted.e2eeStatus)
        assertEquals(secret, aliceDecrypted.body)
    }

    @Test
    fun `group E2EE excludes removed member from subsequent messages`() = runBlocking {
        val gateway = FakeKeyBundleGateway()
        val aliceMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val bobMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val carolMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())

        aliceMgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()
        bobMgr.ensureIdentityReady("bob", forcePublish = true).getOrThrow()
        carolMgr.ensureIdentityReady("carol", forcePublish = true).getOrThrow()

        val envBefore = aliceMgr.encryptMessageForMembers(
            senderUid = "alice",
            conversationId = "grp_1",
            messageId = "m_before",
            messageType = "text",
            memberUids = listOf("alice", "bob", "carol"),
            payload = DecryptedMessagePayload(body = "Welcome Carol")
        ).getOrThrow()
        val wireBefore = EnvelopeToWireMessage("grp_1", "m_before", "alice", listOf("alice", "bob", "carol"), envBefore)
        assertEquals("Welcome Carol", carolMgr.decryptMessage("carol", wireBefore).body)

        // Remove Carol from memberUids; next message must not wrap a key for Carol.
        val envAfter = aliceMgr.encryptMessageForMembers(
            senderUid = "alice",
            conversationId = "grp_1",
            messageId = "m_after",
            messageType = "text",
            memberUids = listOf("alice", "bob"),
            payload = DecryptedMessagePayload(body = "Post-removal secret 7741")
        ).getOrThrow()
        assertFalse("carol" in envAfter.recipients)

        val wireAfter = EnvelopeToWireMessage("grp_1", "m_after", "alice", listOf("alice", "bob"), envAfter)
        assertEquals("Post-removal secret 7741", bobMgr.decryptMessage("bob", wireAfter).body)
        val carolAfter = carolMgr.decryptMessage("carol", wireAfter)
        assertEquals(E2eeDecryptionStatus.FAILED, carolAfter.e2eeStatus)
        assertFalse(carolAfter.body.contains("7741"))
    }

    @Test
    fun `tampered ciphertext, recipients, replay routing, senderId, or forged signature fail closed`() = runBlocking {
        val gateway = FakeKeyBundleGateway()
        val aliceMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val bobMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        val eveMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())

        aliceMgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()
        bobMgr.ensureIdentityReady("bob", forcePublish = true).getOrThrow()
        eveMgr.ensureIdentityReady("eve", forcePublish = true).getOrThrow()

        val secret = "Authentic payload 55109"
        val envelope = aliceMgr.encryptMessageForMembers(
            senderUid = "alice",
            conversationId = "dm_alice_bob",
            messageId = "m_auth",
            messageType = "text",
            memberUids = listOf("alice", "bob"),
            payload = DecryptedMessagePayload(body = secret)
        ).getOrThrow()
        val validWire = EnvelopeToWireMessage("dm_alice_bob", "m_auth", "alice", listOf("alice", "bob"), envelope)

        // 1. Flipped ciphertext byte
        val ctBytes = Base64.decode(envelope.ciphertextB64, Base64.NO_WRAP)
        ctBytes[ctBytes.size / 2] = (ctBytes[ctBytes.size / 2].toInt() xor 0x01).toByte()
        val badCt = validWire.copy(e2eeCiphertext = Base64.encodeToString(ctBytes, Base64.NO_WRAP))

        // 2. Modified recipient map (extra recipient added)
        val badRecipients = validWire.copy(e2eeRecipients = envelope.recipients + ("eve" to "AAAA"))

        // 3. Replay into different conversationId and messageId
        val badConv = validWire.copy(conversationId = "dm_other_bob")
        val badMsgId = validWire.copy(id = "m_replayed")

        // 4. Swapped senderId
        val badSender = validWire.copy(senderId = "eve")

        // 5. Forged signature generated by Eve over same messageId/convId
        val eveEnv = eveMgr.encryptMessageForMembers(
            senderUid = "eve",
            conversationId = "dm_alice_bob",
            messageId = "m_auth",
            messageType = "text",
            memberUids = listOf("eve", "bob"),
            payload = DecryptedMessagePayload(body = "Forged")
        ).getOrThrow()
        val badSig = validWire.copy(e2eeSignature = eveEnv.signatureB64)

        for ((label, tampered) in listOf(
            "flipped ciphertext" to badCt,
            "modified recipients" to badRecipients,
            "wrong conversationId" to badConv,
            "wrong messageId" to badMsgId,
            "swapped senderId" to badSender,
            "forged signature" to badSig
        )) {
            val res = bobMgr.decryptMessage("bob", tampered)
            assertEquals("Expected FAILED for $label", E2eeDecryptionStatus.FAILED, res.e2eeStatus)
            assertFalse("Plaintext leaked for $label", res.body.contains("55109"))
        }
    }

    @Test
    fun `key rotation triggers TOFU key-change block, safety number change, and re-verification recovery`() = runBlocking {
        var clockMs = 1_700_000_000_000L
        val gateway = FakeKeyBundleGateway()
        val aliceMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper(), nowMs = { clockMs })
        val bobMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper(), nowMs = { clockMs })

        aliceMgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()
        bobMgr.ensureIdentityReady("bob", forcePublish = true).getOrThrow()

        // Symmetric safety numbers before rotation
        val aliceInfoBefore = aliceMgr.getPeerVerificationInfo("alice", "bob").getOrThrow()
        val bobInfoBefore = bobMgr.getPeerVerificationInfo("bob", "alice").getOrThrow()
        assertEquals(aliceInfoBefore.safetyNumber, bobInfoBefore.safetyNumber)
        assertEquals(60, aliceInfoBefore.safetyNumber.replace(" ", "").length)
        assertFalse(aliceInfoBefore.keyChanged)

        // Initial send succeeds and pins Bob's v1 key
        aliceMgr.encryptMessageForMembers(
            "alice", "dm_alice_bob", "m1", "text", listOf("alice", "bob"), DecryptedMessagePayload(body = "Hi")
        ).getOrThrow()

        // Bob rotates to v2; advance clock past bundle cache TTL so Alice fetches fresh bundle
        clockMs += 65_000L
        val rotated = bobMgr.rotateIdentity("bob").getOrThrow()
        assertEquals(2, rotated.keyVersion)

        // Alice's send fails with PeerKeyChangedException until she acknowledges the change
        val blockedSend = aliceMgr.encryptMessageForMembers(
            "alice", "dm_alice_bob", "m2", "text", listOf("alice", "bob"), DecryptedMessagePayload(body = "Are you Bob?")
        )
        assertTrue(blockedSend.isFailure)
        val err = blockedSend.exceptionOrNull()
        assertTrue("Expected PeerKeyChangedException, got $err", err is PeerKeyChangedException)
        assertEquals("bob", (err as PeerKeyChangedException).peerUid)

        // Incoming message signed by Bob's v2 key decrypts with KEY_CHANGED warning status
        val bobEnv = bobMgr.encryptMessageForMembers(
            "bob", "dm_alice_bob", "m3", "text", listOf("alice", "bob"), DecryptedMessagePayload(body = "Got a new phone")
        ).getOrThrow()
        val bobWire = EnvelopeToWireMessage("dm_alice_bob", "m3", "bob", listOf("alice", "bob"), bobEnv)
        val received = aliceMgr.decryptMessage("alice", bobWire)
        assertEquals(E2eeDecryptionStatus.KEY_CHANGED, received.e2eeStatus)
        assertEquals("Got a new phone", received.body)

        // Safety numbers still match symmetrically after rotation and differ from v1
        val aliceInfoAfter = aliceMgr.getPeerVerificationInfo("alice", "bob").getOrThrow()
        val bobInfoAfter = bobMgr.getPeerVerificationInfo("bob", "alice").getOrThrow()
        assertEquals(aliceInfoAfter.safetyNumber, bobInfoAfter.safetyNumber)
        assertNotEquals(aliceInfoBefore.safetyNumber, aliceInfoAfter.safetyNumber)
        assertTrue(aliceInfoAfter.keyChanged)

        // After Alice verifies & acknowledges, sending succeeds again
        aliceMgr.updatePeerTrust("alice", "bob", verified = true, acknowledgeChange = true).getOrThrow()
        val resumed = aliceMgr.encryptMessageForMembers(
            "alice", "dm_alice_bob", "m4", "text", listOf("alice", "bob"), DecryptedMessagePayload(body = "Verified!")
        )
        assertTrue(resumed.isSuccess)
    }

    @Test
    fun `streaming encrypted media round-trips, detects tampering and wrong AAD, and wraps upload key in Room`() = runBlocking {
        val db = newDb()
        val gateway = FakeKeyBundleGateway()
        val wrapper = InMemoryLocalKeyWrapper()
        val mgr = E2eeManager(db.e2eeDao(), gateway, wrapper)
        mgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()

        val plainBytes = ByteArray(18_432) { ((it * 31) and 0xFF).toByte() }
        val plainFile = File(tempDir, "photo.jpg").apply { writeBytes(plainBytes) }
        val encFile = File(tempDir, "photo.enc")
        val decFile = File(tempDir, "photo_dec.jpg")

        val desc = mgr.encryptMediaFile(plainFile, encFile, "dm_1", "msg_m1").getOrThrow()
        val cipherBytes = encFile.readBytes()
        assertFalse(cipherBytes.contentEquals(plainBytes))

        mgr.decryptMediaFile(encFile, decFile, "dm_1", "msg_m1", desc.mediaKeyB64, desc.mediaSha256B64).getOrThrow()
        assertArrayEquals(plainBytes, decFile.readBytes())

        // Wrong (conversationId, messageId) AAD fails AEAD verification
        val wrongAadOut = File(tempDir, "wrong_aad.jpg")
        val wrongAad = mgr.decryptMediaFile(encFile, wrongAadOut, "dm_2", "msg_m1", desc.mediaKeyB64, desc.mediaSha256B64)
        assertTrue(wrongAad.isFailure)
        assertFalse(wrongAadOut.exists())

        // Flipped ciphertext byte fails SHA-256 integrity check before decrypt
        val tamperedFile = File(tempDir, "tampered.enc").apply {
            val copy = cipherBytes.copyOf()
            copy[100] = (copy[100].toInt() xor 0xFF).toByte()
            writeBytes(copy)
        }
        val tamperedRes = mgr.decryptMediaFile(tamperedFile, File(tempDir, "t_out.jpg"), "dm_1", "msg_m1", desc.mediaKeyB64, desc.mediaSha256B64)
        assertTrue(tamperedRes.isFailure)

        // MediaUploadProcessor encrypts to .enc, uploads as application/octet-stream, wraps key in Room, and deletes temp .enc
        val staged = File(tempDir, "up_e2ee_1.jpg").apply { writeBytes(plainBytes) }
        val uploadEntity = MediaUploadEntity(
            uploadId = "up_e2ee_1",
            ownerUid = "alice",
            conversationId = "dm_alice_bob",
            senderName = "Alice",
            memberUidsCsv = "alice,bob",
            messageType = "image",
            localFilePath = staged.absolutePath,
            fileName = "secret.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainBytes.size.toLong(),
            durationSec = 0L,
            caption = "",
            replyToId = null,
            replyToPreview = null,
            expiresAtMs = null,
            status = MediaUploadStatus.QUEUED,
            bytesTransferred = 0L,
            totalBytes = plainBytes.size.toLong(),
            downloadUrl = null,
            storagePath = null,
            retryCount = 0,
            errorMessage = null,
            createdAtMs = 1_000L,
            updatedAtMs = 1_000L
        )
        db.mediaUploadDao().upsert(uploadEntity)

        var uploadedMime: String? = null
        var uploadedFileName: String? = null
        var uploadedCipherCopy: ByteArray? = null
        val transport = object : MediaUploadTransport {
            override suspend fun uploadFile(
                uploadId: String,
                conversationId: String,
                uploaderUid: String,
                localFile: File,
                mimeType: String,
                onProgress: suspend (Long, Long) -> Unit
            ): UploadResult {
                uploadedMime = mimeType
                uploadedFileName = localFile.name
                uploadedCipherCopy = localFile.readBytes()
                onProgress(localFile.length(), localFile.length())
                val path = "conversations/$conversationId/messages/$uploaderUid/$uploadId.enc"
                return UploadResult(
                    downloadUrl = "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/x.enc?alt=media&token=t1",
                    storagePath = path,
                    totalBytes = localFile.length()
                )
            }
            override fun cancel(uploadId: String) = Unit
        }

        var sentKey: String? = null
        var sentSha: String? = null
        var wrappedKeyInRoom: String? = null
        val stubMessaging = object : StubMessagingGateway() {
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
                sentKey = e2eeMediaKeyB64
                sentSha = e2eeMediaSha256B64
                wrappedKeyInRoom = db.mediaUploadDao().getById(messageId)?.e2eeMediaKeyWrappedB64
                return Result.success(messageId)
            }
        }

        val processor = MediaUploadProcessor(db.mediaUploadDao(), transport, stubMessaging, e2eeManager = mgr)
        val outcome = processor.runAttempt("up_e2ee_1")
        assertEquals(UploadAttemptOutcome.Success, outcome)
        assertEquals("application/octet-stream", uploadedMime)
        assertTrue(uploadedFileName?.endsWith(".enc") == true)
        assertNotNull(sentKey)
        assertNotNull(sentSha)
        assertNotNull(wrappedKeyInRoom)
        assertNotEquals(sentKey, wrappedKeyInRoom)
        assertFalse(File(tempDir, "up_e2ee_1.enc").exists())
        assertFalse(uploadedCipherCopy!!.contentEquals(plainBytes))

        val reEncrypted = File(tempDir, "downloaded.enc").apply { writeBytes(uploadedCipherCopy!!) }
        val reDecrypted = File(tempDir, "downloaded.jpg")
        mgr.decryptMediaFile(reEncrypted, reDecrypted, "dm_alice_bob", "up_e2ee_1", sentKey!!, sentSha!!).getOrThrow()
        assertArrayEquals(plainBytes, reDecrypted.readBytes())
    }

    @Test
    fun `missing recipient key fails closed with MissingRecipientKeyException`() = runBlocking {
        val gateway = FakeKeyBundleGateway()
        val aliceMgr = E2eeManager(newDb().e2eeDao(), gateway, InMemoryLocalKeyWrapper())
        aliceMgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()

        val res = aliceMgr.encryptMessageForMembers(
            senderUid = "alice",
            conversationId = "dm_alice_ghost",
            messageId = "m_fail",
            messageType = "text",
            memberUids = listOf("alice", "ghost"),
            payload = DecryptedMessagePayload(body = "Must not downgrade")
        )
        assertTrue(res.isFailure)
        val ex = res.exceptionOrNull()
        assertTrue(ex is MissingRecipientKeyException)
        assertEquals(listOf("ghost"), (ex as MissingRecipientKeyException).missingUids)
    }

    @Test
    fun `wipeAllForUser erases only target user identity, peers, cache, bundle, and wrapper key`() = runBlocking {
        val sharedDb = newDb()
        val gateway = FakeKeyBundleGateway()
        val wrapper = InMemoryLocalKeyWrapper()
        val mgr = E2eeManager(sharedDb.e2eeDao(), gateway, wrapper)

        mgr.ensureIdentityReady("alice", forcePublish = true).getOrThrow()
        mgr.ensureIdentityReady("bob", forcePublish = true).getOrThrow()
        val env = mgr.encryptMessageForMembers(
            "alice", "dm_alice_bob", "m1", "text", listOf("alice", "bob"), DecryptedMessagePayload(body = "Hello")
        ).getOrThrow()
        val wire = EnvelopeToWireMessage("dm_alice_bob", "m1", "alice", listOf("alice", "bob"), env)
        mgr.decryptMessage("bob", wire)

        assertNotNull(sharedDb.e2eeDao().getIdentity("alice"))
        assertNotNull(sharedDb.e2eeDao().getTrustedPeer("alice", "bob"))
        assertNotNull(sharedDb.e2eeDao().getCachedMessage("alice", "m1"))
        assertNotNull(gateway.getPublicKeyBundle("alice"))
        assertTrue(wrapper.hasKey("identity_alice"))

        mgr.wipeAllForUser("alice")

        assertNull(sharedDb.e2eeDao().getIdentity("alice"))
        assertNull(sharedDb.e2eeDao().getTrustedPeer("alice", "bob"))
        assertNull(sharedDb.e2eeDao().getCachedMessage("alice", "m1"))
        assertNull(gateway.getPublicKeyBundle("alice"))
        assertFalse(wrapper.hasKey("identity_alice"))

        // Bob's local data, cached decrypted message, remote bundle, and wrapper key remain intact.
        assertNotNull(sharedDb.e2eeDao().getIdentity("bob"))
        assertNotNull(sharedDb.e2eeDao().getTrustedPeer("bob", "alice"))
        assertNotNull(sharedDb.e2eeDao().getCachedMessage("bob", "m1"))
        assertNotNull(gateway.getPublicKeyBundle("bob"))
        assertTrue(wrapper.hasKey("identity_bob"))
    }

    @Test
    fun `local DAOs isolate records by ownerUid and Validators enforce hardened URL, MIME, and invite checks`() = runBlocking {
        val db = newDb()

        // Composite PK keeps both users' drafts for the same conversationId separate.
        db.draftDao().upsertDraft(DraftEntity("dm_shared", "alice", "Alice draft", 10L))
        db.draftDao().upsertDraft(DraftEntity("dm_shared", "bob", "Bob draft", 20L))
        assertEquals("Alice draft", db.draftDao().getDraft("alice", "dm_shared")?.body)
        assertEquals("Bob draft", db.draftDao().getDraft("bob", "dm_shared")?.body)

        // LocalMediaDao owner scoping
        db.localMediaDao().upsert(
            LocalMediaEntity("lm_1", "alice", "image", "a.jpg", "image/jpeg", "/tmp/a.jpg", 100L, 0L, 10L)
        )
        assertNull(db.localMediaDao().getByIdForUser("bob", "lm_1"))
        db.localMediaDao().deleteByIdForUser("bob", "lm_1")
        assertNotNull(db.localMediaDao().getByIdForUser("alice", "lm_1"))

        // PendingMessageDao owner scoping
        db.pendingMessageDao().upsert(
            PendingMessageEntity("pm_1", "alice", "dm_shared", "Queued", null, null, null, 10L)
        )
        assertNull(db.pendingMessageDao().getByIdForUser("bob", "pm_1"))
        db.pendingMessageDao().deleteByIdForUser("bob", "pm_1")
        assertNotNull(db.pendingMessageDao().getByIdForUser("alice", "pm_1"))

        // Hardened Validators checks
        assertFalse(Validators.isSafeHttpsUrl("https://trusted.example.com@evil.example.com/pic.png"))
        assertFalse(Validators.isSafeHttpsUrl("http://example.com/pic.png"))
        assertTrue(Validators.isSafeHttpsUrl("https://lh3.googleusercontent.com/a/avatar=s96-c"))

        assertFalse(Validators.isAllowedExternalOpenMime("application/vnd.android.package-archive"))
        assertFalse(Validators.isAllowedExternalOpenMime("text/html"))
        assertFalse(Validators.isAllowedExternalOpenMime("*/*"))
        assertTrue(Validators.isAllowedExternalOpenMime("application/pdf"))

        assertEquals(16, Validators.generateInviteCode().length)
        assertEquals(64, E2eeCryptoEngine.sha256Hex("check").length)
    }

    private class FakeKeyBundleGateway : KeyBundleGateway {
        private val store = ConcurrentHashMap<String, PublicKeyBundle>()

        override suspend fun getPublicKeyBundle(uid: String): PublicKeyBundle? = store[uid]

        override suspend fun publishPublicKeyBundle(
            uid: String,
            keyVersion: Int,
            deviceId: String,
            hpkePublicKeyB64: String,
            signingPublicKeyB64: String,
            fingerprint: String
        ): Result<Unit> {
            store[uid] = PublicKeyBundle(
                id = uid,
                uid = uid,
                protocol = E2eeConstants.PROTOCOL_NAME,
                keyVersion = keyVersion,
                deviceId = deviceId,
                hpkePublicKeyB64 = hpkePublicKeyB64,
                signingPublicKeyB64 = signingPublicKeyB64,
                fingerprint = fingerprint
            )
            return Result.success(Unit)
        }

        override suspend fun deletePublicKeyBundle(uid: String): Result<Unit> {
            store.remove(uid)
            return Result.success(Unit)
        }
    }

    private class InMemoryLocalKeyWrapper : LocalKeyWrapper {
        private val keys = ConcurrentHashMap<String, SecretKey>()
        private val rng = SecureRandom()

        fun hasKey(alias: String): Boolean = keys.containsKey(alias)

        private fun getOrCreate(alias: String): SecretKey = keys.computeIfAbsent(alias) {
            KeyGenerator.getInstance("AES").apply { init(256, rng) }.generateKey()
        }

        override fun encrypt(alias: String, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreate(alias), GCMParameterSpec(128, iv))
            if (associatedData.isNotEmpty()) cipher.updateAAD(associatedData)
            val ct = cipher.doFinal(plaintext)
            return ByteArray(1 + iv.size + ct.size).apply {
                this[0] = iv.size.toByte()
                System.arraycopy(iv, 0, this, 1, iv.size)
                System.arraycopy(ct, 0, this, 1 + iv.size, ct.size)
            }
        }

        override fun decrypt(alias: String, ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
            val key = keys[alias] ?: throw GeneralSecurityException("Missing key for alias $alias")
            val ivLen = ciphertext[0].toInt() and 0xFF
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, ciphertext, 1, ivLen))
            if (associatedData.isNotEmpty()) cipher.updateAAD(associatedData)
            return cipher.doFinal(ciphertext, 1 + ivLen, ciphertext.size - 1 - ivLen)
        }

        override fun deleteKey(alias: String) {
            keys.remove(alias)
        }
    }

    private open class StubMessagingGateway : MessagingGateway {
        override fun observeConversations(uid: String): Flow<List<Conversation>> = emptyFlow()
        override fun observeConversation(conversationId: String, uid: String): Flow<Conversation?> = emptyFlow()
        override fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> = emptyFlow()
        override fun observeMessages(conversationId: String, uid: String, limit: Long): Flow<List<Message>> = emptyFlow()
        override fun observeTyping(conversationId: String, uid: String): Flow<List<TypingStatus>> = emptyFlow()
        override suspend fun getConversationFresh(conversationId: String): Conversation? = null
        override suspend fun getOrCreateDirectConversation(otherUid: String): Result<String> = Result.failure(UnsupportedOperationException())
        override suspend fun getOrCreateSavedConversation(): Result<String> = Result.failure(UnsupportedOperationException())
        override suspend fun createGroupConversation(title: String, description: String, initialMemberUids: List<String>, creatorName: String, communityId: String?): Result<String> = Result.failure(UnsupportedOperationException())
        override suspend fun sendMessage(
            conversationId: String, senderName: String, memberUids: List<String>, body: String, type: String,
            messageId: String, replyToId: String?, replyToPreview: String?, forwarded: Boolean,
            locationLat: Double?, locationLng: Double?, locationLabel: String?, pollQuestion: String?,
            pollOptions: List<String>?, localMediaId: String?, mediaUrl: String?, mediaStoragePath: String?,
            mediaMimeType: String?, mediaFileName: String?, mediaSizeBytes: Long?, mediaDurationSec: Long?,
            expiresAtMs: Long?, scheduledForMs: Long?, clientCreatedAtMs: Long, clientSeq: Long,
            e2eeMediaKeyB64: String?, e2eeMediaSha256B64: String?,
            quizCorrectOption: Int?, quizExplanation: String?, stickerId: String?
        ): Result<String> = Result.success(messageId)
        override suspend fun editMessage(conversationId: String, message: Message, newBody: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMessageForEveryone(conversationId: String, messageId: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMessageForMe(conversationId: String, message: Message): Result<Unit> = Result.success(Unit)
        override suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit> = Result.success(Unit)
        override suspend fun togglePinMessage(conversationId: String, message: Message): Result<Unit> = Result.success(Unit)
        override suspend fun votePoll(conversationId: String, message: Message, optionIndex: Int): Result<Unit> = Result.success(Unit)
        override suspend fun fetchUndeliveredIncomingIds(conversationId: String, uid: String, limit: Long): List<String> = emptyList()
        override suspend fun markMessagesDelivered(conversationId: String, messageIds: List<String>): Result<Unit> = Result.success(Unit)
        override suspend fun markMessagesRead(conversationId: String, messageIds: List<String>, sendReadReceipts: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun setTyping(conversationId: String, displayName: String, memberUids: List<String>, typing: Boolean) = Unit
        override suspend fun updateChatPref(conversationId: String, pinned: Boolean?, archived: Boolean?, muted: Boolean?, clearedBeforeMs: Long?, unreadCount: Long?, markReadNow: Boolean, folder: String?, clearFolder: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun updateGroupDetails(conversationId: String, title: String, description: String, announcement: String?, disappearingSeconds: Long): Result<Unit> = Result.success(Unit)
        override suspend fun updateDisappearingTimer(conversationId: String, seconds: Long): Result<Unit> = Result.success(Unit)
        override suspend fun updateGroupMembership(conversationId: String, memberUids: List<String>, adminUids: List<String>, moderatorUids: List<String>): Result<Unit> = Result.success(Unit)
        override suspend fun leaveGroup(conversation: Conversation): Result<Unit> = Result.success(Unit)
        override suspend fun createGroupInvite(conversation: Conversation): Result<String> = Result.failure(UnsupportedOperationException())
        override suspend fun requestJoinByInviteCode(codeRaw: String, username: String, displayName: String): Result<String> = Result.failure(UnsupportedOperationException())
        override fun observePendingJoinRequests(conversationId: String, uid: String): Flow<List<JoinRequest>> = emptyFlow()
        override suspend fun reviewJoinRequest(conversation: Conversation, request: JoinRequest, approve: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun searchMessagesInConversations(conversations: List<Conversation>, uid: String, query: String): List<Pair<Conversation, Message>> = emptyList()
    }
}
