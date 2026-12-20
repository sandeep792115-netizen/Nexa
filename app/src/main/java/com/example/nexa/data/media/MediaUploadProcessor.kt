package com.example.nexa.data.media

import com.example.nexa.core.common.Validators
import com.example.nexa.core.crypto.E2eeConstants
import com.example.nexa.core.crypto.E2eeManager
import com.example.nexa.core.database.MediaUploadDao
import com.example.nexa.data.messaging.MessagingGateway
import com.example.nexa.data.messaging.PermanentSendException
import com.example.nexa.domain.model.MediaUploadStatus
import kotlinx.coroutines.CancellationException
import java.io.File

sealed interface UploadAttemptOutcome {
    data object Success : UploadAttemptOutcome
    data class Retry(val reason: String) : UploadAttemptOutcome
    data class FailureKeepRetryable(val reason: String) : UploadAttemptOutcome
    data class PermanentFailure(val reason: String) : UploadAttemptOutcome
    data object Cancelled : UploadAttemptOutcome
}

class MediaUploadProcessor(
    private val dao: MediaUploadDao,
    private val transport: MediaUploadTransport,
    private val messaging: MessagingGateway,
    private val e2eeManager: E2eeManager? = null,
    private val onCacheSentMedia: (sourceFile: File, uploadId: String, mimeType: String) -> Unit = { _, _, _ -> },
    private val onDeleteManagedFile: (String) -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val MAX_AUTO_RETRIES = 4
        private fun wrapPurpose(uploadId: String) = "media_upload_$uploadId"
    }

    suspend fun runAttempt(
        uploadId: String,
        onNotificationProgress: suspend (fileName: String, bytes: Long, total: Long, sendingMessage: Boolean) -> Unit = { _, _, _, _ -> }
    ): UploadAttemptOutcome {
        val initial = dao.getById(uploadId) ?: return UploadAttemptOutcome.Cancelled
        if (initial.status == MediaUploadStatus.CANCELLED) return UploadAttemptOutcome.Cancelled

        val localFile = File(initial.localFilePath)
        var downloadUrl = initial.downloadUrl?.takeIf { Validators.isSafeMediaUrl(it) }
        var storagePath = initial.storagePath
        var wrappedKeyB64 = initial.e2eeMediaKeyWrappedB64
        var mediaSha256B64 = initial.e2eeMediaSha256B64
        var tempEncryptedFile: File? = null

        try {
            if (downloadUrl == null) {
                if (!localFile.exists() || !localFile.isFile || localFile.length() <= 0L) {
                    return markPermanent(initial.uploadId, initial.retryCount, "Staged file is no longer available.")
                }

                val fileToUpload: File
                val uploadMime: String
                if (e2eeManager != null) {
                    val encFile = File(localFile.parentFile, "${initial.uploadId}.enc")
                    tempEncryptedFile = encFile
                    val descriptor = e2eeManager.encryptMediaFile(
                        sourcePlaintextFile = localFile,
                        destCiphertextFile = encFile,
                        conversationId = initial.conversationId,
                        messageId = initial.uploadId
                    ).getOrElse { err ->
                        return markPermanent(
                            initial.uploadId,
                            initial.retryCount,
                            err.localizedMessage ?: "Failed to encrypt media attachment."
                        )
                    }
                    wrappedKeyB64 = e2eeManager.wrapLocalSecret(initial.ownerUid, wrapPurpose(initial.uploadId), descriptor.mediaKeyB64)
                    mediaSha256B64 = descriptor.mediaSha256B64
                    dao.saveEncryptionMetadata(uploadId, wrappedKeyB64, mediaSha256B64, nowMs())
                    fileToUpload = encFile
                    uploadMime = E2eeConstants.ENCRYPTED_MEDIA_MIME
                } else {
                    fileToUpload = localFile
                    uploadMime = initial.mimeType
                }

                val expectedBytes = fileToUpload.length().coerceAtLeast(initial.sizeBytes)
                dao.updateProgress(uploadId, initial.bytesTransferred, expectedBytes, nowMs())
                onNotificationProgress(initial.fileName, initial.bytesTransferred, expectedBytes, false)

                val uploaded = transport.uploadFile(
                    uploadId = initial.uploadId,
                    conversationId = initial.conversationId,
                    uploaderUid = initial.ownerUid,
                    localFile = fileToUpload,
                    mimeType = uploadMime
                ) { bytes, total ->
                    val latest = dao.getById(uploadId)
                    if (latest == null || latest.status == MediaUploadStatus.CANCELLED) {
                        transport.cancel(uploadId)
                        return@uploadFile
                    }
                    dao.updateProgress(uploadId, bytes, total, nowMs())
                    onNotificationProgress(initial.fileName, bytes, total, false)
                }

                runCatching { tempEncryptedFile?.delete() }
                tempEncryptedFile = null

                val afterUpload = dao.getById(uploadId)
                if (afterUpload == null || afterUpload.status == MediaUploadStatus.CANCELLED) {
                    return UploadAttemptOutcome.Cancelled
                }

                downloadUrl = uploaded.downloadUrl
                storagePath = uploaded.storagePath
                dao.markUploaded(uploadId, uploaded.downloadUrl, uploaded.storagePath, nowMs())
            } else {
                dao.updateStatus(uploadId, MediaUploadStatus.SENDING_MESSAGE, initial.retryCount, null, nowMs())
            }

            val beforeSend = dao.getById(uploadId)
            if (beforeSend == null || beforeSend.status == MediaUploadStatus.CANCELLED) {
                return UploadAttemptOutcome.Cancelled
            }

            val crypto = e2eeManager
            val wrapped = wrappedKeyB64
            val unwrappedMediaKey = if (crypto != null && !wrapped.isNullOrBlank()) {
                runCatching {
                    crypto.unwrapLocalSecret(initial.ownerUid, wrapPurpose(initial.uploadId), wrapped)
                }.getOrElse {
                    return markPermanent(uploadId, initial.retryCount, "Encrypted upload key could not be unlocked. Please resend.")
                }
            } else null

            onNotificationProgress(initial.fileName, initial.sizeBytes, initial.sizeBytes, true)

            val sendResult = messaging.sendMessage(
                conversationId = initial.conversationId,
                senderName = initial.senderName,
                memberUids = initial.parsedMemberUids(),
                body = initial.caption,
                type = initial.messageType,
                messageId = initial.uploadId,
                replyToId = initial.replyToId,
                replyToPreview = initial.replyToPreview,
                mediaUrl = downloadUrl,
                mediaStoragePath = storagePath,
                mediaMimeType = initial.mimeType,
                mediaFileName = initial.fileName,
                mediaSizeBytes = initial.sizeBytes,
                mediaDurationSec = if (initial.durationSec > 0L) initial.durationSec else null,
                expiresAtMs = initial.expiresAtMs,
                clientCreatedAtMs = initial.createdAtMs,
                e2eeMediaKeyB64 = unwrappedMediaKey,
                e2eeMediaSha256B64 = mediaSha256B64
            )

            return if (sendResult.isSuccess) {
                if (localFile.exists()) {
                    runCatching { onCacheSentMedia(localFile, initial.uploadId, initial.mimeType) }
                }
                dao.deleteById(uploadId)
                runCatching { onDeleteManagedFile(initial.localFilePath) }
                UploadAttemptOutcome.Success
            } else {
                val err = sendResult.exceptionOrNull()
                handleFailure(uploadId, err ?: IllegalStateException("Failed to send media message."))
            }
        } catch (e: CancellationException) {
            val current = dao.getById(uploadId)
            if (current == null || current.status == MediaUploadStatus.CANCELLED) {
                return UploadAttemptOutcome.Cancelled
            }
            throw e
        } catch (e: Exception) {
            return handleFailure(uploadId, e)
        } finally {
            runCatching { tempEncryptedFile?.delete() }
        }
    }

    private suspend fun handleFailure(uploadId: String, error: Throwable): UploadAttemptOutcome {
        val current = dao.getById(uploadId) ?: return UploadAttemptOutcome.Cancelled
        if (current.status == MediaUploadStatus.CANCELLED) return UploadAttemptOutcome.Cancelled
        val message = error.localizedMessage?.take(240)?.ifBlank { null } ?: "Upload failed."
        if (error is PermanentUploadException || error is PermanentSendException || error is IllegalArgumentException) {
            return markPermanent(uploadId, current.retryCount + 1, message)
        }
        val nextRetry = current.retryCount + 1
        dao.updateStatus(uploadId, MediaUploadStatus.FAILED, nextRetry, message, nowMs())
        return if (nextRetry < MAX_AUTO_RETRIES) {
            UploadAttemptOutcome.Retry(message)
        } else {
            UploadAttemptOutcome.FailureKeepRetryable(message)
        }
    }

    private suspend fun markPermanent(uploadId: String, retryCount: Int, reason: String): UploadAttemptOutcome.PermanentFailure {
        dao.updateStatus(uploadId, MediaUploadStatus.PERMANENT_FAILED, retryCount, reason, nowMs())
        return UploadAttemptOutcome.PermanentFailure(reason)
    }
}
