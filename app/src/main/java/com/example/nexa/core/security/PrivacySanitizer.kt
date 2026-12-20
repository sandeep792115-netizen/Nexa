package com.example.nexa.core.security

object PrivacySanitizer {
    private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val PHONE_REGEX = Regex("\\+?[0-9][0-9\\-().\\s]{7,}[0-9]")

    fun redactSensitiveText(input: String): String {
        val noEmail = EMAIL_REGEX.replace(input, "[redacted-email]")
        return PHONE_REGEX.replace(noEmail, "[redacted-phone]")
    }

    fun anonymizeTranscript(
        entries: List<Pair<String, String>>,
        redactPii: Boolean = true
    ): String {
        val speakerMap = linkedMapOf<String, String>()
        return entries.joinToString("\n") { (sender, body) ->
            val label = speakerMap.getOrPut(sender) { "Speaker ${speakerMap.size + 1}" }
            val text = if (redactPii) redactSensitiveText(body) else body
            "$label: $text"
        }
    }
}
