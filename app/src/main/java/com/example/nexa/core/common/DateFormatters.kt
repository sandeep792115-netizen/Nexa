package com.example.nexa.core.common

import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateFormatters {
    fun formatConversationTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return ""
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return when {
            isSameDay(now, target) -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
            isYesterday(now, target) -> "Yesterday"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
                SimpleDateFormat("MMM d", Locale.getDefault()).format(date)
            else -> SimpleDateFormat("MMM d, yy", Locale.getDefault()).format(date)
        }
    }

    fun formatMessageTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return ""
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    }

    fun formatDateSeparator(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return "Today"
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return when {
            isSameDay(now, target) -> "Today"
            isYesterday(now, target) -> "Yesterday"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
                SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(date)
            else -> SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(date)
        }
    }

    fun formatFullDate(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return "Unknown"
        return SimpleDateFormat("MMM d, yyyy 'at' HH:mm", Locale.getDefault()).format(date)
    }

    fun formatDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val mins = safe / 60
        val secs = safe % 60
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun formatFileSize(bytes: Long): String {
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun isSameDay(a: Date?, b: Date?): Boolean {
        if (a == null || b == null) return false
        val ca = Calendar.getInstance().apply { time = a }
        val cb = Calendar.getInstance().apply { time = b }
        return isSameDay(ca, cb)
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(now: Calendar, target: Calendar): Boolean {
        val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return isSameDay(yesterday, target)
    }
}
