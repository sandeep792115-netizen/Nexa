package com.example.nexa.core.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.nexa.core.common.Validators
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class StagedMediaFile(
    val uploadId: String,
    val stagedFile: File,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationSec: Long,
    val messageType: String
)

object MediaFileStager {
    private const val STAGED_REL_DIR = "nexa_media/staged"
    private const val SHARED_CACHE_REL_DIR = "shared_media"
    private const val CAMERA_CACHE_REL_DIR = "camera_captures"
    private const val COPY_BUFFER_BYTES = 16 * 1024

    fun stagedDir(context: Context): File =
        File(context.filesDir, STAGED_REL_DIR).apply { mkdirs() }

    fun sharedCacheDir(context: Context): File =
        File(context.cacheDir, SHARED_CACHE_REL_DIR).apply { mkdirs() }

    fun cameraCaptureDir(context: Context): File =
        File(context.cacheDir, CAMERA_CACHE_REL_DIR).apply { mkdirs() }

    fun clearCameraCaptures(context: Context) {
        val dir = File(context.cacheDir, CAMERA_CACHE_REL_DIR)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }

    fun createCameraCaptureUri(context: Context): Result<Pair<Uri, File>> = runCatching {
        val dir = cameraCaptureDir(context)
        val file = File(dir, "cap_${UUID.randomUUID().toString().replace("-", "").take(16)}.jpg")
        ensureWithinDirectory(file, dir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        uri to file
    }

    fun createCameraVideoCaptureUri(context: Context): Result<Pair<Uri, File>> = runCatching {
        val dir = cameraCaptureDir(context)
        val file = File(dir, "vid_${UUID.randomUUID().toString().replace("-", "").take(16)}.mp4")
        ensureWithinDirectory(file, dir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        uri to file
    }

    suspend fun stageUri(
        context: Context,
        uri: Uri,
        uploadId: String = Validators.generateSortableMessageId()
    ): Result<StagedMediaFile> = withContext(Dispatchers.IO) {
        if (!Validators.isValidId(uploadId)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid upload ID."))
        }
        val appContext = context.applicationContext
        var target: File? = null
        try {
            val (rawName, knownSize) = queryDisplayNameAndSize(appContext, uri)
            val resolvedMime = resolveMime(appContext.contentResolver.getType(uri), rawName)
            val ext = Validators.safeExtensionForMime(resolvedMime)
            val displayName = Validators.sanitizeFileName(rawName, "attachment.$ext")
            val maxBytes = Validators.maxBytesForMime(resolvedMime)
            if (knownSize > maxBytes) {
                val limitMb = (maxBytes / (1024L * 1024L)).coerceAtLeast(1L)
                return@withContext Result.failure(
                    IllegalArgumentException("File exceeds the ${limitMb} MB limit.")
                )
            }

            val dir = stagedDir(appContext)
            val dest = File(dir, "$uploadId.$ext")
            ensureWithinDirectory(dest, dir)
            target = dest

            val totalBytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
                copyWithLimit(input, dest, maxBytes)
            } ?: return@withContext Result.failure(
                IOException("Could not open the selected file.")
            )

            val validation = Validators.validateAttachment(resolvedMime, totalBytes, displayName)
            if (!validation.valid) {
                dest.delete()
                return@withContext Result.failure(
                    IllegalArgumentException(validation.error ?: "Unsupported attachment.")
                )
            }

            val durationSec = if (resolvedMime.startsWith("audio/") || resolvedMime.startsWith("video/")) {
                extractDurationSeconds(dest)
            } else {
                0L
            }

            Result.success(
                StagedMediaFile(
                    uploadId = uploadId,
                    stagedFile = dest,
                    fileName = displayName,
                    mimeType = resolvedMime,
                    sizeBytes = totalBytes,
                    durationSec = durationSec,
                    messageType = Validators.messageTypeForMime(resolvedMime, isVoiceNote = false)
                )
            )
        } catch (e: Exception) {
            runCatching { target?.delete() }
            Result.failure(e)
        }
    }

    suspend fun stageLocalFile(
        context: Context,
        sourceFile: File,
        mimeType: String? = null,
        displayName: String? = null,
        durationSecOverride: Long? = null,
        isVoiceNote: Boolean = false,
        deleteSource: Boolean = false,
        uploadId: String = Validators.generateSortableMessageId()
    ): Result<StagedMediaFile> = withContext(Dispatchers.IO) {
        if (!Validators.isValidId(uploadId)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid upload ID."))
        }
        val appContext = context.applicationContext
        var target: File? = null
        try {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return@withContext Result.failure(IOException("Source media file is missing."))
            }
            val canonicalSource = sourceFile.canonicalPath
            val filesRoot = appContext.filesDir.canonicalPath + File.separator
            val cacheRoot = appContext.cacheDir.canonicalPath + File.separator
            if (!canonicalSource.startsWith(filesRoot) && !canonicalSource.startsWith(cacheRoot)) {
                return@withContext Result.failure(SecurityException("Refusing to stage file outside app storage."))
            }

            val resolvedMime = resolveMime(mimeType, displayName ?: sourceFile.name)
            val ext = Validators.safeExtensionForMime(resolvedMime)
            val safeName = Validators.sanitizeFileName(displayName ?: sourceFile.name, "media.$ext")
            val maxBytes = Validators.maxBytesForMime(resolvedMime)

            val dir = stagedDir(appContext)
            val dest = File(dir, "$uploadId.$ext")
            ensureWithinDirectory(dest, dir)
            target = dest

            val totalBytes = FileInputStream(sourceFile).use { input ->
                copyWithLimit(input, dest, maxBytes)
            }

            val validation = Validators.validateAttachment(resolvedMime, totalBytes, safeName)
            if (!validation.valid) {
                dest.delete()
                return@withContext Result.failure(
                    IllegalArgumentException(validation.error ?: "Unsupported attachment.")
                )
            }

            val durationSec = durationSecOverride?.coerceIn(0L, 7200L)
                ?: if (resolvedMime.startsWith("audio/") || resolvedMime.startsWith("video/")) {
                    extractDurationSeconds(dest)
                } else {
                    0L
                }

            if (deleteSource && sourceFile.canonicalPath != dest.canonicalPath) {
                runCatching { sourceFile.delete() }
            }

            Result.success(
                StagedMediaFile(
                    uploadId = uploadId,
                    stagedFile = dest,
                    fileName = safeName,
                    mimeType = resolvedMime,
                    sizeBytes = totalBytes,
                    durationSec = durationSec,
                    messageType = Validators.messageTypeForMime(resolvedMime, isVoiceNote = isVoiceNote)
                )
            )
        } catch (e: Exception) {
            runCatching { target?.delete() }
            Result.failure(e)
        }
    }

