package com.example.nexa.core.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.nexa.core.datastore.AccentPreset
import com.example.nexa.core.datastore.AppPreferences
import com.example.nexa.core.datastore.AppearanceMode
import com.example.nexa.core.datastore.BubbleStyle
import com.example.nexa.core.datastore.WallpaperPreset

@Immutable
data class NexaExtendedColors(
    val bubbleOutgoingStart: Color,
    val bubbleOutgoingEnd: Color,
    val bubbleIncoming: Color,
    val bubbleIncomingText: Color,
    val bubbleOutgoingText: Color,
    val hairline: Color,
    val online: Color,
    val warning: Color,
    val info: Color,
    val danger: Color,
    val isDark: Boolean,
    val isAmoled: Boolean,
    val wallpaper: WallpaperPreset,
    val bubbleStyle: BubbleStyle
)

val LocalNexaColors = staticCompositionLocalOf {
    val accent = accentTokensFor(AccentPreset.INDIGO)
    NexaExtendedColors(
        bubbleOutgoingStart = accent.bubbleStart,
        bubbleOutgoingEnd = accent.bubbleEnd,
        bubbleIncoming = ObsidianContainerHigh,
        bubbleIncomingText = ObsidianText,
        bubbleOutgoingText = Color.White,
        hairline = ObsidianOutline,
        online = StatusOnline,
        warning = StatusWarning,
        info = StatusInfo,
        danger = StatusDanger,
        isDark = true,
        isAmoled = false,
        wallpaper = WallpaperPreset.MIDNIGHT_MESH,
        bubbleStyle = BubbleStyle.TAIL
    )
}

val NexaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NexaTheme(
    preferences: AppPreferences = AppPreferences(),
    content: @Composable () -> Unit
) {
    val accent = accentTokensFor(preferences.accent)
    val isLight = preferences.appearance == AppearanceMode.LIGHT
    val isAmoled = preferences.appearance == AppearanceMode.AMOLED

    val colorScheme = if (isLight) {
        lightColorScheme(
            primary = accent.primaryLight,
            onPrimary = Color.White,
            primaryContainer = accent.containerLight,
            onPrimaryContainer = accent.primaryLight,
            secondary = accent.secondaryLight,
            onSecondary = Color.White,
            secondaryContainer = LightContainerHigh,
            onSecondaryContainer = LightText,
            tertiary = StatusInfo,
            onTertiary = Color.White,
            background = LightBg,
            onBackground = LightText,
            surface = LightSurface,
            onSurface = LightText,
            surfaceVariant = LightContainer,
            onSurfaceVariant = LightTextMuted,
            surfaceContainerLowest = LightSurface,
            surfaceContainerLow = LightSurface,
            surfaceContainer = LightContainer,
            surfaceContainerHigh = LightContainerHigh,
            outline = LightOutline,
            outlineVariant = LightOutline.copy(alpha = 0.6f),
            error = StatusDanger,
            onError = Color.White
        )
    } else {
        val bg = if (isAmoled) AmoledBg else ObsidianBg
        val surface = if (isAmoled) AmoledSurface else ObsidianSurface
        val container = if (isAmoled) AmoledContainer else ObsidianContainer
        val containerHigh = if (isAmoled) AmoledContainerHigh else ObsidianContainerHigh
        val outline = if (isAmoled) AmoledOutline else ObsidianOutline
        darkColorScheme(
            primary = accent.primaryDark,
            onPrimary = Color(0xFF0A0D18),
            primaryContainer = accent.containerDark,
            onPrimaryContainer = Color(0xFFE0E7FF),
            secondary = accent.secondaryDark,
            onSecondary = Color(0xFF0A0D18),
            secondaryContainer = containerHigh,
            onSecondaryContainer = ObsidianText,
            tertiary = StatusInfo,
            onTertiary = Color(0xFF07131E),
            background = bg,
            onBackground = ObsidianText,
            surface = surface,
            onSurface = ObsidianText,
            surfaceVariant = container,
            onSurfaceVariant = ObsidianTextMuted,
            surfaceContainerLowest = bg,
            surfaceContainerLow = surface,
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            outline = outline,
            outlineVariant = outline.copy(alpha = 0.65f),
            error = StatusDanger,
            onError = Color.White
        )
    }

    val extended = NexaExtendedColors(
        bubbleOutgoingStart = accent.bubbleStart,
        bubbleOutgoingEnd = accent.bubbleEnd,
        bubbleIncoming = if (isLight) LightSurface else if (isAmoled) AmoledContainerHigh else ObsidianContainerHigh,
        bubbleIncomingText = if (isLight) LightText else ObsidianText,
        bubbleOutgoingText = Color.White,
        hairline = colorScheme.outlineVariant,
        online = StatusOnline,
        warning = StatusWarning,
        info = StatusInfo,
        danger = StatusDanger,
        isDark = !isLight,
        isAmoled = isAmoled,
        wallpaper = preferences.wallpaper,
        bubbleStyle = preferences.bubbleStyle
    )

    val currentDensity = LocalDensity.current
    val scaledDensity = Density(
        density = currentDensity.density,
        fontScale = (currentDensity.fontScale * preferences.fontScale).coerceIn(0.8f, 1.8f)
    )

    CompositionLocalProvider(
        LocalNexaColors provides extended,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NexaTypography,
            shapes = NexaShapes,
            content = content
        )
    }
}
