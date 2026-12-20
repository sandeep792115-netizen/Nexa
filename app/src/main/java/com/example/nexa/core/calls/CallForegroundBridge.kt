package com.example.nexa.core.calls

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

interface CallForegroundBridge {
    fun start(
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean,
        useProximity: Boolean
    )

    fun update(
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean,
        useProximity: Boolean
    )

    fun stop()
}

class AndroidCallForegroundBridge(context: Context) : CallForegroundBridge {
    private val appContext = context.applicationContext

    override fun start(
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean,
        useProximity: Boolean
    ) {
        val intent = buildIntent(
            ActiveCallService.ACTION_START,
            callId,
            peerName,
            statusText,
            isVideo,
            cameraActive,
            isMuted,
            useProximity
        )
        runCatching { ContextCompat.startForegroundService(appContext, intent) }
    }

    override fun update(
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean,
        useProximity: Boolean
    ) {
        val intent = buildIntent(
            ActiveCallService.ACTION_UPDATE,
            callId,
            peerName,
            statusText,
            isVideo,
            cameraActive,
            isMuted,
            useProximity
        )
        runCatching { appContext.startService(intent) }
    }

    override fun stop() {
        val intent = Intent(appContext, ActiveCallService::class.java).apply {
            action = ActiveCallService.ACTION_STOP
        }
        runCatching { appContext.stopService(intent) }
    }

    private fun buildIntent(
        action: String,
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        cameraActive: Boolean,
        isMuted: Boolean,
        useProximity: Boolean
    ): Intent = Intent(appContext, ActiveCallService::class.java).apply {
        this.action = action
        putExtra(ActiveCallService.EXTRA_CALL_ID, callId)
        putExtra(ActiveCallService.EXTRA_PEER_NAME, peerName)
        putExtra(ActiveCallService.EXTRA_STATUS_TEXT, statusText)
        putExtra(ActiveCallService.EXTRA_IS_VIDEO, isVideo)
        putExtra(ActiveCallService.EXTRA_CAMERA_ACTIVE, cameraActive)
        putExtra(ActiveCallService.EXTRA_IS_MUTED, isMuted)
        putExtra(ActiveCallService.EXTRA_USE_PROXIMITY, useProximity)
    }
}
