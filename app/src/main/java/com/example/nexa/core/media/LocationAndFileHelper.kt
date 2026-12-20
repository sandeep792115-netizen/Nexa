package com.example.nexa.core.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.LocalMediaEntity
import java.io.File
import java.util.UUID

data class SimpleLocation(val latitude: Double, val longitude: Double)

object LocationAndFileHelper {
    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun getLastKnownLocation(context: Context): SimpleLocation? {
        if (!hasLocationPermission(context)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = manager.getProviders(true)
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
        return best?.let { SimpleLocation(it.latitude, it.longitude) }
    }

    fun copyUriToPrivateVault(
        context: Context,
        ownerUid: String,
        uri: Uri,
        kind: String
    ): Result<LocalMediaEntity> {
        return try {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            var rawName = "file_${System.currentTimeMillis()}"
            var sizeBytes = 0L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) rawName = cursor.getString(nameIdx) ?: rawName
                        if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").take(80).ifBlank { "attachment" }
            val validation = Validators.validateAttachment(
                mimeType = mimeType,
                sizeBytes = if (sizeBytes > 0) sizeBytes else 1L,
                fileName = safeName
            )
            if (!validation.valid) {
                return Result.failure(IllegalArgumentException(validation.error ?: "Invalid file."))
            }
            val mediaId = "lm_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val dir = File(context.filesDir, "local_vault").apply { mkdirs() }
            val target = File(dir, "${mediaId}_$safeName")
            val canonicalDir = dir.canonicalPath + File.separator
            if (!target.canonicalPath.startsWith(canonicalDir)) {
                return Result.failure(SecurityException("Invalid destination path."))
            }
            var copied = 0L
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        copied += read
                        if (copied > Validators.MAX_DOC_BYTES) {
                            target.delete()
                            return Result.failure(IllegalArgumentException("File exceeds maximum allowed size."))
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return Result.failure(IllegalStateException("Unable to read selected file."))

            val finalCheck = Validators.validateAttachment(mimeType, copied, safeName)
            if (!finalCheck.valid) {
                target.delete()
                return Result.failure(IllegalArgumentException(finalCheck.error ?: "Invalid file."))
            }
            Result.success(
                LocalMediaEntity(
                    mediaId = mediaId,
                    ownerUid = ownerUid,
                    kind = kind,
                    fileName = safeName,
                    mimeType = mimeType,
                    localPath = target.absolutePath,
                    sizeBytes = copied,
                    durationSeconds = 0L,
                    createdAtMs = System.currentTimeMillis()
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
