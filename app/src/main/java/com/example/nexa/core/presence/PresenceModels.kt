package com.example.nexa.core.presence

import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.TypingStatus
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Visibility scope for presence, last seen, and typing indicators.
 * Persisted as lowercase raw string for Firestore backward compatibility.
 */
enum class VisibilityScope(val raw: String, val label: String) {
    EVERYONE("everyone", "Everyone"),
    CONTACTS("contacts", "My Contacts"),
    NOBODY("nobody", "Nobody");

    companion object {
        fun fromRaw(raw: String?, legacyAllow: Boolean = true): VisibilityScope = when (raw) {
            "everyone" -> EVERYONE
            "contacts" -> CONTACTS
            "nobody" -> NOBODY
            else -> if (legacyAllow) EVERYONE else NOBODY
        }
    }
}

/**
 * Live activity state broadcast inside a conversation (ephemeral, never stored as a permanent message).
 */
enum class LiveActivity(val raw: String, val singleLabel: String) {
    IDLE("idle", ""),
    TYPING("typing", "is typing…"),
    RECORDING_VOICE("recording_voice", "Recording voice message…"),
    RECORDING_VIDEO("recording_video", "Recording video message…"),
    UPLOADING_PHOTO("uploading_photo", "Uploading a photo…"),
    SENDING_VIDEO("sending_video", "Sending a video…"),
    UPLOADING_DOCUMENT("uploading_document", "Uploading a document…"),
    SENDING_MESSAGE("sending_message", "Sending a message…");

    companion object {
        fun fromRaw(raw: String?): LiveActivity =
            entries.firstOrNull { it.raw == raw } ?: if (raw.isNullOrBlank()) TYPING else IDLE
    }
}

/**
 * High-level network & session connection state for header display.
 */
enum class ConnectionState {
    CONNECTED,
    CONNECTING,
    RECONNECTING,
    OFFLINE
}

/**
 * Represents a single device's ephemeral presence session stored under
 * `presence/{uid}/sessions/{deviceId}` (and mirrored to RTDB once provisioned).
 */
data class DevicePresenceSession(
    val deviceId: String = "",
    val state: String = PresenceConstants.STATE_OFFLINE, // "online", "background", "offline"
    val lastHeartbeatMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val serverUpdatedAt: Timestamp? = null,
    val platform: String = "android"
) {
    fun isFreshOnline(nowMs: Long): Boolean {
        if (state != PresenceConstants.STATE_ONLINE) return false
        val referenceMs = effectiveTimestampMs()
        if (referenceMs <= 0L) return false
        val expiredByTtl = expiresAtMs in 1L..nowMs
        return !expiredByTtl && (nowMs - referenceMs) <= PresenceConstants.STALE_SESSION_THRESHOLD_MS
    }

    fun effectiveTimestampMs(): Long {
        val serverMs = serverUpdatedAt?.toDate()?.time ?: 0L
        return if (serverMs > 0L) serverMs else lastHeartbeatMs
    }
}

/**
 * Aggregated presence across all active devices for a user.
 */
data class AggregatedPresence(
    val uid: String,
    val online: Boolean,
    val recentlyActive: Boolean,
    val activeDeviceCount: Int,
    val lastActiveAtMs: Long?
)

/**
 * Resolved presence ready for UI rendering after privacy & block evaluation.
 */
data class ResolvedUserPresence(
    val showGreenDot: Boolean,
    val showGreyDot: Boolean,
    val statusText: String,
    val isOnlineVisible: Boolean,
    val isRecentlyActive: Boolean,
    val hiddenByPrivacy: Boolean
)

object PresenceConstants {
    const val STATE_ONLINE = "online"
    const val STATE_BACKGROUND = "background"
    const val STATE_OFFLINE = "offline"

    /** Foreground heartbeat interval to keep session alive without excessive writes. */
    const val HEARTBEAT_INTERVAL_MS = 45_000L

    /** Sessions older than this threshold without a heartbeat are treated as stale/offline. */
    const val STALE_SESSION_THRESHOLD_MS = 120_000L

    /** Session TTL written on each heartbeat for server/client stale cleanup. */
    const val SESSION_TTL_MS = 150_000L

    /** Grace window on brief connectivity blips so users don't flicker offline. */
    const val DISCONNECT_GRACE_PERIOD_MS = 8_000L

    /** Window after last disconnect during which a user is labeled "Recently active". */
    const val RECENTLY_ACTIVE_WINDOW_MS = 15 * 60_000L

