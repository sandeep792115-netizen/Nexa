package com.example.nexa.data.ai

import android.util.Log
import com.example.nexa.core.common.Validators
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File

private const val TAG = "NexaAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
const val MAX_AI_INLINE_AUDIO_BYTES = 18 * 1024 * 1024

val AI_TRANSLATION_LANGUAGES: List<String> = listOf(
    "English",
    "Spanish",
    "French",
    "German",
    "Portuguese",
    "Hindi",
    "Arabic",
    "Japanese",
    "Chinese",
    "Korean"
)

private val ALLOWED_AI_AUDIO_MIMES = setOf(
    "audio/mp4",
    "audio/mpeg",
    "audio/ogg",
    "audio/wav",
    "audio/aac",
    "audio/webm",
    "audio/flac"
)

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class AiTurn(val role: String, val text: String)

fun normalizeAiAudioMime(rawMime: String?, fileName: String? = null): String? {
    val candidate = Validators.normalizeMime(rawMime).ifBlank {
        Validators.inferMimeFromFileName(fileName).orEmpty()
    }
    val mapped = when (candidate) {
        "audio/m4a", "audio/x-m4a", "audio/mp4a-latm" -> "audio/mp4"
        "audio/mp3", "audio/x-mp3" -> "audio/mpeg"
        "audio/x-wav", "audio/wave" -> "audio/wav"
        "audio/x-aac" -> "audio/aac"
        "audio/opus" -> "audio/ogg"
        else -> candidate
    }
    return mapped.takeIf { it in ALLOWED_AI_AUDIO_MIMES }
}

fun friendlyAiErrorMessage(error: Throwable, fallback: String): String {
    val msg = error.message.orEmpty()
    val lower = msg.lowercase()
    return when {
        "app check" in lower || "appcheck" in lower || "placeholder" in lower ->
            "AI verification (App Check) failed on this device or build. Messaging is unaffected."
        "permission" in lower && "403" in lower ->
            "AI access was denied (403). Check App Check registration. Messaging is unaffected."
        error is QuotaExceededException || "quota" in lower || "resource_exhausted" in lower || "429" in lower ->
            "AI quota limit reached right now. Please try again shortly. Messaging is unaffected."
        error is RequestTimeoutException || error is TimeoutCancellationException || "timed out" in lower ->
            "AI request timed out. Please try again. Messaging is unaffected."
        "unable to resolve host" in lower || "network" in lower || "offline" in lower || "failed to connect" in lower ->
            "AI is unavailable while offline. You can keep messaging normally."
        msg.isNotBlank() && msg.length <= 160 -> msg
        else -> fallback
    }
}

interface NexaAiService {
    suspend fun streamChatReply(
        history: List<AiTurn>,
        prompt: String,
        onChunk: (String) -> Unit
    ): Result<String>

    suspend fun streamTextTask(
        prompt: String,
        onChunk: (String) -> Unit = {}
    ): Result<String>

    suspend fun generateSmartReplies(sanitizedContext: String): Result<List<String>>

    suspend fun transcribeVoiceNote(
        audioFile: File,
        mimeType: String = "audio/mp4",
        onChunk: (String) -> Unit = {}
    ): Result<String>
}

class NexaAiRepository : NexaAiService {
    private val systemPrompt = content {
        text(
            "You are Nexa Assistant, an optional communication helper inside the Nexa messaging app. " +
                "Be concise, helpful, clear, and respectful of privacy. " +
                "If asked about encryption, state accurately that new chat messages and shared media use HPKE X25519 + AES-256-GCM with Ed25519 signatures (not Signal Double Ratchet, no per-message forward secrecy, and polls/system notices/metadata are not encrypted), and that any text or audio the user explicitly sends to Nexa Assistant is processed by Gemini on Google servers rather than end-to-end encrypted. " +
                "When rewriting, translating, correcting grammar, transcribing, or summarizing, preserve the user's meaning."
        )
    }

    private fun buildTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val smartReplySchema = Schema.obj(
        properties = mapOf(
            "replies" to Schema.array(
                items = Schema.string(description = "A concise, natural reply suggestion under 14 words."),
                description = "Exactly three distinct suggested replies."
            )
        )
    )

