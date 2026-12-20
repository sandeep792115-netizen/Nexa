package com.example.nexa.core.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat

class CallAudioRouter(
    context: Context,
    private val onRoutesChanged: (active: AudioRoute, available: List<AudioRoute>) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var started = false
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerOn: Boolean = false
    private var focusRequest: AudioFocusRequest? = null
    private var currentRoute: AudioRoute = AudioRoute.EARPIECE

    fun start(defaultSpeaker: Boolean) {
        if (started) return
        started = true
        previousMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerOn = audioManager.isSpeakerphoneOn

        requestCallAudioFocus()
        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }

        val available = detectAvailableRoutes()
        val initial = when {
            AudioRoute.BLUETOOTH in available && !defaultSpeaker -> AudioRoute.BLUETOOTH
            AudioRoute.WIRED in available && !defaultSpeaker -> AudioRoute.WIRED
            defaultSpeaker && AudioRoute.SPEAKER in available -> AudioRoute.SPEAKER
            AudioRoute.EARPIECE in available -> AudioRoute.EARPIECE
            else -> AudioRoute.SPEAKER
        }
        setRoute(initial)
    }

    fun setRoute(route: AudioRoute) {
        if (!started) return
        val available = detectAvailableRoutes()
        val target = if (route in available) route else available.firstOrNull() ?: AudioRoute.SPEAKER
        currentRoute = target

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
            val matching = when (target) {
                AudioRoute.BLUETOOTH -> devices.firstOrNull { isBluetoothType(it.type) }
                AudioRoute.WIRED -> devices.firstOrNull { isWiredType(it.type) }
                AudioRoute.SPEAKER -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                AudioRoute.EARPIECE -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            }
            if (matching != null) {
                runCatching { audioManager.setCommunicationDevice(matching) }
            }
        } else {
            @Suppress("DEPRECATION")
            when (target) {
                AudioRoute.BLUETOOTH -> {
                    runCatching {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                }
                AudioRoute.SPEAKER -> {
                    runCatching {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = true
                    }
                }
                AudioRoute.EARPIECE, AudioRoute.WIRED -> {
                    runCatching {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                }
            }
        }
        onRoutesChanged(target, available)
    }

    fun release() {
        if (!started) return
        started = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
                audioManager.isSpeakerphoneOn = previousSpeakerOn
            }
        }
        runCatching { audioManager.mode = previousMode }
        abandonCallAudioFocus()
    }

    private fun detectAvailableRoutes(): List<AudioRoute> {
        val routes = linkedSetOf<AudioRoute>()
        val canUseBluetooth = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
            if (devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }) routes.add(AudioRoute.EARPIECE)
            if (devices.any { isWiredType(it.type) }) routes.add(AudioRoute.WIRED)
            if (canUseBluetooth && devices.any { isBluetoothType(it.type) }) routes.add(AudioRoute.BLUETOOTH)
            routes.add(AudioRoute.SPEAKER)
        } else {
            val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrDefault(emptyArray())
            val hasWired = outputs.any { isWiredType(it.type) }
            val hasBt = canUseBluetooth && outputs.any { isBluetoothType(it.type) }
            if (hasWired) routes.add(AudioRoute.WIRED) else routes.add(AudioRoute.EARPIECE)
            if (hasBt) routes.add(AudioRoute.BLUETOOTH)
            routes.add(AudioRoute.SPEAKER)
        }
        return routes.toList()
    }

    private fun isWiredType(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET)

    private fun isBluetoothType(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    private fun requestCallAudioFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.requestAudioFocus(
                    { },
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }

    private fun abandonCallAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus { } }
        }
    }
}
