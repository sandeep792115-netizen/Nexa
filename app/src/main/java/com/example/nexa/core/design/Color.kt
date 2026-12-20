package com.example.nexa.core.design

import androidx.compose.ui.graphics.Color
import com.example.nexa.core.datastore.AccentPreset

// Dark charcoal surfaces
val ObsidianBg = Color(0xFF0B0F1A)
val ObsidianSurface = Color(0xFF101625)
val ObsidianContainer = Color(0xFF161E31)
val ObsidianContainerHigh = Color(0xFF1E2740)
val ObsidianOutline = Color(0xFF2B3552)
val ObsidianText = Color(0xFFF1F5F9)
val ObsidianTextMuted = Color(0xFF94A3B8)

// AMOLED true black surfaces
val AmoledBg = Color(0xFF000000)
val AmoledSurface = Color(0xFF07090F)
val AmoledContainer = Color(0xFF0E121D)
val AmoledContainerHigh = Color(0xFF161C2C)
val AmoledOutline = Color(0xFF222A40)

// Light porcelain surfaces
val LightBg = Color(0xFFF5F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightContainer = Color(0xFFECEFF7)
val LightContainerHigh = Color(0xFFE2E7F3)
val LightOutline = Color(0xFFCBD4E6)
val LightText = Color(0xFF0F172A)
val LightTextMuted = Color(0xFF475569)

// Semantic tokens
val StatusOnline = Color(0xFF22C55E)
val StatusWarning = Color(0xFFF59E0B)
val StatusDanger = Color(0xFFEF4444)
val StatusInfo = Color(0xFF38BDF8)

data class AccentTokens(
    val primaryDark: Color,
    val secondaryDark: Color,
    val containerDark: Color,
    val primaryLight: Color,
    val secondaryLight: Color,
    val containerLight: Color,
    val bubbleStart: Color,
    val bubbleEnd: Color
)

fun accentTokensFor(preset: AccentPreset): AccentTokens = when (preset) {
    AccentPreset.INDIGO -> AccentTokens(
        primaryDark = Color(0xFF818CF8),
        secondaryDark = Color(0xFFA78BFA),
        containerDark = Color(0xFF24285C),
        primaryLight = Color(0xFF4F46E5),
        secondaryLight = Color(0xFF7C3AED),
        containerLight = Color(0xFFE0E7FF),
        bubbleStart = Color(0xFF4F46E5),
        bubbleEnd = Color(0xFF6D28D9)
    )
    AccentPreset.VIOLET -> AccentTokens(
        primaryDark = Color(0xFFA78BFA),
        secondaryDark = Color(0xFF38BDF8),
        containerDark = Color(0xFF2E2258),
        primaryLight = Color(0xFF7C3AED),
        secondaryLight = Color(0xFF2563EB),
        containerLight = Color(0xFFEDE9FE),
        bubbleStart = Color(0xFF7C3AED),
        bubbleEnd = Color(0xFF4F46E5)
    )
    AccentPreset.ELECTRIC_BLUE -> AccentTokens(
        primaryDark = Color(0xFF38BDF8),
        secondaryDark = Color(0xFF818CF8),
        containerDark = Color(0xFF10314B),
        primaryLight = Color(0xFF0284C7),
        secondaryLight = Color(0xFF4F46E5),
        containerLight = Color(0xFFE0F2FE),
        bubbleStart = Color(0xFF0284C7),
        bubbleEnd = Color(0xFF4F46E5)
    )
    AccentPreset.CYAN -> AccentTokens(
        primaryDark = Color(0xFF22D3EE),
        secondaryDark = Color(0xFF818CF8),
        containerDark = Color(0xFF0E3440),
        primaryLight = Color(0xFF0891B2),
        secondaryLight = Color(0xFF4F46E5),
        containerLight = Color(0xFFCFFAFE),
        bubbleStart = Color(0xFF0891B2),
        bubbleEnd = Color(0xFF2563EB)
    )
    AccentPreset.ROSE -> AccentTokens(
        primaryDark = Color(0xFFFB7185),
        secondaryDark = Color(0xFFA78BFA),
        containerDark = Color(0xFF471B2B),
        primaryLight = Color(0xFFE11D48),
        secondaryLight = Color(0xFF7C3AED),
        containerLight = Color(0xFFFFE4E6),
        bubbleStart = Color(0xFFE11D48),
        bubbleEnd = Color(0xFF9333EA)
    )
}
