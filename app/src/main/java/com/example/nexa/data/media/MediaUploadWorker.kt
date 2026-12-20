package com.example.nexa.data.media

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.notifications.NexaNotificationHelper
import kotlinx.coroutines.CancellationException

class MediaUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_UPLOAD_ID = "upload_id"
        private const val NOTIF_BASE_ID = 42_000
    }

    private fun notificationId(uploadId: String): Int =
        NOTIF_BASE_ID + (uploadId.hashCode() and 0x0FFF)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val uploadId = inputData.getString(KEY_UPLOAD_ID).orEmpty()
        return buildForegroundInfo(
            uploadId = uploadId.ifBlank { "default" },
            fileName = "Media attachment",
            progressPercent = 0,
            indeterminate = true,
            sendingMessage = false
        )
    }

    override suspend fun doWork(): Result {
        val uploadId = inputData.getString(KEY_UPLOAD_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        val container = AppContainer.getInstance(applicationContext)
        NexaNotificationHelper.createChannels(applicationContext)

        runCatching {
            setForeground(
                buildForegroundInfo(
                    uploadId = uploadId,
                    fileName = "Preparing upload",
                    progressPercent = 0,
                    indeterminate = true,
                    sendingMessage = false
                )
            )
        }

        var lastNotifAt = 0L
        var lastPct = -1

        return try {
            val outcome = container.mediaUploadProcessor.runAttempt(uploadId) { fileName, bytes, total, sendingMessage ->
                val pct = if (sendingMessage) 100
                else if (total > 0L) ((bytes * 100L) / total).toInt().coerceIn(0, 100) else 0
                val now = SystemClock.elapsedRealtime()
                if (sendingMessage || now - lastNotifAt >= 500L || kotlin.math.abs(pct - lastPct) >= 5) {
                    lastNotifAt = now
                    lastPct = pct
                    runCatching {
                        setForeground(
                            buildForegroundInfo(
                                uploadId = uploadId,
                                fileName = fileName,
                                progressPercent = pct,
                                indeterminate = !sendingMessage && total <= 0L,
                                sendingMessage = sendingMessage
                            )
                        )
                    }
                }
            }
            when (outcome) {
                UploadAttemptOutcome.Success,
                UploadAttemptOutcome.Cancelled -> Result.success()
                is UploadAttemptOutcome.Retry -> Result.retry()
                is UploadAttemptOutcome.FailureKeepRetryable,
                is UploadAttemptOutcome.PermanentFailure -> Result.failure()
            }
        } catch (e: CancellationException) {
            container.mediaUploadTransport.cancel(uploadId)
            throw e
        } finally {
            NexaNotificationHelper.cancelNotification(applicationContext, notificationId(uploadId))
        }
    }

    private fun buildForegroundInfo(
        uploadId: String,
        fileName: String,
        progressPercent: Int,
        indeterminate: Boolean,
        sendingMessage: Boolean
    ): ForegroundInfo {
        val notification = NexaNotificationHelper.buildUploadNotification(
            context = applicationContext,
            fileName = fileName,
            progressPercent = progressPercent,
            indeterminate = indeterminate,
            sendingMessage = sendingMessage
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId(uploadId),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId(uploadId), notification)
        }
    }
}
