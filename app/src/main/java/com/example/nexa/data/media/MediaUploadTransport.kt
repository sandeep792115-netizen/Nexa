package com.example.nexa.data.media

import android.net.Uri
import android.os.SystemClock
import com.example.nexa.core.common.Validators
import com.google.firebase.Firebase
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.UploadTask
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class UploadResult(
    val downloadUrl: String,
    val storagePath: String,
    val totalBytes: Long
)

class PermanentUploadException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface MediaUploadTransport {
    suspend fun uploadFile(
        uploadId: String,
        conversationId: String,
        uploaderUid: String,
        localFile: File,
        mimeType: String,
        onProgress: suspend (bytesTransferred: Long, totalBytes: Long) -> Unit
    ): UploadResult

    fun cancel(uploadId: String)
}

class FirebaseStorageUploadTransport(
    private val storage: FirebaseStorage = Firebase.storage
) : MediaUploadTransport {
    private val activeTasks = ConcurrentHashMap<String, UploadTask>()

    override suspend fun uploadFile(
        uploadId: String,
        conversationId: String,
        uploaderUid: String,
        localFile: File,
        mimeType: String,
        onProgress: suspend (bytesTransferred: Long, totalBytes: Long) -> Unit
    ): UploadResult = coroutineScope {
        if (!Validators.isValidId(uploadId) || !Validators.isValidId(conversationId) || !Validators.isValidId(uploaderUid)) {
            throw PermanentUploadException("Invalid upload identifier.")
        }
        if (!localFile.exists() || !localFile.isFile || localFile.length() <= 0L) {
            throw PermanentUploadException("The selected file is no longer available on this device.")
        }
        val normalizedMime = Validators.normalizeMime(mimeType)
        val ext = Validators.safeExtensionForMime(normalizedMime)
        val storagePath = "conversations/$conversationId/messages/$uploaderUid/$uploadId.$ext"
        val ref = storage.reference.child(storagePath)
        val metadata = StorageMetadata.Builder()
            .setContentType(normalizedMime)
            .build()

        val progressFlow = MutableStateFlow<Pair<Long, Long>?>(null)
        val progressCollector = launch(Dispatchers.IO) {
            progressFlow.filterNotNull().collect { (bytes, total) ->
                runCatching { onProgress(bytes, total) }
            }
        }

        val task = ref.putFile(Uri.fromFile(localFile), metadata)
        activeTasks[uploadId] = task
        var lastReportAt = 0L
        var lastFraction = -1f
        val expectedBytes = localFile.length()

        task.addOnProgressListener { snapshot ->
            val total = snapshot.totalByteCount.takeIf { it > 0L } ?: expectedBytes
            val transferred = snapshot.bytesTransferred.coerceIn(0L, total)
            val fraction = if (total > 0L) transferred.toFloat() / total.toFloat() else 0f
            val now = SystemClock.elapsedRealtime()
            if (now - lastReportAt >= 200L || abs(fraction - lastFraction) >= 0.02f || transferred >= total) {
                lastReportAt = now
                lastFraction = fraction
                progressFlow.value = transferred to total
            }
        }

        try {
            val snapshot = try {
                task.await()
            } catch (e: CancellationException) {
                task.cancel()
                throw e
            }
            val total = snapshot.totalByteCount.takeIf { it > 0L } ?: expectedBytes
            val downloadUrl = ref.downloadUrl.await().toString()
            if (!Validators.isSafeMediaUrl(downloadUrl)) {
                throw PermanentUploadException(
                    "Storage returned a URL outside the configured project bucket (${Validators.STORAGE_BUCKET_BASE})."
                )
            }
            UploadResult(downloadUrl = downloadUrl, storagePath = storagePath, totalBytes = total)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PermanentUploadException) {
            throw e
        } catch (e: StorageException) {
            throw mapStorageException(e)
        } catch (e: Exception) {
            val cause = e.cause
            if (cause is StorageException) throw mapStorageException(cause)
            throw IOException(e.localizedMessage ?: "Upload failed due to a network error.", e)
        } finally {
            activeTasks.remove(uploadId, task)
            progressCollector.cancel()
        }
    }

    override fun cancel(uploadId: String) {
        activeTasks.remove(uploadId)?.cancel()
    }

    private fun mapStorageException(e: StorageException): Throwable = when (e.errorCode) {
        StorageException.ERROR_CANCELED -> CancellationException("Upload cancelled.")
        StorageException.ERROR_BUCKET_NOT_FOUND,
        StorageException.ERROR_PROJECT_NOT_FOUND -> PermanentUploadException(
            "Cloud Storage is not enabled for Firebase project ${Validators.STORAGE_BUCKET_BASE}. " +
                "Enable Storage in the Firebase Console and deploy storage.rules.",
            e
        )
        StorageException.ERROR_NOT_AUTHENTICATED -> PermanentUploadException(
            "Sign in again to upload media.",
            e
        )
        StorageException.ERROR_NOT_AUTHORIZED -> PermanentUploadException(
            "Storage blocked this upload. Confirm storage.rules are deployed and the file type and size are allowed.",
            e
        )
        StorageException.ERROR_QUOTA_EXCEEDED -> PermanentUploadException(
            "Firebase Storage quota has been reached.",
            e
        )
        StorageException.ERROR_OBJECT_NOT_FOUND -> PermanentUploadException(
            "Uploaded object could not be found in Cloud Storage.",
            e
        )
        else -> IOException(e.localizedMessage ?: "Network error while uploading media.", e)
    }
}
