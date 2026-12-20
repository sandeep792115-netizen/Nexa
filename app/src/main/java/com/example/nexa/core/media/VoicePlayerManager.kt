package com.example.nexa.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import com.example.nexa.core.common.Validators
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class VoicePlaybackState(
    val activeMediaId: String? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val speed: Float = 1.0f,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val error: String? = null
)

class VoicePlayerManager(context: Context? = null) {
    private val appContext = context?.applicationContext
    private val audioManager: AudioManager? =
        appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private var player: MediaPlayer? = null
    private var prepared: Boolean = false
    private val _state = MutableStateFlow(VoicePlaybackState())
    val state: StateFlow<VoicePlaybackState> = _state.asStateFlow()

    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> pauseInternal()
        }
    }

    fun togglePlay(mediaId: String, source: String) {
        val current = _state.value
        val active = player
        if (current.activeMediaId == mediaId && active != null) {
            if (current.buffering) {
                stop()
                return
            }
            if (!prepared) return
            if (runCatching { active.isPlaying }.getOrDefault(false)) {
                pauseInternal()
            } else {
                requestAudioFocus()
                applySpeed(active, current.speed)
                runCatching { active.start() }
                    .onSuccess {
                        _state.value = current.copy(playing = true, error = null)
                    }
                    .onFailure {
                        stopWithError("Could not resume audio playback.")
                    }
            }
            return
        }

        stop()
        val isRemote = source.startsWith("https://", ignoreCase = true)
        if (isRemote) {
            if (!Validators.isSafeMediaUrl(source)) {
                _state.value = VoicePlaybackState(
                    activeMediaId = mediaId,
                    speed = current.speed,
                    error = "Blocked audio from untrusted source."
                )
                return
            }
        } else {
            val file = File(source)
            if (!file.exists() || !file.isFile) {
                _state.value = VoicePlaybackState(
                    activeMediaId = mediaId,
                    speed = current.speed,
                    error = "Audio file is not available on this device."
                )
                return
            }
        }

        val speed = current.speed
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(speechAttributes)
                setDataSource(if (isRemote) source else File(source).absolutePath)
                setOnPreparedListener { ready ->
                    if (player !== ready) {
                        runCatching { ready.release() }
                        return@setOnPreparedListener
                    }
                    prepared = true
                    requestAudioFocus()
                    applySpeed(ready, _state.value.speed)
                    runCatching { ready.start() }
                        .onSuccess {
                            _state.value = VoicePlaybackState(
                                activeMediaId = mediaId,
                                playing = true,
                                buffering = false,
                                speed = _state.value.speed,
                                positionMs = 0,
                                durationMs = ready.duration.coerceAtLeast(1),
                                error = null
                            )
                        }
                        .onFailure {
                            stopWithError("Could not start audio playback.")
                        }
                }
                setOnCompletionListener {
                    abandonAudioFocus()
                    _state.value = _state.value.copy(
                        playing = false,
                        buffering = false,
                        positionMs = 0
                    )
                }
                setOnErrorListener { _, _, _ ->
                    stopWithError("Unable to play this audio message.")
                    true
                }
                prepareAsync()
            }
            player = mp
            prepared = false
            _state.value = VoicePlaybackState(
                activeMediaId = mediaId,
                playing = false,
                buffering = true,
                speed = speed,
                positionMs = 0,
                durationMs = 0,
                error = null
            )
        } catch (_: Exception) {
            stopWithError("Unable to initialize audio playback.")
        }
    }

    fun seekTo(mediaId: String, fraction: Float) {
        val current = _state.value
        val mp = player ?: return
        if (current.activeMediaId != mediaId || !prepared || current.durationMs <= 0) return
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (current.durationMs * clamped).toInt().coerceIn(0, current.durationMs)
        runCatching { mp.seekTo(targetMs) }
            .onSuccess {
                _state.value = _state.value.copy(positionMs = targetMs)
            }
    }

    fun cycleSpeed() {
        val next = when (_state.value.speed) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        _state.value = _state.value.copy(speed = next)
        player?.let { mp ->
            if (prepared && runCatching { mp.isPlaying }.getOrDefault(false)) {
                applySpeed(mp, next)
            }
        }
    }

    fun refreshProgress() {
        val mp = player ?: return
        if (prepared && _state.value.playing) {
            runCatching {
                _state.value = _state.value.copy(
                    positionMs = mp.currentPosition.coerceAtLeast(0),
                    durationMs = mp.duration.coerceAtLeast(1)
                )
            }
        }
    }

    private fun pauseInternal() {
        val mp = player ?: return
        if (prepared && runCatching { mp.isPlaying }.getOrDefault(false)) {
            runCatching { mp.pause() }
            abandonAudioFocus()
            _state.value = _state.value.copy(
                playing = false,
                positionMs = runCatching { mp.currentPosition }.getOrDefault(_state.value.positionMs)
            )
        }
    }

    private fun applySpeed(mp: MediaPlayer, speed: Float) {
        runCatching {
            val params: PlaybackParams = mp.playbackParams
            params.speed = speed
            mp.playbackParams = params
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(speechAttributes)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            focusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusChangeListener) }
        }
    }

    private fun stopWithError(message: String) {
        val activeId = _state.value.activeMediaId
        val speed = _state.value.speed
        releasePlayer()
        _state.value = VoicePlaybackState(activeMediaId = activeId, speed = speed, error = message)
    }

    fun stop() {
        val speed = _state.value.speed
        releasePlayer()
        _state.value = VoicePlaybackState(speed = speed)
    }

    private fun releasePlayer() {
        prepared = false
        val active = player
        player = null
        runCatching { active?.stop() }
        runCatching { active?.release() }
        abandonAudioFocus()
    }
}
