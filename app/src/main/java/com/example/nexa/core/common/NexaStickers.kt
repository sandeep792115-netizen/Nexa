package com.example.nexa.core.common

data class NexaSticker(
    val id: String,
    val emoji: String,
    val label: String
)

/**
 * Curated emoji picker categories and built-in Nexa sticker pack.
 * Works completely offline with zero third-party API keys or tracking.
 */
object NexaStickers {
    val EMOJI_CATEGORIES: Map<String, List<String>> = linkedMapOf(
        "Smileys" to listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "😊",
            "😍", "🥰", "😘", "😎", "🤩", "🥳", "🤔", "😴", "😢", "😭",
            "😮", "😱", "🤗", "🤭", "😇", "😉", "😏", "🤯", "🫡", "🙏"
        ),
        "Gestures" to listOf(
            "👍", "👎", "👏", "🙌", "🤝", "✌️", "🤞", "🤟", "👌", "💪",
            "🫡", "👋", "🎉", "🔥", "❤️", "💜", "💙", "💯", "✨", "⭐"
        ),
        "Life" to listOf(
            "☕", "🍕", "🍔", "🎂", "🚀", "💡", "🎧", "🎮", "📷", "🎬",
            "📍", "⏰", "📅", "✅", "⚡", "🌈", "🌙", "☀️", "🏆", "💎"
        )
    )

    val PACK: List<NexaSticker> = listOf(
        NexaSticker("stk_wave", "👋", "Hey!"),
        NexaSticker("stk_fire", "🔥", "On fire"),
        NexaSticker("stk_rocket", "🚀", "Ship it"),
        NexaSticker("stk_heart", "💜", "Love it"),
        NexaSticker("stk_lol", "😂", "Too funny"),
        NexaSticker("stk_clap", "👏", "Well done"),
        NexaSticker("stk_coffee", "☕", "Break time"),
        NexaSticker("stk_ok", "👌", "Sounds good"),
        NexaSticker("stk_party", "🥳", "Celebrate"),
        NexaSticker("stk_think", "🤔", "Let me think"),
        NexaSticker("stk_hundred", "💯", "100%"),
        NexaSticker("stk_star", "⭐", "Star")
    )

    fun findById(id: String?): NexaSticker? = PACK.firstOrNull { it.id == id }
}