    /** Minimum interval between active typing heartbeats to avoid write storms. */
    const val TYPING_THROTTLE_MS = 2_500L

    /** Typing indicators older than this are ignored as stale. */
    const val TYPING_STALE_TTL_MS = 10_000L

    /** Auto-clear typing after inactivity even if user keeps composer open. */
    const val TYPING_AUTO_CLEAR_MS = 4_500L
}

/**
 * Aggregates multi-device presence sessions and applies stale-session filtering.
 */
object PresenceAggregator {
    fun aggregate(
        uid: String,
        sessions: List<DevicePresenceSession>,
        nowMs: Long = System.currentTimeMillis()
    ): AggregatedPresence {
        if (sessions.isEmpty()) {
            return AggregatedPresence(
                uid = uid,
                online = false,
                recentlyActive = false,
                activeDeviceCount = 0,
                lastActiveAtMs = null
            )
        }
        val freshOnline = sessions.filter { it.isFreshOnline(nowMs) }
        val latestMs = sessions
            .mapNotNull { it.effectiveTimestampMs().takeIf { ms -> ms > 0L } }
            .maxOrNull()
        val isOnline = freshOnline.isNotEmpty()
        val recentlyActive = !isOnline && latestMs != null &&
            (nowMs - latestMs) in 0L..PresenceConstants.RECENTLY_ACTIVE_WINDOW_MS
        return AggregatedPresence(
            uid = uid,
            online = isOnline,
            recentlyActive = recentlyActive,
            activeDeviceCount = freshOnline.size,
            lastActiveAtMs = latestMs
        )
    }

    /** Identifies expired/stale sessions safe to prune on the client or scheduled job. */
    fun findStaleSessionIds(
        sessions: List<DevicePresenceSession>,
        nowMs: Long = System.currentTimeMillis(),
        pruneAfterMs: Long = PresenceConstants.STALE_SESSION_THRESHOLD_MS * 2
    ): List<String> = sessions.filter { s ->
        val ts = s.effectiveTimestampMs()
        (s.state == PresenceConstants.STATE_ONLINE && !s.isFreshOnline(nowMs)) ||
            (ts > 0L && (nowMs - ts) > pruneAfterMs)
    }.map { it.deviceId }.filter { it.isNotBlank() }
}

/**
 * Centralized privacy gate for online status, last seen, and typing/activity visibility.
 */
object PresencePrivacyEvaluator {
    fun canView(
        scope: VisibilityScope,
        viewerUid: String,
        targetUid: String,
        targetContacts: Set<String>,
        blockedByTarget: Boolean,
        blockedByViewer: Boolean
    ): Boolean {
        if (viewerUid == targetUid) return true
        if (blockedByTarget || blockedByViewer) return false
        return when (scope) {
            VisibilityScope.EVERYONE -> true
            VisibilityScope.CONTACTS -> viewerUid in targetContacts
            VisibilityScope.NOBODY -> false
        }
    }

