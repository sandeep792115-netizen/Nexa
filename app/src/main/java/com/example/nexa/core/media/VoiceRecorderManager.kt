package com.example.nexa.core.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.UUID

data class RecordedVoiceNote(
    val mediaId: String,
    val file: File,
    val fileName: String,
    val sizeBytes: Long,
    val durationSeconds: Long
)

class VoiceRecorderManager(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var currentId: String? = null
    private var segmentStartMs: Long = 0L
    private var accumulatedMs: Long = 0L

    var isRecording: Boolean = false
        private set
    var isPaused: Boolean = false
        private set

    fun startRecording(): Result<String> {
        return try {
            stopAndDiscard()
            val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
            val id = "vn_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val file = File(dir, "$id.m4a")
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            currentFile = file
            currentId = id
            accumulatedMs = 0L
            segmentStartMs = SystemClock.elapsedRealtime()
            isRecording = true
            isPaused = false
            Result.success(id)
        } catch (e: Exception) {
            stopAndDiscard()
            Result.failure(e)
        }
    }

    fun pauseRecording(): Result<Unit> {
        val active = recorder ?: return Result.failure(IllegalStateException("Not recording."))
        if (!isRecording || isPaused) return Result.success(Unit)
        return try {
            active.pause()
            if (segmentStartMs > 0L) {
                accumulatedMs += (SystemClock.elapsedRealtime() - segmentStartMs).coerceAtLeast(0L)
                segmentStartMs = 0L
            }
            isPaused = true
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun resumeRecording(): Result<Unit> {
        val active = recorder ?: return Result.failure(IllegalStateException("Not recording."))
        if (!isRecording || !isPaused) return Result.success(Unit)
        return try {
            active.resume()
            segmentStartMs = SystemClock.elapsedRealtime()
            isPaused = false
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun readAmplitudeNormalized(): Float {
        if (!isRecording || isPaused) return 0.08f
        return try {
            val amp = recorder?.maxAmplitude ?: 0
            (amp.toFloat() / 32767f).coerceIn(0.08f, 1.0f)
        } catch (_: Exception) {
            0.1f
        }
    }

    fun elapsedSeconds(): Long {
        if (!isRecording) return 0L
        val running = if (!isPaused && segmentStartMs > 0L) {
            (SystemClock.elapsedRealtime() - segmentStartMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return ((accumulatedMs + running) / 1000L).coerceAtLeast(1L)
    }

    fun stopAndSave(): Result<RecordedVoiceNote> {
        val active = recorder ?: return Result.failure(IllegalStateException("Not recording."))
        val file = currentFile ?: return Result.failure(IllegalStateException("Missing recording file."))
        val id = currentId ?: return Result.failure(IllegalStateException("Missing recording ID."))
        val duration = elapsedSeconds()
        return try {
            active.stop()
            active.release()
            resetState()
            if (!file.exists() || file.length() == 0L) {
                file.delete()
                Result.failure(IllegalStateException("Recording was too short or empty."))
            } else {
                Result.success(
                    RecordedVoiceNote(
                        mediaId = id,
                        file = file,
                        fileName = file.name,
                        sizeBytes = file.length(),
                        durationSeconds = duration
                    )
                )
            }
        } catch (e: Exception) {
            runCatching { active.release() }
            runCatching { file.delete() }
            resetState()
            Result.failure(e)
        }
    }

    fun stopAndDiscard() {
        val active = recorder
        val file = currentFile
        resetState()
        runCatching { active?.stop() }
        runCatching { active?.release() }
        runCatching { file?.delete() }
    }

    private fun resetState() {
        recorder = null
        currentFile = null
        currentId = null
        segmentStartMs = 0L
        accumulatedMs = 0L
        isRecording = false
        isPaused = false
    }
}
