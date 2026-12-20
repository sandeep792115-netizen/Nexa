package com.example.nexa.core.common

import java.util.Locale

data class ValidationResult(val valid: Boolean, val error: String? = null)

object Validators {
    private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,24}$")
    private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
    private val ALLOWED_IMAGE_MIME = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
    private val ALLOWED_VIDEO_MIME = setOf("video/mp4", "video/webm")
    private val ALLOWED_AUDIO_MIME = setOf("audio/mp4", "audio/m4a", "audio/mpeg", "audio/ogg", "audio/wav", "audio/aac")
    private val ALLOWED_DOC_MIME = setOf(
        "application/pdf",
        "text/plain",
        "text/csv",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/zip"
    )
    val ALLOWED_REACTIONS: Set<String> = setOf(
        "👍", "❤️", "😂", "😮", "😢", "🔥", "🎉", "👏", "🙏", "✅", "👀", "💯"
    )
    const val STORAGE_BUCKET_BASE = "gen-lang-client-0545965077"
    const val MAX_MEDIA_URL_LENGTH = 2048
    const val MAX_IMAGE_BYTES = 15L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 50L * 1024 * 1024
    const val MAX_ENCRYPTED_MEDIA_BYTES = 52L * 1024 * 1024
    const val MAX_AUDIO_BYTES = 18L * 1024 * 1024
    const val MAX_DOC_BYTES = 25L * 1024 * 1024
    const val MAX_VOICE_DURATION_SEC = 300L

    private val SAFE_MEDIA_URL_REGEX = Regex(
        "^https://firebasestorage\\.googleapis\\.com/v0/b/gen-lang-client-0545965077(\\.firebasestorage\\.app|\\.appspot\\.com)/o/[A-Za-z0-9%_\\.\\-/?=&+~]+$"
    )
    private val SAFE_ICE_URL_REGEX = Regex("^(stuns?|turns?):[^\\s\\u0000-\\u001F]{3,290}$", RegexOption.IGNORE_CASE)

    val DOCUMENT_AND_AUDIO_PICKER_MIMES: Array<String> = (ALLOWED_DOC_MIME + setOf("audio/*")).toTypedArray()

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase(Locale.US)

    fun validateUsername(raw: String): ValidationResult {
        val cleaned = raw.trim().removePrefix("@")
        return when {
            cleaned.length < 3 -> ValidationResult(false, "Username must be at least 3 characters.")
            cleaned.length > 24 -> ValidationResult(false, "Username must be 24 characters or fewer.")
            !USERNAME_REGEX.matches(cleaned) ->
                ValidationResult(false, "Use only letters, numbers, and underscores.")
            else -> ValidationResult(true)
        }
    }

    fun validateDisplayName(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult(false, "Display name is required.")
            trimmed.length > 60 -> ValidationResult(false, "Display name must be 60 characters or fewer.")
            else -> ValidationResult(true)
        }
    }

    fun validateBio(raw: String): ValidationResult =
        if (raw.length > 240) ValidationResult(false, "Bio must be 240 characters or fewer.")
        else ValidationResult(true)

    fun validateGroupTitle(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult(false, "Group name is required.")
            trimmed.length > 100 -> ValidationResult(false, "Group name must be 100 characters or fewer.")
            else -> ValidationResult(true)
        }
    }

    fun validateMessageBody(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult(false, "Message cannot be empty.")
            trimmed.length > 4000 -> ValidationResult(false, "Message exceeds 4,000 characters.")
            else -> ValidationResult(true)
        }
    }

    fun isValidId(id: String): Boolean = ID_REGEX.matches(id)

    private val SAFE_HTTPS_URL_REGEX = Regex("^https://[a-zA-Z0-9.\\-]+(:[0-9]{1,5})?(/[^\\s\\u0000-\\u001F]*)?$")

    fun isSafeHttpsUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        return trimmed.length <= 600 && !trimmed.contains('@') && SAFE_HTTPS_URL_REGEX.matches(trimmed)
    }

    fun isAllowedExternalOpenMime(mimeType: String?): Boolean {
        val norm = normalizeMime(mimeType)
        return norm in ALLOWED_IMAGE_MIME ||
            norm in ALLOWED_VIDEO_MIME ||
            norm in ALLOWED_AUDIO_MIME ||
            norm in ALLOWED_DOC_MIME
    }

    fun isSafeMediaUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        return trimmed.length <= MAX_MEDIA_URL_LENGTH && SAFE_MEDIA_URL_REGEX.matches(trimmed)
    }

    fun isSafeIceUrl(url: String?, allowTurn: Boolean = true): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (trimmed.length > 300 || trimmed.startsWith("YOUR_TURN_", ignoreCase = true)) return false
        if (!SAFE_ICE_URL_REGEX.matches(trimmed)) return false
        val lower = trimmed.lowercase(Locale.US)
        if (!allowTurn && (lower.startsWith("turn:") || lower.startsWith("turns:"))) return false
        return true
    }

    fun normalizeMime(mimeType: String?): String =
        mimeType?.lowercase(Locale.US)?.substringBefore(";")?.trim().orEmpty()

    fun inferMimeFromFileName(fileName: String?): String? {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.US)?.trim().orEmpty()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "csv" -> "text/csv"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "zip" -> "application/zip"
            else -> null
        }
    }

    fun safeExtensionForMime(mimeType: String?): String = when (normalizeMime(mimeType)) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "audio/mp4", "audio/m4a" -> "m4a"
        "audio/mpeg" -> "mp3"
        "audio/ogg" -> "ogg"
        "audio/wav" -> "wav"
        "audio/aac" -> "aac"
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        "text/csv" -> "csv"
        "application/msword" -> "doc"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/vnd.ms-excel" -> "xls"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        "application/zip" -> "zip"
        "application/octet-stream" -> "enc"
        else -> "bin"
    }

    fun maxBytesForMime(mimeType: String?): Long = when (normalizeMime(mimeType)) {
        in ALLOWED_IMAGE_MIME -> MAX_IMAGE_BYTES
        in ALLOWED_VIDEO_MIME -> MAX_VIDEO_BYTES
        in ALLOWED_AUDIO_MIME -> MAX_AUDIO_BYTES
        else -> MAX_DOC_BYTES
    }

    fun messageTypeForMime(mimeType: String?, isVoiceNote: Boolean = false): String {
        if (isVoiceNote) return "voice_note"
        return when (normalizeMime(mimeType)) {
            in ALLOWED_IMAGE_MIME -> "image"
            in ALLOWED_VIDEO_MIME -> "video"
            in ALLOWED_AUDIO_MIME -> "audio"
            else -> "document"
        }
    }

    fun sanitizeFileName(raw: String?, fallback: String = "attachment"): String {
        val base = raw.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "_")
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .trim()
            .trimStart('.')
            .take(120)
        return base.ifBlank { fallback }
    }

    fun directConversationId(uidA: String, uidB: String): String {
        require(uidA.isNotBlank() && uidB.isNotBlank() && uidA != uidB) {
            "Direct conversation requires two distinct non-blank user IDs."
        }
        val (first, second) = if (uidA < uidB) uidA to uidB else uidB to uidA
        return "dm_${first}_${second}"
    }

    fun savedConversationId(uid: String): String {
        require(uid.isNotBlank()) { "User ID must not be blank." }
        return "saved_$uid"
    }

    fun validateAttachment(mimeType: String?, sizeBytes: Long, fileName: String?): ValidationResult {
        if (fileName.isNullOrBlank()) return ValidationResult(false, "File name is missing.")
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            return ValidationResult(false, "Invalid file name.")
        }
        if (sizeBytes <= 0L) return ValidationResult(false, "Selected file is empty.")
        val mime = mimeType?.lowercase(Locale.US)?.substringBefore(";")?.trim().orEmpty()
        return when {
            mime in ALLOWED_IMAGE_MIME -> if (sizeBytes <= MAX_IMAGE_BYTES) ValidationResult(true)
                else ValidationResult(false, "Images must be 15 MB or smaller.")
            mime in ALLOWED_VIDEO_MIME -> if (sizeBytes <= MAX_VIDEO_BYTES) ValidationResult(true)
                else ValidationResult(false, "Videos must be 50 MB or smaller.")
            mime in ALLOWED_AUDIO_MIME -> if (sizeBytes <= MAX_AUDIO_BYTES) ValidationResult(true)
                else ValidationResult(false, "Audio files must be 18 MB or smaller.")
            mime in ALLOWED_DOC_MIME -> if (sizeBytes <= MAX_DOC_BYTES) ValidationResult(true)
                else ValidationResult(false, "Documents must be 25 MB or smaller.")
            else -> ValidationResult(false, "Unsupported file type ($mime).")
        }
    }

    fun generateInviteCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = java.security.SecureRandom()
        return (1..16).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
    }

    /**
     * Generates a Firestore-safe, lexicographically time-sortable message ID.
     * The `msg_t` prefix sorts strictly after legacy hex UUID IDs (`msg_0..f`),
     * ensuring `orderBy(__name__).limitToLast(N)` always includes newly sent messages.
     */
    fun generateSortableMessageId(
        epochMs: Long = System.currentTimeMillis(),
        sequence: Long = 0L
    ): String {
        val clampedMs = epochMs.coerceIn(0L, 9_999_999_999_999L)
        val clampedSeq = sequence.coerceIn(0L, 999_999L)
        val suffix = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        return "msg_t${clampedMs.toString().padStart(13, '0')}_${clampedSeq.toString().padStart(6, '0')}_$suffix"
    }
}
