package com.example.nexa.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NexaNotificationHelper {
    const val CHANNEL_MESSAGES = "nexa_messages"
    const val CHANNEL_GROUPS = "nexa_groups"
    const val CHANNEL_CALLS = "nexa_calls"
    const val CHANNEL_ACTIVE_CALL = "nexa_active_call"
    const val CHANNEL_UPLOADS = "nexa_uploads"
    const val CHANNEL_MENTIONS = "nexa_mentions"
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALL_AUTO_ACCEPT = "extra_call_auto_accept"

    private const val INCOMING_CALL_NOTIF_BASE = 51_000
    const val ACTIVE_CALL_NOTIF_ID = 52_001

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_MESSAGES, "Direct Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "One-to-one message alerts"
            },
            NotificationChannel(CHANNEL_GROUPS, "Group Messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Group and community updates"
            },
            NotificationChannel(CHANNEL_CALLS, "Incoming Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming and missed call alerts"
            },
            NotificationChannel(CHANNEL_ACTIVE_CALL, "Ongoing Calls", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Persistent status while a voice or video call is active"
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_UPLOADS, "Media Uploads", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Background progress while sending photos, videos, audio, and documents"
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_MENTIONS, "Mentions", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Replies and direct mentions"
            }
        )
        channels.forEach(manager::createNotificationChannel)
    }

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyMessage(
        context: Context,
        conversationId: String,
        title: String,
        preview: String,
        isGroup: Boolean,
        showPreview: Boolean,
        silent: Boolean
    ) {
        if (!hasPermission(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val channel = if (isGroup) CHANNEL_GROUPS else CHANNEL_MESSAGES
        val bodyText = if (showPreview) preview else "New message"
        val publicNotification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText("New encrypted message")
            .build()
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setSilent(silent)
            .setContentIntent(pendingIntent)
            .setPriority(if (isGroup) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)

        try {
            NotificationManagerCompat.from(context).notify(conversationId.hashCode(), builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun incomingCallNotificationId(callId: String): Int =
        INCOMING_CALL_NOTIF_BASE + (callId.hashCode() and 0x0FFF)

    fun notifyIncomingCall(
        context: Context,
        callId: String,
        callerName: String,
        isVideo: Boolean
    ) {
        if (!hasPermission(context)) return
        createChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_AUTO_ACCEPT, false)
        }
        val openPending = PendingIntent.getActivity(
            context,
            incomingCallNotificationId(callId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = if (isVideo) "Incoming video call" else "Incoming voice call"
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(callerName.ifBlank { "Nexa call" })
            .setContentText(label)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(incomingCallNotificationId(callId), notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelIncomingCall(context: Context, callId: String) {
        cancelNotification(context, incomingCallNotificationId(callId))
    }

    fun buildUploadNotification(
        context: Context,
        fileName: String,
        progressPercent: Int,
        indeterminate: Boolean,
        sendingMessage: Boolean
    ): Notification {
        val statusText = when {
            sendingMessage -> "Sending message…"
            indeterminate -> "Preparing $fileName…"
            else -> "Uploading $fileName ($progressPercent%)"
        }
        return NotificationCompat.Builder(context, CHANNEL_UPLOADS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sending media")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate || sendingMessage)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun buildActiveCallNotification(
        context: Context,
        callId: String,
        peerName: String,
        statusText: String,
        isVideo: Boolean,
        isMuted: Boolean,
        toggleMuteIntent: PendingIntent,
        endCallIntent: PendingIntent
    ): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_AUTO_ACCEPT, false)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            ACTIVE_CALL_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val kind = if (isVideo) "Video call" else "Voice call"
        return NotificationCompat.Builder(context, CHANNEL_ACTIVE_CALL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(peerName.ifBlank { "Nexa call" })
            .setContentText("$kind • $statusText")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentPending)
            .addAction(0, if (isMuted) "Unmute" else "Mute", toggleMuteIntent)
            .addAction(0, "End", endCallIntent)
            .build()
    }

    fun cancelNotification(context: Context, id: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(id)
        } catch (_: Exception) {
        }
    }
}
