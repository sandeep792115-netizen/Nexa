package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.nexa.core.database.DraftEntity
import com.example.nexa.core.database.E2eeIdentityEntity
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.database.filterUnconfirmedMediaUploads
import com.example.nexa.domain.model.MediaUploadStatus
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PendingMessageStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexaDatabaseRobolectricTest {

    private lateinit var db: NexaDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `draft dao isolates users and supports upsert and delete`() = runBlocking {
        db.draftDao().upsertDraft(DraftEntity("conv_1", "user_a", "Hello draft", 10L))
        db.draftDao().upsertDraft(DraftEntity("conv_2", "user_b", "Other user", 20L))

        val loadedA = db.draftDao().getDraft("user_a", "conv_1")
        assertEquals("Hello draft", loadedA?.body)
        assertNull(db.draftDao().getDraft("user_b", "conv_1"))

        val listA = db.draftDao().observeDrafts("user_a").first()
        assertEquals(1, listA.size)

        db.draftDao().deleteDraft("user_a", "conv_1")
        assertNull(db.draftDao().getDraft("user_a", "conv_1"))
    }

    @Test
    fun `pending message dao preserves order and removes delivered messages`() = runBlocking {
        val first = PendingMessageEntity("msg_1", "u1", "c1", "First", null, null, "Offline", 100L)
        val second = PendingMessageEntity("msg_2", "u1", "c1", "Second", null, null, "Offline", 200L)
        db.pendingMessageDao().upsert(second)
        db.pendingMessageDao().upsert(first)

        val queued = db.pendingMessageDao().observeForConversation("u1", "c1").first()
        assertEquals(listOf("msg_1", "msg_2"), queued.map { it.messageId })

        db.pendingMessageDao().deleteById("msg_1")
        val remaining = db.pendingMessageDao().getAllForUser("u1")
        assertEquals(listOf("msg_2"), remaining.map { it.messageId })
    }

    @Test
    fun `local media dao saves looks up and deletes entries`() = runBlocking {
        val media = LocalMediaEntity(
            mediaId = "vn_123",
            ownerUid = "u1",
            kind = "voice",
            fileName = "vn_123.m4a",
            mimeType = "audio/mp4",
            localPath = "/tmp/vn_123.m4a",
            sizeBytes = 4096L,
            durationSeconds = 5L,
            createdAtMs = 300L
        )
        db.localMediaDao().upsert(media)
        val fetched = db.localMediaDao().getById("vn_123")
        assertNotNull(fetched)
        assertEquals(5L, fetched?.durationSeconds)

        db.localMediaDao().deleteById("vn_123")
        assertNull(db.localMediaDao().getById("vn_123"))
    }

    @Test
    fun `pending message dao breaks timestamp ties with clientSeq and resets stuck sending rows`() = runBlocking {
        val dao = db.pendingMessageDao()
        dao.upsert(PendingMessageEntity("m_b", "u1", "c1", "Second", null, null, null, 100L, clientSeq = 2L, status = PendingMessageStatus.SENDING))
        dao.upsert(PendingMessageEntity("m_a", "u1", "c1", "First", null, null, null, 100L, clientSeq = 1L, status = PendingMessageStatus.FAILED, retryCount = 3))
        dao.upsert(PendingMessageEntity("m_perm", "u1", "c1", "Removed", null, null, "Removed", 101L, clientSeq = 3L, status = PendingMessageStatus.PERMANENT_FAILED, retryCount = 1))

        val ordered = dao.getAllForUser("u1")
        assertEquals(listOf("m_a", "m_b", "m_perm"), ordered.map { it.messageId })

        dao.resetStuckSending("u1")
        assertEquals(PendingMessageStatus.QUEUED, dao.getById("m_b")?.status)
        assertEquals(PendingMessageStatus.FAILED, dao.getById("m_a")?.status)

        dao.resetTransientRetryCounts("u1")
        assertEquals(0, dao.getById("m_a")?.retryCount)
        assertEquals(0, dao.getById("m_b")?.retryCount)
        assertEquals(1, dao.getById("m_perm")?.retryCount)
        assertEquals(PendingMessageStatus.PERMANENT_FAILED, dao.getById("m_perm")?.status)
    }

    @Test
    fun `migration 1 to 2 preserves existing v1 rows and passes Room schema validation`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "nexa_migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        try {
            val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS drafts (" +
                    "conversationId TEXT NOT NULL, ownerUid TEXT NOT NULL, " +
                    "body TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(conversationId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS pending_messages (" +
                    "messageId TEXT NOT NULL, ownerUid TEXT NOT NULL, conversationId TEXT NOT NULL, " +
                    "body TEXT NOT NULL, replyToId TEXT, replyToPreview TEXT, " +
                    "failedReason TEXT, createdAtMs INTEGER NOT NULL, PRIMARY KEY(messageId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS local_media (" +
                    "mediaId TEXT NOT NULL, ownerUid TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "fileName TEXT NOT NULL, mimeType TEXT NOT NULL, localPath TEXT NOT NULL, " +
                    "sizeBytes INTEGER NOT NULL, durationSeconds INTEGER NOT NULL, " +
                    "createdAtMs INTEGER NOT NULL, PRIMARY KEY(mediaId))"
            )
            sqlite.execSQL(
                "INSERT INTO pending_messages VALUES (" +
                    "'msg_legacy_1', 'alice', 'dm_alice_bob', 'Hello offline', 'msg_0', 'Bob: Hi', 'Offline', 1700000000000)"
            )
            sqlite.execSQL("INSERT INTO drafts VALUES ('dm_alice_bob', 'alice', 'Draft text', 1700000000100)")
            sqlite.version = 1
            sqlite.close()

            val migrated = Room.databaseBuilder(context, NexaDatabase::class.java, dbName)
                .addMigrations(NexaDatabase.MIGRATION_1_2, NexaDatabase.MIGRATION_2_3, NexaDatabase.MIGRATION_3_4)
                .allowMainThreadQueries()
                .build()
            try {
                val pending = migrated.pendingMessageDao().getById("msg_legacy_1")
                assertNotNull(pending)
                assertEquals("Hello offline", pending?.body)
                assertEquals("msg_0", pending?.replyToId)
                assertEquals(PendingMessageStatus.QUEUED, pending?.status)
                assertEquals(0, pending?.retryCount)
                assertEquals(0L, pending?.clientSeq)
                assertNull(pending?.expiresAtMs)
                assertNull(pending?.scheduledForMs)
                assertEquals("", pending?.memberUidsCsv)
                assertEquals(emptyList<String>(), pending?.parsedMemberUids())

                val draft = migrated.draftDao().getDraft("alice", "dm_alice_bob")
                assertEquals("Draft text", draft?.body)
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 2 to 3 preserves v2 rows and creates media_uploads table`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "nexa_migration_v2_v3_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        try {
            val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS drafts (" +
                    "conversationId TEXT NOT NULL, ownerUid TEXT NOT NULL, " +
                    "body TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(conversationId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS pending_messages (" +
                    "messageId TEXT NOT NULL, ownerUid TEXT NOT NULL, conversationId TEXT NOT NULL, " +
                    "body TEXT NOT NULL, replyToId TEXT, replyToPreview TEXT, failedReason TEXT, " +
                    "createdAtMs INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'queued', " +
                    "retryCount INTEGER NOT NULL DEFAULT 0, clientSeq INTEGER NOT NULL DEFAULT 0, " +
                    "expiresAtMs INTEGER, scheduledForMs INTEGER, memberUidsCsv TEXT NOT NULL DEFAULT '', " +
                    "PRIMARY KEY(messageId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS local_media (" +
                    "mediaId TEXT NOT NULL, ownerUid TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "fileName TEXT NOT NULL, mimeType TEXT NOT NULL, localPath TEXT NOT NULL, " +
                    "sizeBytes INTEGER NOT NULL, durationSeconds INTEGER NOT NULL, " +
                    "createdAtMs INTEGER NOT NULL, PRIMARY KEY(mediaId))"
            )
            sqlite.execSQL(
                "INSERT INTO pending_messages VALUES (" +
                    "'msg_v2_1', 'alice', 'dm_alice_bob', 'Still queued', NULL, NULL, NULL, " +
                    "1700000000500, 'queued', 1, 7, NULL, NULL, 'alice,bob')"
            )
            sqlite.version = 2
            sqlite.close()

            val migrated = Room.databaseBuilder(context, NexaDatabase::class.java, dbName)
                .addMigrations(NexaDatabase.MIGRATION_2_3, NexaDatabase.MIGRATION_3_4)
                .allowMainThreadQueries()
                .build()
            try {
                val pending = migrated.pendingMessageDao().getById("msg_v2_1")
                assertNotNull(pending)
                assertEquals("Still queued", pending?.body)
                assertEquals(listOf("alice", "bob"), pending?.parsedMemberUids())

                val upload = sampleUpload("up_1", "alice", "dm_alice_bob", 100L)
                migrated.mediaUploadDao().upsert(upload)
                val loaded = migrated.mediaUploadDao().getById("up_1")
                assertNotNull(loaded)
                assertEquals("photo.jpg", loaded?.fileName)
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 3 to 4 preserves rows, isolates drafts per ownerUid, and creates E2EE tables`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "nexa_migration_v3_v4_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        try {
            val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS drafts (" +
                    "conversationId TEXT NOT NULL, ownerUid TEXT NOT NULL, " +
                    "body TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(conversationId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS pending_messages (" +
                    "messageId TEXT NOT NULL, ownerUid TEXT NOT NULL, conversationId TEXT NOT NULL, " +
                    "body TEXT NOT NULL, replyToId TEXT, replyToPreview TEXT, failedReason TEXT, " +
                    "createdAtMs INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'queued', " +
                    "retryCount INTEGER NOT NULL DEFAULT 0, clientSeq INTEGER NOT NULL DEFAULT 0, " +
                    "expiresAtMs INTEGER, scheduledForMs INTEGER, memberUidsCsv TEXT NOT NULL DEFAULT '', " +
                    "PRIMARY KEY(messageId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS local_media (" +
                    "mediaId TEXT NOT NULL, ownerUid TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "fileName TEXT NOT NULL, mimeType TEXT NOT NULL, localPath TEXT NOT NULL, " +
                    "sizeBytes INTEGER NOT NULL, durationSeconds INTEGER NOT NULL, " +
                    "createdAtMs INTEGER NOT NULL, PRIMARY KEY(mediaId))"
            )
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS media_uploads (" +
                    "uploadId TEXT NOT NULL, ownerUid TEXT NOT NULL, conversationId TEXT NOT NULL, " +
                    "senderName TEXT NOT NULL, memberUidsCsv TEXT NOT NULL, messageType TEXT NOT NULL, " +
                    "localFilePath TEXT NOT NULL, fileName TEXT NOT NULL, mimeType TEXT NOT NULL, " +
                    "sizeBytes INTEGER NOT NULL, durationSec INTEGER NOT NULL, caption TEXT NOT NULL, " +
                    "replyToId TEXT, replyToPreview TEXT, expiresAtMs INTEGER, status TEXT NOT NULL, " +
                    "bytesTransferred INTEGER NOT NULL, totalBytes INTEGER NOT NULL, downloadUrl TEXT, " +
                    "storagePath TEXT, retryCount INTEGER NOT NULL, errorMessage TEXT, " +
                    "createdAtMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(uploadId))"
            )
            sqlite.execSQL("INSERT INTO drafts VALUES ('dm_1', 'alice', 'Alice draft', 1000)")
            sqlite.execSQL(
                "INSERT INTO media_uploads VALUES (" +
                    "'up_v3', 'alice', 'dm_1', 'Alice', 'alice,bob', 'image', '/tmp/a.jpg', 'a.jpg', " +
                    "'image/jpeg', 512, 0, '', NULL, NULL, NULL, 'queued', 0, 512, NULL, NULL, 0, NULL, 1000, 1000)"
            )
            sqlite.version = 3
            sqlite.close()

            val migrated = Room.databaseBuilder(context, NexaDatabase::class.java, dbName)
                .addMigrations(NexaDatabase.MIGRATION_3_4)
                .allowMainThreadQueries()
                .build()
            try {
                // Both accounts can hold distinct drafts for the same conversationId after v4 composite PK.
                migrated.draftDao().upsertDraft(DraftEntity("dm_1", "bob", "Bob draft", 2000))
                assertEquals("Alice draft", migrated.draftDao().getDraft("alice", "dm_1")?.body)
                assertEquals("Bob draft", migrated.draftDao().getDraft("bob", "dm_1")?.body)

                val upload = migrated.mediaUploadDao().getById("up_v3")
                assertNotNull(upload)
                assertNull(upload?.e2eeMediaKeyWrappedB64)
                assertNull(upload?.e2eeMediaSha256B64)

                val identity = E2eeIdentityEntity(
                    ownerUid = "alice",
                    keyVersion = 1,
                    deviceId = "dev_1",
                    hpkePrivateEncryptedB64 = "enc_hpke",
                    signingPrivateEncryptedB64 = "enc_sign",
                    hpkePublicKeyB64 = "pub_hpke",
                    signingPublicKeyB64 = "pub_sign",
                    fingerprint = "a".repeat(64),
                    publishedToServer = true,
                    createdAtMs = 3000L,
                    updatedAtMs = 3000L
                )
                migrated.e2eeDao().upsertIdentity(identity)
                assertEquals(identity, migrated.e2eeDao().getIdentity("alice"))
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `media upload dao tracks progress, markUploaded, resetStuckUploading, filtering, and deletion`() = runBlocking {
        val dao = db.mediaUploadDao()
        val u1 = sampleUpload("up_1", "alice", "c1", 100L)
        val u2 = sampleUpload("up_2", "alice", "c1", 200L)
        val u3 = sampleUpload("up_3", "bob", "c1", 150L)
        dao.upsert(u2)
        dao.upsert(u1)
        dao.upsert(u3)

        val observed = dao.observeForConversation("alice", "c1").first()
        assertEquals(listOf("up_1", "up_2"), observed.map { it.uploadId })

        dao.updateProgress("up_1", 512L, 1024L, 120L)
        val afterProg = dao.getById("up_1")
        assertEquals(MediaUploadStatus.UPLOADING, afterProg?.status)
        assertEquals(512L, afterProg?.bytesTransferred)
        assertEquals(0.5f, afterProg?.progressFraction() ?: 0f, 0.01f)

        val safeUrl = "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/x.jpg?alt=media"
        dao.markUploaded("up_2", safeUrl, "conversations/c1/messages/alice/up_2.jpg", 220L)
        val afterUpload = dao.getById("up_2")
        assertEquals(MediaUploadStatus.SENDING_MESSAGE, afterUpload?.status)
        assertEquals(safeUrl, afterUpload?.downloadUrl)
        assertEquals(1f, afterUpload?.progressFraction() ?: 0f, 0.01f)

        dao.resetStuckUploading("alice", 300L)
        assertEquals(MediaUploadStatus.QUEUED, dao.getById("up_1")?.status)
        assertEquals(MediaUploadStatus.QUEUED, dao.getById("up_2")?.status)
        assertEquals(safeUrl, dao.getById("up_2")?.downloadUrl)

        val allAlice = listOf(
            dao.getById("up_1")!!,
            dao.getById("up_2")!!,
            sampleUpload("up_cancel", "alice", "c1", 250L, status = MediaUploadStatus.CANCELLED)
        )
        val filtered = filterUnconfirmedMediaUploads(
            remoteMessages = listOf(Message(id = "up_1")),
            uploads = allAlice
        )
        assertEquals(listOf("up_2"), filtered.map { it.uploadId })

        dao.deleteById("up_1")
        assertNull(dao.getById("up_1"))

        dao.deleteAllForUser("alice")
        assertEquals(emptyList<MediaUploadEntity>(), dao.getAllForUser("alice"))
        assertEquals(1, dao.getAllForUser("bob").size)
    }

    private fun sampleUpload(
        id: String,
        owner: String,
        convId: String,
        createdAt: Long,
        status: String = MediaUploadStatus.QUEUED
    ) = MediaUploadEntity(
        uploadId = id,
        ownerUid = owner,
        conversationId = convId,
        senderName = "Alice",
        memberUidsCsv = "alice,bob",
        messageType = "image",
        localFilePath = "/tmp/$id.jpg",
        fileName = "photo.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 1024L,
        durationSec = 0L,
        caption = "",
        replyToId = null,
        replyToPreview = null,
        expiresAtMs = null,
        status = status,
        bytesTransferred = 0L,
        totalBytes = 1024L,
        downloadUrl = null,
        storagePath = null,
        retryCount = 0,
        errorMessage = null,
        createdAtMs = createdAt,
        updatedAtMs = createdAt
    )
}