    fun copyToSharedCache(context: Context, sourceFile: File, cacheKey: String, mimeType: String?): File? {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        return runCatching {
            val dir = sharedCacheDir(context.applicationContext)
            val safeKey = Validators.sanitizeFileName(cacheKey, "cached").replace(' ', '_')
            val ext = Validators.safeExtensionForMime(mimeType)
            val dest = File(dir, "dl_${safeKey}.$ext")
            ensureWithinDirectory(dest, dir)
            if (sourceFile.canonicalPath != dest.canonicalPath) {
                sourceFile.copyTo(dest, overwrite = true)
            }
            dest
        }.getOrNull()
    }

    fun deleteStagedFileIfManaged(context: Context, filePath: String) {
        if (filePath.isBlank()) return
        runCatching {
            val file = File(filePath)
            val stagedRoot = stagedDir(context.applicationContext).canonicalPath + File.separator
            if (file.canonicalPath.startsWith(stagedRoot) && file.exists()) {
                file.delete()
            }
        }
    }

    fun deleteAllStagedFiles(context: Context) {
        runCatching {
            stagedDir(context.applicationContext).listFiles()?.forEach { it.delete() }
        }
    }

    private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String?, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun resolveMime(rawMime: String?, fileName: String?): String {
        val normalized = Validators.normalizeMime(rawMime)
        if (normalized.isNotBlank() && normalized != "application/octet-stream") {
            return normalized
        }
        return Validators.inferMimeFromFileName(fileName) ?: normalized.ifBlank { "application/octet-stream" }
    }

    private fun copyWithLimit(input: java.io.InputStream, dest: File, maxBytes: Long): Long {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        FileOutputStream(dest).use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    val limitMb = (maxBytes / (1024L * 1024L)).coerceAtLeast(1L)
                    throw IllegalArgumentException("File exceeds the ${limitMb} MB limit.")
                }
                output.write(buffer, 0, read)
            }
            output.flush()
        }
        return total
    }

    private fun extractDurationSeconds(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ((ms + 500L) / 1000L).coerceIn(0L, 7200L)
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun ensureWithinDirectory(file: File, dir: File) {
        val root = dir.canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(root)) {
            throw SecurityException("Invalid file path outside managed directory.")
        }
    }
}
