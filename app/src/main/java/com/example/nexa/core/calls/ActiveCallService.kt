package com.example.nexa.core.calls

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.notifications.NexaNotificationHelper

class ActiveCallService : Service() {

    companion object {
        const val ACTION_START = "com.example.nexa.call.ACTION_START"
        const val ACTION_UPDATE = "com.example.nexa.call.ACTION_UPDATE"
        const val ACTION_TOGGLE_MUTE = "com.example.nexa.call.ACTION_TOGGLE_MUTE"
        const val ACTION_END = "com.example.nexa.call.ACTION_END"
        const val ACTION_STOP = "com.example.nexa.call.ACTION_STOP"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_PEER_NAME = "extra_peer_name"
        const val EXTRA_STATUS_TEXT = "extra_status_text"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_CAMERA_ACTIVE = "extra_camera_active"
        const val EXTRA_IS_MUTED = "extra_is_muted"
        const val EXTRA_USE_PROXIMITY = "extra_use_proximity"

        private const val REQ_TOGGLE_MUTE = 52_101
        private const val REQ_END_CALL = 52_102
        private const val MAX_WAKELOCK_MS = 4L * 60L * 60L * 1000L
    }

    private var proximityLock: PowerManager.WakeLock? = null
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_MUTE -> {
                runCatching { AppContainer.getInstance(applicationContext).callController.toggleMute() }
                return START_NOT_STICKY
            }
            ACTION_END -> {
                runCatching { AppContainer.getInstance(applicationContext).callController.endOrDeclineCall() }
                stopCallService()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopCallService()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_UPDATE -> {
                val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
                if (callId.isBlank()) {
                    stopCallService()
                    return START_NOT_STICKY
                }
                val peerName = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "Nexa call" }
                val statusText = intent.getStringExtra(EXTRA_STATUS_TEXT).orEmpty().ifBlank { "Ongoing" }
                val isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
                val cameraActive = intent.getBooleanExtra(EXTRA_CAMERA_ACTIVE, false)
                val isMuted = intent.getBooleanExtra(EXTRA_IS_MUTED, false)
                val useProximity = intent.getBooleanExtra(EXTRA_USE_PROXIMITY, false)

                updateProximityLock(useProximity)
                if (!promoteOrUpdateForeground(callId, peerName, statusText, isVideo, cameraActive, isMuted)) {
                    stopCallService()
                }
                return START_NOT_STICKY
            }
            else -> {
                if (!inForeground) stopCallService()
                return START_NOT_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopCallService()
    }

    override fun onDestroy() {
        releaseProximityLock()
        inForeground = false
        super.onDestroy()
    }

    private fun promoteOrUpdateForeground(
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean
    ): Boolean {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) return false
        val hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        NexaNotificationHelper.createChannels(this)
        val muteIntent = PendingIntent.getService(
            this,
            REQ_TOGGLE_MUTE,
            Intent(this, ActiveCallService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val endIntent = PendingIntent.getService(
            this,
            REQ_END_CALL,
            Intent(this, ActiveCallService::class.java).setAction(ACTION_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NexaNotificationHelper.buildActiveCallNotification(
            context = this,
            callId = callId,
            peerName = peerName,
            statusText = statusText,
            isVideo = isVideo,
            isMuted = isMuted,
            toggleMuteIntent = muteIntent,
            endCallIntent = endIntent
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (isVideo && cameraActive && hasCam) {
                mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            mask
        } else {
            0
        }

        return try {
            ServiceCompat.startForeground(
                this,
                NexaNotificationHelper.ACTIVE_CALL_NOTIF_ID,
                notification,
                fgsType
            )
            inForeground = true
            true
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun updateProximityLock(enable: Boolean) {
        if (!enable) {
            releaseProximityLock()
            return
        }
        val current = proximityLock
        if (current != null && current.isHeld) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                val lock = current ?: pm.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "nexa:active_call_proximity"
                ).also {
                    it.setReferenceCounted(false)
                    proximityLock = it
                }
                lock.acquire(MAX_WAKELOCK_MS)
            }
        }
    }

    private fun releaseProximityLock() {
        val lock = proximityLock ?: return
        runCatching {
            if (lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
        }
        proximityLock = null
    }

    private fun stopCallService() {
        releaseProximityLock()
        inForeground = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }
}