    private fun buildSmartReplyModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content {
                text("Return strictly JSON matching the requested schema with three distinct, natural reply suggestions.")
            },
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = smartReplySchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryTextModel by lazy { buildTextModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackTextModel by lazy { buildTextModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }
    private val primaryReplyModel by lazy { buildSmartReplyModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackReplyModel by lazy { buildSmartReplyModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || "appcheck" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryTextModel,
        fallback: GenerativeModel = fallbackTextModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(TAG, "Primary AI model hit transient failure; failing over to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    override suspend fun streamChatReply(
        history: List<AiTurn>,
        prompt: String,
        onChunk: (String) -> Unit
    ): Result<String> {
        return try {
            val sdkHistory: List<Content> = history.takeLast(12).map { turn ->
                content(if (turn.role == "model") "model" else "user") { text(turn.text) }
            }
            val full = runWithFallback { model ->
                val chat = model.startChat(history = sdkHistory)
                val buffer = StringBuilder()
                chat.sendMessageStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
                buffer.toString()
            }
            if (full.isBlank()) Result.failure(IllegalStateException("Assistant returned an empty response."))
            else Result.success(full)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "AI request timed out", e)
            Result.failure(IllegalStateException("AI request timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI chat failed", e)
            Result.failure(e)
        }
    }

    override suspend fun streamTextTask(prompt: String, onChunk: (String) -> Unit): Result<String> {
        return try {
            val full = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
                buffer.toString()
            }
            if (full.isBlank()) Result.failure(IllegalStateException("Assistant returned an empty response."))
            else Result.success(full.trim())
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "AI task timed out", e)
            Result.failure(IllegalStateException("AI request timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI task failed", e)
            Result.failure(e)
        }
    }

    override suspend fun generateSmartReplies(sanitizedContext: String): Result<List<String>> {
        return try {
            val jsonString = runWithFallback(primary = primaryReplyModel, fallback = fallbackReplyModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    "Suggest 3 short, polite, varied replies for the latest message in this excerpt:\n\n$sanitizedContext"
                ).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) return Result.failure(IllegalStateException("Empty reply suggestion response."))
            val json = JSONObject(jsonString)
            val arr = json.getJSONArray("replies")
            val replies = (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx).trim().takeIf { it.isNotEmpty() }
            }.take(3)
            if (replies.isEmpty()) Result.failure(IllegalStateException("No suggestions returned."))
            else Result.success(replies)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Smart reply timed out", e)
            Result.failure(IllegalStateException("Smart reply request timed out."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart reply failed", e)
            Result.failure(e)
        }
    }

    override suspend fun transcribeVoiceNote(
        audioFile: File,
        mimeType: String,
        onChunk: (String) -> Unit
    ): Result<String> {
        if (!audioFile.exists()) return Result.failure(IllegalArgumentException("Audio file not found."))
        val length = audioFile.length()
        if (length <= 0L) return Result.failure(IllegalArgumentException("Audio file is empty."))
        if (length > MAX_AI_INLINE_AUDIO_BYTES) {
            return Result.failure(IllegalArgumentException("Audio clip exceeds the 18 MB transcription limit."))
        }
        val normalizedMime = normalizeAiAudioMime(mimeType, audioFile.name)
            ?: return Result.failure(IllegalArgumentException("Unsupported audio format for transcription ($mimeType)."))

        return try {
            val bytes = audioFile.readBytes()
            val prompt = content {
                inlineData(bytes, normalizedMime)
                text("Transcribe this voice note accurately. Return only the spoken transcript without extra commentary.")
            }
            val transcript = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
                buffer.toString().trim()
            }
            if (transcript.isBlank()) Result.failure(IllegalStateException("No speech detected in audio."))
            else Result.success(transcript)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Transcription timed out", e)
            Result.failure(IllegalStateException("Transcription timed out."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Transcription failed", e)
            Result.failure(e)
        }
    }
}