    fun resolveUserPresence(
        target: PublicUser,
        aggregated: AggregatedPresence?,
        viewerUid: String,
        targetHasViewerAsContact: Boolean,
        blockedByTarget: Boolean,
        blockedByViewer: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): ResolvedUserPresence {
        val targetUid = target.effectiveUid
        val contacts = if (targetHasViewerAsContact) setOf(viewerUid) else emptySet()
        if (viewerUid != targetUid && (blockedByTarget || blockedByViewer)) {
            return ResolvedUserPresence(
                showGreenDot = false,
                showGreyDot = false,
                statusText = "",
                isOnlineVisible = false,
                isRecentlyActive = false,
                hiddenByPrivacy = true
            )
        }

        val hideWhileUsing = target.hideOnlineWhileUsing
        val onlineScope = VisibilityScope.fromRaw(target.onlineVisibility, legacyAllow = target.showOnline)
        val lastSeenScope = VisibilityScope.fromRaw(target.lastSeenVisibility, legacyAllow = target.showLastSeen)

        val allowOnline = !hideWhileUsing && canView(
            scope = onlineScope,
            viewerUid = viewerUid,
            targetUid = targetUid,
            targetContacts = contacts,
            blockedByTarget = blockedByTarget,
            blockedByViewer = blockedByViewer
        )
        val allowLastSeen = canView(
            scope = lastSeenScope,
            viewerUid = viewerUid,
            targetUid = targetUid,
            targetContacts = contacts,
            blockedByTarget = blockedByTarget,
            blockedByViewer = blockedByViewer
        )

        val rawOnline = aggregated?.online ?: target.online
        val rawLastActiveMs = aggregated?.lastActiveAtMs ?: target.lastSeenAt?.toDate()?.time
        val isOnlineNow = rawOnline && allowOnline
        val isRecent = !rawOnline && rawLastActiveMs != null &&
            (nowMs - rawLastActiveMs) in 0L..PresenceConstants.RECENTLY_ACTIVE_WINDOW_MS

        if (isOnlineNow) {
            return ResolvedUserPresence(
                showGreenDot = true,
                showGreyDot = false,
                statusText = "Online",
                isOnlineVisible = true,
                isRecentlyActive = false,
                hiddenByPrivacy = false
            )
        }

        if (allowLastSeen && rawLastActiveMs != null && rawLastActiveMs > 0L) {
            val formatted = PresenceFormatter.formatLastSeen(
                lastActiveMs = rawLastActiveMs,
                nowMs = nowMs,
                timeZone = timeZone,
                locale = locale
            )
            return ResolvedUserPresence(
                showGreenDot = false,
                showGreyDot = true,
                statusText = formatted,
                isOnlineVisible = false,
                isRecentlyActive = isRecent,
                hiddenByPrivacy = false
            )
        }

        // Neither online nor last-seen permitted -> show clean neutral status without leaking timestamps.
        val neutralText = when {
            allowOnline && !rawOnline -> "Offline"
            isRecent && allowLastSeen -> "Recently active"
            else -> ""
        }
        return ResolvedUserPresence(
            showGreenDot = false,
            showGreyDot = allowOnline && !rawOnline,
            statusText = neutralText,
            isOnlineVisible = false,
            isRecentlyActive = false,
            hiddenByPrivacy = !allowOnline && !allowLastSeen
        )
    }

    fun canShowTypingFrom(
        senderProfile: PublicUser?,
        viewerUid: String,
        senderHasViewerAsContact: Boolean,
        blockedBySender: Boolean,
        blockedByViewer: Boolean
    ): Boolean {
        if (senderProfile == null) return !blockedBySender && !blockedByViewer
        if (senderProfile.effectiveUid == viewerUid) return false
        val scope = VisibilityScope.fromRaw(senderProfile.typingVisibility, legacyAllow = true)
        val contacts = if (senderHasViewerAsContact) setOf(viewerUid) else emptySet()
        return canView(
            scope = scope,
            viewerUid = viewerUid,
            targetUid = senderProfile.effectiveUid,
            targetContacts = contacts,
            blockedByTarget = blockedBySender,
            blockedByViewer = blockedByViewer
        )
    }
}

/**
 * Formats timestamps and live group typing/activity summaries in the viewer's local timezone.
 */
object PresenceFormatter {
    fun formatConnectionStatus(state: ConnectionState): String? = when (state) {
        ConnectionState.CONNECTED -> null
        ConnectionState.CONNECTING -> "Connecting…"
        ConnectionState.RECONNECTING -> "Reconnecting…"
        ConnectionState.OFFLINE -> "Waiting for network…"
    }

    /**
     * Produces human-readable relative/absolute last-seen labels in the viewer's local timezone:
     * - "Last seen just now"
     * - "Last seen 1 minute ago"
     * - "Last seen 30 minutes ago"
     * - "Last seen 2 hours ago"
     * - "Last seen today at 4:30 PM"
     * - "Last seen yesterday at 9:15 AM"
     * - "Last seen 15 December at 6:20 PM"
     * - "Last active 18 December 2026 at 7:45 PM" (previous calendar years)
     */
    fun formatLastSeen(
        lastActiveMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (lastActiveMs <= 0L) return "Offline"
        val diffMs = (nowMs - lastActiveMs).coerceAtLeast(0L)
        val diffMinutes = diffMs / 60_000L
        val diffHours = diffMs / 3_600_000L

        val nowCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance(timeZone, locale).apply { timeInMillis = lastActiveMs }
        val timeFmt = SimpleDateFormat("h:mm a", locale).apply { this.timeZone = timeZone }
        val timeStr = timeFmt.format(Date(lastActiveMs))

        val sameDay = isSameDay(nowCal, targetCal)
        val yesterday = isYesterday(nowCal, targetCal)
        val sameYear = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)

