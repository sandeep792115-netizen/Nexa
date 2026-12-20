package com.example.nexa.core.common

import java.net.URI
import java.util.Locale

enum class LinkCategory(val label: String) {
    YOUTUBE("YouTube"),
    TELEGRAM("Telegram"),
    WHATSAPP("WhatsApp"),
    INSTAGRAM("Instagram"),
    GITHUB("GitHub"),
    X("X / Twitter"),
    WEB("Website")
}

data class DetectedLink(
    val url: String,
    val displayUrl: String,
    val host: String,
    val category: LinkCategory,
    val startIndex: Int,
    val endIndex: Int
)

/**
 * Safe HTTPS link extraction and classification for clickable URLs and rich preview cards.
 * Only permits `https://` links without embedded credentials to prevent phishing/cleartext exposure.
 */
object LinkUtils {
    private val URL_REGEX = Regex(
        """https://[a-zA-Z0-9.\-]+(:[0-9]{1,5})?(/[^\s<>"'\)]*)?"""
    )

    fun extractLinks(text: String): List<DetectedLink> {
        if (text.isBlank() || !text.contains("https://", ignoreCase = true)) return emptyList()
        return URL_REGEX.findAll(text).mapNotNull { match ->
            val raw = match.value.trimEnd('.', ',', ';', ':', '!', '?')
            if (!Validators.isSafeHttpsUrl(raw)) return@mapNotNull null
            val host = runCatching { URI(raw).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            if (host.isBlank()) return@mapNotNull null
            DetectedLink(
                url = raw,
                displayUrl = raw,
                host = host.removePrefix("www."),
                category = classifyHost(host),
                startIndex = match.range.first,
                endIndex = match.range.first + raw.length
            )
        }.toList()
    }

    fun firstLink(text: String): DetectedLink? = extractLinks(text).firstOrNull()

    fun classifyHost(hostRaw: String): LinkCategory {
        val h = hostRaw.lowercase(Locale.US).removePrefix("www.").removePrefix("m.")
        return when {
            h == "youtube.com" || h == "youtu.be" || h.endsWith(".youtube.com") -> LinkCategory.YOUTUBE
            h == "t.me" || h == "telegram.me" || h.endsWith(".telegram.org") -> LinkCategory.TELEGRAM
            h == "wa.me" || h == "api.whatsapp.com" || h == "chat.whatsapp.com" || h == "whatsapp.com" -> LinkCategory.WHATSAPP
            h == "instagram.com" || h.endsWith(".instagram.com") -> LinkCategory.INSTAGRAM
            h == "github.com" || h.endsWith(".github.com") -> LinkCategory.GITHUB
            h == "x.com" || h == "twitter.com" || h.endsWith(".twitter.com") -> LinkCategory.X
            else -> LinkCategory.WEB
        }
    }

    fun previewTitleFor(link: DetectedLink): String = when (link.category) {
        LinkCategory.YOUTUBE -> "YouTube Video"
        LinkCategory.TELEGRAM -> "Telegram Link"
        LinkCategory.WHATSAPP -> "WhatsApp Link"
        LinkCategory.INSTAGRAM -> "Instagram Post"
        LinkCategory.GITHUB -> "GitHub Repository"
        LinkCategory.X -> "Post on X"
        LinkCategory.WEB -> link.host.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    fun previewSubtitleFor(link: DetectedLink): String = when (link.category) {
        LinkCategory.YOUTUBE -> "Opens in YouTube or your browser"
        LinkCategory.TELEGRAM -> "Opens Telegram channel or chat"
        LinkCategory.WHATSAPP -> "Opens WhatsApp link externally"
        else -> link.host
    }
}
