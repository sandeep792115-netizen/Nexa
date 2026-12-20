package com.example.nexa.core.media

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.nexa.core.common.Validators
import com.example.nexa.core.crypto.E2eeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class DownloadProgress(
    val bytesRead: Long,
    val totalBytes: Long
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesRead.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
}

class MediaDownloader(
    context: Context,
    baseClient: OkHttpClient = OkHttpClient(),
    private val e2eeManager: E2eeManager? = null
) {
    private val appContext = context.applicationContext
    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun cachedFileIfPresent(cacheKey: String, mimeType: String?): File? {
        val file = runCatching { resolveCacheFile(cacheKey, mimeType) }.getOrNull() ?: return null
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    fun clearSharedCache() {
        runCatching {
            val dir = MediaFileStager.sharedCacheDir(appContext)
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    suspend fun download(
        url: String,
        cacheKey: String,
        mimeType: String?,
        maxBytes: Long = Validators.MAX_ENCRYPTED_MEDIA_BYTES,
        onProgress: (DownloadProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!Validators.isSafeMediaUrl(url)) {
            return@withContext Result.failure(
                SecurityException("Blocked download from untrusted media URL.")
            )
        }
        var partFile: File? = null
        try {
            val target = resolveCacheFile(cacheKey, mimeType)
            if (target.exists() && target.isFile && target.length() > 0L) {
                val len = target.length()
                onProgress(DownloadProgress(len, len))
                return@withContext Result.success(target)
            }
            val temp = File(target.parentFile, "${target.name}.part")
            ensureWithinCache(temp)
            partFile = temp
            if (temp.exists()) temp.delete()

            val request = Request.Builder().url(url).get().build()
            val call = client.newCall(request)
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val hint = if (response.isRedirect) {
                            "Blocked unexpected redirect (${response.code})."
                        } else {
                            "Download failed (HTTP ${response.code})."
                        }
                        throw IOException(hint)
                    }
                    val body = response.body ?: throw IOException("Empty media response.")
                    val contentLength = body.contentLength()
                    if (contentLength > maxBytes) {
                        throw IOException("Remote file exceeds maximum allowed size.")
                    }

                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastReportMs = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(temp).use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                downloaded += read
                                if (downloaded > maxBytes) {
                                    throw IOException("Remote file exceeded maximum allowed size.")
                                }
                                output.write(buffer, 0, read)
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 150L || (contentLength in 1..downloaded)) {
                                    lastReportMs = now
                                    onProgress(DownloadProgress(downloaded, contentLength.coerceAtLeast(downloaded)))
                                }
                            }
                            output.flush()
                        }
                    }
                    if (downloaded <= 0L) {
                        throw IOException("Downloaded file was empty.")
                    }
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    onProgress(DownloadProgress(downloaded, downloaded))
                    Result.success(target)
                }
            } catch (e: CancellationException) {
                call.cancel()
                throw e
            }
        } catch (e: CancellationException) {
            runCatching { partFile?.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { partFile?.delete() }
            Result.failure(e)
        }
    }

    /**
     * Downloads an E2EE-encrypted `.enc` blob, verifies its SHA-256 digest, and stream-decrypts
     * it into the local shared cache using AES-256-GCM-HKDF-4KB before returning the plaintext file.
     */
    suspend fun downloadAndDecrypt(
        url: String,
        conversationId: String,
        messageId: String,
        originalMimeType: String?,
        mediaKeyB64: String,
        expectedSha256B64: String,
        onProgress: (DownloadProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val crypto = e2eeManager
            ?: return@withContext Result.failure(IllegalStateException("Encryption engine unavailable."))
        val target = runCatching { resolveCacheFile(messageId, originalMimeType) }
            .getOrElse { return@withContext Result.failure(it) }
        if (target.exists() && target.isFile && target.length() > 0L) {
            val len = target.length()
            onProgress(DownloadProgress(len, len))
            return@withContext Result.success(target)
        }
        val encKey = "${messageId}_cipher"
        val encResult = download(
            url = url,
            cacheKey = encKey,
            mimeType = "application/octet-stream",
            maxBytes = Validators.MAX_ENCRYPTED_MEDIA_BYTES,
            onProgress = onProgress
        )
        val encFile = encResult.getOrElse { return@withContext Result.failure(it) }
        val decTemp = File(target.parentFile, "${target.name}.dec")
        try {
            ensureWithinCache(decTemp)
            if (decTemp.exists()) decTemp.delete()
            crypto.decryptMediaFile(
                sourceCiphertextFile = encFile,
                destPlaintextFile = decTemp,
                conversationId = conversationId,
                messageId = messageId,
                mediaKeyB64 = mediaKeyB64,
                expectedSha256B64 = expectedSha256B64
            ).getOrThrow()
            if (target.exists()) target.delete()
            if (!decTemp.renameTo(target)) {
                decTemp.copyTo(target, overwrite = true)
                decTemp.delete()
            }
            Result.success(target)
        } catch (e: Exception) {
            runCatching { decTemp.delete() }
            Result.failure(e)
        } finally {
            runCatching { encFile.delete() }
        }
    }

    fun openWithExternalViewer(context: Context, file: File, mimeType: String?): Result<Unit> = runCatching {
        ensureWithinCache(file)
        if (!file.exists() || !file.isFile) throw IOException("File is no longer cached.")
        val safeMime = Validators.normalizeMime(mimeType)
        if (!Validators.isAllowedExternalOpenMime(safeMime)) {
            throw SecurityException("Blocked opening unsupported or executable file type ($safeMime).")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, safeMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open file").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (e: ActivityNotFoundException) {
            throw IOException("No installed app can open this file type.", e)
        }
    }

    private fun resolveCacheFile(cacheKey: String, mimeType: String?): File {
        val dir = MediaFileStager.sharedCacheDir(appContext)
        val safeKey = Validators.sanitizeFileName(cacheKey, "file").replace(' ', '_').take(80)
        val ext = Validators.safeExtensionForMime(mimeType)
        val file = File(dir, "dl_${safeKey}.$ext")
        ensureWithinCache(file)
        return file
    }

    private fun ensureWithinCache(file: File) {
        val root = MediaFileStager.sharedCacheDir(appContext).canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(root)) {
            throw SecurityException("Invalid cache file path.")
        }
    }
}