        return when {
            diffMs < 60_000L -> "Last seen just now"
            diffMinutes == 1L -> "Last seen 1 minute ago"
            diffMinutes < 60L -> "Last seen $diffMinutes minutes ago"
            diffHours == 1L && sameDay -> "Last seen 1 hour ago"
            diffHours in 2L..5L && sameDay -> "Last seen $diffHours hours ago"
            sameDay -> "Last seen today at $timeStr"
            yesterday -> "Last seen yesterday at $timeStr"
            sameYear -> {
                val dateFmt = SimpleDateFormat("d MMMM", locale).apply { this.timeZone = timeZone }
                "Last seen ${dateFmt.format(Date(lastActiveMs))} at $timeStr"
            }
            else -> {
                val fullFmt = SimpleDateFormat("d MMMM yyyy", locale).apply { this.timeZone = timeZone }
                "Last active ${fullFmt.format(Date(lastActiveMs))} at $timeStr"
            }
        }
    }

    /**
     * Formats exact "Last active 18 December 2026 at 7:45 PM" for profile details screens.
     */
    fun formatLastActiveDetailed(
        lastActiveMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (lastActiveMs <= 0L) return "Offline"
        val dateFmt = SimpleDateFormat("d MMMM yyyy", locale).apply { this.timeZone = timeZone }
        val timeFmt = SimpleDateFormat("h:mm a", locale).apply { this.timeZone = timeZone }
        return "Last active ${dateFmt.format(Date(lastActiveMs))} at ${timeFmt.format(Date(lastActiveMs))}"
    }

    /**
     * Formats active typing & live activity indicators for direct chats, group headers, and chat list rows.
     * Examples:
     * - "Sandeep is typing…"
     * - "2 people are typing…"
     * - "Several people are typing…"
     * - "Alex: Recording voice message…"
     */
    fun formatTypingAndActivity(
        statuses: List<TypingStatus>,
        isGroup: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        val active = statuses.filter { isStatusFresh(it, nowMs) }
        if (active.isEmpty()) return null

        // Prioritize non-typing live activities (recording/uploading) when present.
        val special = active.firstOrNull {
            val act = LiveActivity.fromRaw(it.activity)
            act != LiveActivity.IDLE && act != LiveActivity.TYPING
        }
        if (special != null) {
            val label = LiveActivity.fromRaw(special.activity).singleLabel
            return if (isGroup) "${special.displayName.ifBlank { "Someone" }}: $label" else label
        }

        val typers = active.filter {
            it.typing && (it.activity.isBlank() || it.activity == LiveActivity.TYPING.raw)
        }.distinctBy { it.uid }

        return when (typers.size) {
            0 -> null
            1 -> {
                val name = typers.first().displayName.ifBlank { "Someone" }
                "$name is typing…"
            }
            2 -> "2 people are typing…"
            else -> "Several people are typing…"
        }
    }

    fun isStatusFresh(status: TypingStatus, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!status.typing) return false
        val act = LiveActivity.fromRaw(status.activity)
        if (act == LiveActivity.IDLE) return false
        val serverMs = status.updatedAt?.toDate()?.time ?: 0L
        val refMs = if (serverMs > 0L) serverMs else status.clientUpdatedAtMs
        if (refMs <= 0L) return false
        return (nowMs - refMs) <= PresenceConstants.TYPING_STALE_TTL_MS
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(now: Calendar, target: Calendar): Boolean {
        val y = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return isSameDay(y, target)
    }
}

/**
 * Throttles outgoing typing/activity writes so continuous keystrokes never spam Firestore/RTDB.
 */
class TypingThrottle(
    private val minIntervalMs: Long = PresenceConstants.TYPING_THROTTLE_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastConversationId: String? = null
    private var lastActivity: LiveActivity = LiveActivity.IDLE
    private var lastSentAtMs: Long = 0L

    fun shouldSend(conversationId: String, activity: LiveActivity): Boolean {
        val now = clockMs()
        // Always flush IDLE (stop typing/activity) immediately if we were previously active.
        if (activity == LiveActivity.IDLE) {
            val wasActive = lastActivity != LiveActivity.IDLE || lastConversationId != conversationId
            lastConversationId = conversationId
            lastActivity = LiveActivity.IDLE
            lastSentAtMs = now
            return wasActive
        }
        val changedContext = lastConversationId != conversationId || lastActivity != activity
        val intervalElapsed = (now - lastSentAtMs) >= minIntervalMs
        return if (changedContext || intervalElapsed) {
            lastConversationId = conversationId
            lastActivity = activity
            lastSentAtMs = now
            true
        } else {
            false
        }
    }

    fun reset() {
        lastConversationId = null
        lastActivity = LiveActivity.IDLE
        lastSentAtMs = 0L
    }
}
