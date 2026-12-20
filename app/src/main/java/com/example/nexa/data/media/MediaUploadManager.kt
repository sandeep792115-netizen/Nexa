package com.example.nexa.data.media

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.MediaUploadDao
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.media.MediaFileStager
import com.example.nexa.core.media.StagedMediaFile
import com.example.nexa.domain.model.MediaUploadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class MediaUploadManager(
    context: Context,
    private val dao: MediaUploadDao,
    private val transport: MediaUploadTransport
) {
    private val appContext = context.applicationContext
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    companion object {
        fun uniqueWorkName(uploadId: String): String = "nexa_upload_$uploadId"
        private const val WORK_TAG_ALL = "nexa_media_upload"
    }

    suspend fun enqueueUri(
        ownerUid: String,
        conversationId: String,
        senderName: String,
        memberUids: List<String>,
        uri: Uri,
        caption: String = "",
        replyToId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null
    ): Result<String> {
        val uploadId = Validators.generateSortableMessageId()
        val staged = MediaFileStager.stageUri(appContext, uri, uploadId)
            .getOrElse { return Result.failure(it) }
        return persistAndSchedule(
            staged = staged,
            ownerUid = ownerUid,
            conversationId = conversationId,
            senderName = senderName,
            memberUids = memberUids,
            caption = caption,
            replyToId = replyToId,
            replyToPreview = replyToPreview,
            expiresAtMs = expiresAtMs
        )
    }

    suspend fun enqueueLocalFile(
        ownerUid: String,
        conversationId: String,
        senderName: String,
        memberUids: List<String>,
        sourceFile: File,
        mimeType: String? = null,
        displayName: String? = null,
        durationSecOverride: Long? = null,
        isVoiceNote: Boolean = false,
        deleteSource: Boolean = false,
        caption: String = "",
        replyToId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null
    ): Result<String> {
        val uploadId = Validators.generateSortableMessageId()
        val staged = MediaFileStager.stageLocalFile(
            context = appContext,
            sourceFile = sourceFile,
            mimeType = mimeType,
            displayName = displayName,
            durationSecOverride = durationSecOverride,
            isVoiceNote = isVoiceNote,
            deleteSource = deleteSource,
            uploadId = uploadId
        ).getOrElse { return Result.failure(it) }
        return persistAndSchedule(
            staged = staged,
            ownerUid = ownerUid,
            conversationId = conversationId,
            senderName = senderName,
            memberUids = memberUids,
            caption = caption,
            replyToId = replyToId,
            replyToPreview = replyToPreview,
            expiresAtMs = expiresAtMs
        )
    }

    private suspend fun persistAndSchedule(
        staged: StagedMediaFile,
        ownerUid: String,
        conversationId: String,
        senderName: String,
        memberUids: List<String>,
        caption: String,
        replyToId: String?,
        replyToPreview: String?,
        expiresAtMs: Long?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val entity = MediaUploadEntity(
                uploadId = staged.uploadId,
                ownerUid = ownerUid,
                conversationId = conversationId,
                senderName = senderName.trim().take(60).ifBlank { "Member" },
                memberUidsCsv = memberUids.filter { it.isNotBlank() }.distinct().joinToString(","),
                messageType = staged.messageType,
                localFilePath = staged.stagedFile.absolutePath,
                fileName = staged.fileName,
                mimeType = staged.mimeType,
                sizeBytes = staged.sizeBytes,
                durationSec = staged.durationSec,
                caption = caption.trim().take(4000),
                replyToId = replyToId,
                replyToPreview = replyToPreview,
                expiresAtMs = expiresAtMs,
                status = MediaUploadStatus.QUEUED,
                bytesTransferred = 0L,
                totalBytes = staged.sizeBytes,
                downloadUrl = null,
                storagePath = null,
                retryCount = 0,
                errorMessage = null,
                createdAtMs = now,
                updatedAtMs = now
            )
            dao.upsert(entity)
            scheduleWorker(staged.uploadId, ExistingWorkPolicy.REPLACE)
            staged.uploadId
        }.onFailure {
            MediaFileStager.deleteStagedFileIfManaged(appContext, staged.stagedFile.absolutePath)
        }
    }

    suspend fun retryUpload(uploadId: String, ownerUid: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val existing = if (ownerUid != null) dao.getByIdForUser(ownerUid, uploadId) else dao.getById(uploadId)
        if (existing == null) return@withContext Result.failure(IllegalStateException("Upload not found."))
        if (existing.downloadUrl == null && !File(existing.localFilePath).exists()) {
            dao.updateStatus(
                uploadId,
                MediaUploadStatus.PERMANENT_FAILED,
                existing.retryCount,
                "Original staged file was removed. Please pick the file again.",
                System.currentTimeMillis()
            )
            return@withContext Result.failure(IllegalStateException("Original staged file is missing."))
        }
        val nextStatus = if (existing.downloadUrl != null) {
            MediaUploadStatus.SENDING_MESSAGE
        } else {
            MediaUploadStatus.QUEUED
        }
        dao.updateStatus(uploadId, nextStatus, 0, null, System.currentTimeMillis())
        scheduleWorker(uploadId, ExistingWorkPolicy.REPLACE)
        Result.success(Unit)
    }

    suspend fun cancelAndDiscard(uploadId: String, ownerUid: String? = null) = withContext(Dispatchers.IO) {
        val existing = if (ownerUid != null) dao.getByIdForUser(ownerUid, uploadId) else dao.getById(uploadId)
        if (ownerUid != null && existing == null) return@withContext
        dao.updateStatus(uploadId, MediaUploadStatus.CANCELLED, existing?.retryCount ?: 0, null, System.currentTimeMillis())
        transport.cancel(uploadId)
        runCatching { workManager.cancelUniqueWork(uniqueWorkName(uploadId)) }
        if (existing != null) {
            MediaFileStager.deleteStagedFileIfManaged(appContext, existing.localFilePath)
            runCatching { File(File(existing.localFilePath).parentFile, "${existing.uploadId}.enc").delete() }
        }
        if (ownerUid != null) dao.deleteByIdForUser(ownerUid, uploadId) else dao.deleteById(uploadId)
    }

    /**
     * Stops active uploads and pending workers on sign-out without destroying the user's queued rows.
     */
    suspend fun pauseAllForUser(uid: String) = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext
        val all = dao.getAllForUser(uid)
        all.forEach { entity ->
            transport.cancel(entity.uploadId)
            runCatching { workManager.cancelUniqueWork(uniqueWorkName(entity.uploadId)) }
        }
        dao.resetStuckUploading(uid, System.currentTimeMillis())
    }

    suspend fun cancelAllForUser(uid: String) = withContext(Dispatchers.IO) {
        val all = dao.getAllForUser(uid)
        all.forEach { entity ->
            transport.cancel(entity.uploadId)
            runCatching { workManager.cancelUniqueWork(uniqueWorkName(entity.uploadId)) }
            MediaFileStager.deleteStagedFileIfManaged(appContext, entity.localFilePath)
            runCatching { File(File(entity.localFilePath).parentFile, "${entity.uploadId}.enc").delete() }
        }
        dao.deleteAllForUser(uid)
    }

    suspend fun requeuePendingForUser(uid: String) = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext
        val now = System.currentTimeMillis()
        dao.resetStuckUploading(uid, now)
        val pending = dao.getPendingForUser(uid)
        pending.forEach { entity ->
            if (entity.status == MediaUploadStatus.QUEUED || entity.status == MediaUploadStatus.FAILED) {
                if (entity.status == MediaUploadStatus.FAILED) {
                    dao.updateStatus(entity.uploadId, MediaUploadStatus.QUEUED, 0, null, now)
                }
                scheduleWorker(entity.uploadId, ExistingWorkPolicy.KEEP)
            }
        }
    }

    private fun scheduleWorker(uploadId: String, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<MediaUploadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(MediaUploadWorker.KEY_UPLOAD_ID to uploadId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(WORK_TAG_ALL)
            .build()
        workManager.enqueueUniqueWork(uniqueWorkName(uploadId), policy, request)
    }
}
