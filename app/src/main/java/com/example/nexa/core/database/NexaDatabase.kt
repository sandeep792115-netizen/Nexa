package com.example.nexa.core.database

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.nexa.domain.model.MediaUploadStatus
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PendingMessageStatus
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "drafts", primaryKeys = ["ownerUid", "conversationId"])
data class DraftEntity(
    val conversationId: String,
    val ownerUid: String,
    val body: String,
    val updatedAtMs: Long
)

@Entity(tableName = "pending_messages")
data class PendingMessageEntity(
    @PrimaryKey val messageId: String,
    val ownerUid: String,
    val conversationId: String,
    val body: String,
    val replyToId: String?,
    val replyToPreview: String?,
    val failedReason: String?,
    val createdAtMs: Long,
    @ColumnInfo(defaultValue = "'queued'") val status: String = PendingMessageStatus.QUEUED,
    @ColumnInfo(defaultValue = "0") val retryCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val clientSeq: Long = 0L,
    val expiresAtMs: Long? = null,
    val scheduledForMs: Long? = null,
    @ColumnInfo(defaultValue = "''") val memberUidsCsv: String = ""
) {
    fun parsedMemberUids(): List<String> =
        memberUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

fun filterUnconfirmedPendingMessages(
    remoteMessages: List<Message>,
    pendingMessages: List<PendingMessageEntity>
): List<PendingMessageEntity> {
    if (pendingMessages.isEmpty()) return emptyList()
    val remoteIds = remoteMessages.mapTo(HashSet(remoteMessages.size)) { it.id }
    return pendingMessages.filter { it.messageId !in remoteIds }
}

@Entity(tableName = "local_media")
data class LocalMediaEntity(
    @PrimaryKey val mediaId: String,
    val ownerUid: String,
    val kind: String, // "voice" | "image" | "document"
    val fileName: String,
    val mimeType: String,
    val localPath: String,
    val sizeBytes: Long,
    val durationSeconds: Long,
    val createdAtMs: Long
)

@Entity(tableName = "media_uploads")
data class MediaUploadEntity(
    @PrimaryKey val uploadId: String,
    val ownerUid: String,
    val conversationId: String,
    val senderName: String,
    val memberUidsCsv: String,
    val messageType: String,
    val localFilePath: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationSec: Long,
    val caption: String,
    val replyToId: String?,
    val replyToPreview: String?,
    val expiresAtMs: Long?,
    val status: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val downloadUrl: String?,
    val storagePath: String?,
    val retryCount: Int,
    val errorMessage: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val e2eeMediaKeyWrappedB64: String? = null,
    val e2eeMediaSha256B64: String? = null
) {
    fun parsedMemberUids(): List<String> =
        memberUidsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun progressFraction(): Float {
        if (status == MediaUploadStatus.SENDING_MESSAGE) return 1f
        val denom = if (totalBytes > 0L) totalBytes else sizeBytes
        if (denom <= 0L) return 0f
        return (bytesTransferred.toDouble() / denom.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}

@Entity(tableName = "e2ee_identities")
data class E2eeIdentityEntity(
    @PrimaryKey val ownerUid: String,
    val keyVersion: Int,
    val deviceId: String,
    val hpkePrivateEncryptedB64: String,
    val signingPrivateEncryptedB64: String,
    val hpkePublicKeyB64: String,
    val signingPublicKeyB64: String,
    val fingerprint: String,
    val publishedToServer: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "e2ee_trusted_peers", primaryKeys = ["ownerUid", "peerUid"])
data class E2eeTrustedPeerEntity(
    val ownerUid: String,
    val peerUid: String,
    val keyVersion: Int,
    val hpkePublicKeyB64: String,
    val signingPublicKeyB64: String,
    val fingerprint: String,
    val verified: Boolean,
    val keyChanged: Boolean,
    val previousFingerprint: String?,
    val updatedAtMs: Long
)

@Entity(tableName = "e2ee_decrypted_cache", primaryKeys = ["ownerUid", "messageId"])
data class E2eeDecryptedCacheEntity(
    val ownerUid: String,
    val messageId: String,
    val conversationId: String,
    val ciphertextHash: String,
    val payloadEncryptedB64: String,
    val status: String,
    val updatedAtMs: Long
)

fun filterUnconfirmedMediaUploads(
    remoteMessages: List<Message>,
    uploads: List<MediaUploadEntity>
): List<MediaUploadEntity> {
    if (uploads.isEmpty()) return emptyList()
    val remoteIds = remoteMessages.mapTo(HashSet(remoteMessages.size)) { it.id }
    return uploads.filter { it.uploadId !in remoteIds && it.status != MediaUploadStatus.CANCELLED }
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE ownerUid = :uid")
    fun observeDrafts(uid: String): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE ownerUid = :uid AND conversationId = :conversationId LIMIT 1")
    suspend fun getDraft(uid: String, conversationId: String): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE ownerUid = :uid AND conversationId = :conversationId")
    suspend fun deleteDraft(uid: String, conversationId: String)

    @Query("DELETE FROM drafts WHERE ownerUid = :uid")
    suspend fun deleteAllForUser(uid: String)
}

@Dao
interface PendingMessageDao {
    @Query("SELECT * FROM pending_messages WHERE ownerUid = :uid AND conversationId = :conversationId ORDER BY createdAtMs ASC, clientSeq ASC, messageId ASC")
    fun observeForConversation(uid: String, conversationId: String): Flow<List<PendingMessageEntity>>

    @Query("SELECT * FROM pending_messages WHERE ownerUid = :uid ORDER BY createdAtMs ASC, clientSeq ASC, messageId ASC")
    fun observeAllForUser(uid: String): Flow<List<PendingMessageEntity>>

    @Query("SELECT * FROM pending_messages WHERE ownerUid = :uid ORDER BY createdAtMs ASC, clientSeq ASC, messageId ASC")
    suspend fun getAllForUser(uid: String): List<PendingMessageEntity>

    @Query("SELECT * FROM pending_messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getById(messageId: String): PendingMessageEntity?

    @Query("SELECT * FROM pending_messages WHERE ownerUid = :uid AND messageId = :messageId LIMIT 1")
    suspend fun getByIdForUser(uid: String, messageId: String): PendingMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingMessageEntity)

    @Query("UPDATE pending_messages SET status = :status, failedReason = :failedReason, retryCount = :retryCount WHERE messageId = :messageId")
    suspend fun updateStatus(messageId: String, status: String, failedReason: String?, retryCount: Int)

    @Query("UPDATE pending_messages SET status = 'queued', failedReason = NULL WHERE ownerUid = :uid AND status = 'sending'")
    suspend fun resetStuckSending(uid: String)

    @Query("UPDATE pending_messages SET retryCount = 0 WHERE ownerUid = :uid AND status IN ('queued', 'failed')")
    suspend fun resetTransientRetryCounts(uid: String)

    @Query("DELETE FROM pending_messages WHERE messageId = :messageId")
    suspend fun deleteById(messageId: String)

    @Query("DELETE FROM pending_messages WHERE ownerUid = :uid AND messageId = :messageId")
    suspend fun deleteByIdForUser(uid: String, messageId: String)

    @Query("DELETE FROM pending_messages WHERE ownerUid = :uid")
    suspend fun deleteAllForUser(uid: String)
}

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media WHERE ownerUid = :uid ORDER BY createdAtMs DESC")
    fun observeAllForUser(uid: String): Flow<List<LocalMediaEntity>>

    @Query("SELECT * FROM local_media WHERE ownerUid = :uid")
    suspend fun getAllForUser(uid: String): List<LocalMediaEntity>

    @Query("SELECT * FROM local_media WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getById(mediaId: String): LocalMediaEntity?

    @Query("SELECT * FROM local_media WHERE ownerUid = :uid AND mediaId = :mediaId LIMIT 1")
    suspend fun getByIdForUser(uid: String, mediaId: String): LocalMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalMediaEntity)

    @Query("DELETE FROM local_media WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: String)

    @Query("DELETE FROM local_media WHERE ownerUid = :uid AND mediaId = :mediaId")
    suspend fun deleteByIdForUser(uid: String, mediaId: String)

    @Query("DELETE FROM local_media WHERE ownerUid = :uid")
    suspend fun deleteAllForUser(uid: String)
}

@Dao
interface MediaUploadDao {
    @Query("SELECT * FROM media_uploads WHERE ownerUid = :uid AND conversationId = :conversationId ORDER BY createdAtMs ASC, uploadId ASC")
    fun observeForConversation(uid: String, conversationId: String): Flow<List<MediaUploadEntity>>

    @Query("SELECT * FROM media_uploads WHERE ownerUid = :uid ORDER BY createdAtMs ASC, uploadId ASC")
    fun observeAllForUser(uid: String): Flow<List<MediaUploadEntity>>

    @Query("SELECT * FROM media_uploads WHERE uploadId = :uploadId LIMIT 1")
    suspend fun getById(uploadId: String): MediaUploadEntity?

    @Query("SELECT * FROM media_uploads WHERE ownerUid = :uid AND uploadId = :uploadId LIMIT 1")
    suspend fun getByIdForUser(uid: String, uploadId: String): MediaUploadEntity?

    @Query("SELECT * FROM media_uploads WHERE ownerUid = :uid AND status IN ('queued', 'uploading', 'sending_message', 'failed') ORDER BY createdAtMs ASC")
    suspend fun getPendingForUser(uid: String): List<MediaUploadEntity>

    @Query("SELECT * FROM media_uploads WHERE ownerUid = :uid")
    suspend fun getAllForUser(uid: String): List<MediaUploadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaUploadEntity)

    @Query("UPDATE media_uploads SET status = 'uploading', bytesTransferred = :bytesTransferred, totalBytes = :totalBytes, updatedAtMs = :updatedAtMs WHERE uploadId = :uploadId AND status != 'cancelled'")
    suspend fun updateProgress(uploadId: String, bytesTransferred: Long, totalBytes: Long, updatedAtMs: Long)

    @Query("UPDATE media_uploads SET e2eeMediaKeyWrappedB64 = :wrappedKeyB64, e2eeMediaSha256B64 = :sha256B64, updatedAtMs = :updatedAtMs WHERE uploadId = :uploadId AND status != 'cancelled'")
    suspend fun saveEncryptionMetadata(uploadId: String, wrappedKeyB64: String, sha256B64: String, updatedAtMs: Long)

    @Query("UPDATE media_uploads SET status = 'sending_message', bytesTransferred = totalBytes, downloadUrl = :downloadUrl, storagePath = :storagePath, errorMessage = NULL, updatedAtMs = :updatedAtMs WHERE uploadId = :uploadId AND status != 'cancelled'")
    suspend fun markUploaded(uploadId: String, downloadUrl: String, storagePath: String, updatedAtMs: Long)

    @Query("UPDATE media_uploads SET status = :status, retryCount = :retryCount, errorMessage = :errorMessage, updatedAtMs = :updatedAtMs WHERE uploadId = :uploadId")
    suspend fun updateStatus(uploadId: String, status: String, retryCount: Int, errorMessage: String?, updatedAtMs: Long)

    @Query("UPDATE media_uploads SET status = 'queued', errorMessage = NULL, updatedAtMs = :updatedAtMs WHERE ownerUid = :uid AND status IN ('uploading', 'sending_message')")
    suspend fun resetStuckUploading(uid: String, updatedAtMs: Long)

    @Query("DELETE FROM media_uploads WHERE uploadId = :uploadId")
    suspend fun deleteById(uploadId: String)

    @Query("DELETE FROM media_uploads WHERE ownerUid = :uid AND uploadId = :uploadId")
    suspend fun deleteByIdForUser(uid: String, uploadId: String)

    @Query("DELETE FROM media_uploads WHERE ownerUid = :uid")
    suspend fun deleteAllForUser(uid: String)
}

@Dao
interface E2eeDao {
    @Query("SELECT * FROM e2ee_identities WHERE ownerUid = :ownerUid LIMIT 1")
    suspend fun getIdentity(ownerUid: String): E2eeIdentityEntity?

    @Query("SELECT * FROM e2ee_identities WHERE ownerUid = :ownerUid LIMIT 1")
    fun observeIdentity(ownerUid: String): Flow<E2eeIdentityEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIdentity(entity: E2eeIdentityEntity)

    @Query("DELETE FROM e2ee_identities WHERE ownerUid = :ownerUid")
    suspend fun deleteIdentity(ownerUid: String)

    @Query("SELECT * FROM e2ee_trusted_peers WHERE ownerUid = :ownerUid AND peerUid = :peerUid LIMIT 1")
    suspend fun getTrustedPeer(ownerUid: String, peerUid: String): E2eeTrustedPeerEntity?

    @Query("SELECT * FROM e2ee_trusted_peers WHERE ownerUid = :ownerUid ORDER BY updatedAtMs DESC")
    fun observeTrustedPeers(ownerUid: String): Flow<List<E2eeTrustedPeerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrustedPeer(entity: E2eeTrustedPeerEntity)

    @Query("DELETE FROM e2ee_trusted_peers WHERE ownerUid = :ownerUid")
    suspend fun deleteAllTrustedPeers(ownerUid: String)

    @Query("SELECT * FROM e2ee_decrypted_cache WHERE ownerUid = :ownerUid AND messageId = :messageId LIMIT 1")
    suspend fun getCachedMessage(ownerUid: String, messageId: String): E2eeDecryptedCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedMessage(entity: E2eeDecryptedCacheEntity)

    @Query("DELETE FROM e2ee_decrypted_cache WHERE ownerUid = :ownerUid AND messageId = :messageId")
    suspend fun deleteCachedMessage(ownerUid: String, messageId: String)

    @Query("DELETE FROM e2ee_decrypted_cache WHERE ownerUid = :ownerUid AND conversationId = :conversationId")
    suspend fun deleteCachedForConversation(ownerUid: String, conversationId: String)

    @Query("DELETE FROM e2ee_decrypted_cache WHERE ownerUid = :ownerUid")
    suspend fun deleteAllCachedMessages(ownerUid: String)
}

@Database(
    entities = [
        DraftEntity::class,
        PendingMessageEntity::class,
        LocalMediaEntity::class,
        MediaUploadEntity::class,
        E2eeIdentityEntity::class,
        E2eeTrustedPeerEntity::class,
        E2eeDecryptedCacheEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class NexaDatabase : RoomDatabase() {
    abstract fun draftDao(): DraftDao
    abstract fun pendingMessageDao(): PendingMessageDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun mediaUploadDao(): MediaUploadDao
    abstract fun e2eeDao(): E2eeDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN status TEXT NOT NULL DEFAULT 'queued'")
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN clientSeq INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN expiresAtMs INTEGER")
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN scheduledForMs INTEGER")
                db.execSQL("ALTER TABLE pending_messages ADD COLUMN memberUidsCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_uploads` (
                        `uploadId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `memberUidsCsv` TEXT NOT NULL,
                        `messageType` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `durationSec` INTEGER NOT NULL,
                        `caption` TEXT NOT NULL,
                        `replyToId` TEXT,
                        `replyToPreview` TEXT,
                        `expiresAtMs` INTEGER,
                        `status` TEXT NOT NULL,
                        `bytesTransferred` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `downloadUrl` TEXT,
                        `storagePath` TEXT,
                        `retryCount` INTEGER NOT NULL,
                        `errorMessage` TEXT,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`uploadId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `drafts_new` (
                        `conversationId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`, `conversationId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `drafts_new` (`conversationId`, `ownerUid`, `body`, `updatedAtMs`)
                    SELECT `conversationId`, `ownerUid`, `body`, `updatedAtMs` FROM `drafts`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `drafts`")
                db.execSQL("ALTER TABLE `drafts_new` RENAME TO `drafts`")

                db.execSQL("ALTER TABLE `media_uploads` ADD COLUMN `e2eeMediaKeyWrappedB64` TEXT")
                db.execSQL("ALTER TABLE `media_uploads` ADD COLUMN `e2eeMediaSha256B64` TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `e2ee_identities` (
                        `ownerUid` TEXT NOT NULL,
                        `keyVersion` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `hpkePrivateEncryptedB64` TEXT NOT NULL,
                        `signingPrivateEncryptedB64` TEXT NOT NULL,
                        `hpkePublicKeyB64` TEXT NOT NULL,
                        `signingPublicKeyB64` TEXT NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `publishedToServer` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `e2ee_trusted_peers` (
                        `ownerUid` TEXT NOT NULL,
                        `peerUid` TEXT NOT NULL,
                        `keyVersion` INTEGER NOT NULL,
                        `hpkePublicKeyB64` TEXT NOT NULL,
                        `signingPublicKeyB64` TEXT NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        `keyChanged` INTEGER NOT NULL,
                        `previousFingerprint` TEXT,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`, `peerUid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `e2ee_decrypted_cache` (
                        `ownerUid` TEXT NOT NULL,
                        `messageId` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `ciphertextHash` TEXT NOT NULL,
                        `payloadEncryptedB64` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerUid`, `messageId`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: NexaDatabase? = null

        fun getInstance(context: Context): NexaDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexaDatabase::class.java,
                    "nexa_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
    }
}
