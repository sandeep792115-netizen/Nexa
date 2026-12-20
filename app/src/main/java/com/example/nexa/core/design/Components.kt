package com.example.nexa.core.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.nexa.core.common.Validators
import com.example.nexa.core.datastore.BubbleStyle
import com.example.nexa.core.datastore.WallpaperPreset
import kotlin.math.abs

private val AvatarGradients = listOf(
    Color(0xFF4F46E5) to Color(0xFF7C3AED),
    Color(0xFF0284C7) to Color(0xFF4F46E5),
    Color(0xFF0891B2) to Color(0xFF0D9488),
    Color(0xFF7C3AED) to Color(0xFFDB2777),
    Color(0xFF2563EB) to Color(0xFF06B6D4),
    Color(0xFF6366F1) to Color(0xFF38BDF8)
)

@Composable
fun NexaAvatar(
    label: String,
    seed: String,
    modifier: Modifier = Modifier,
    photoUrl: String? = null,
    size: Dp = 46.dp,
    online: Boolean = false,
    showOfflineDot: Boolean = false,
    icon: ImageVector? = null
) {
    val nexaColors = LocalNexaColors.current
    val pair = remember(seed) { AvatarGradients[abs(seed.hashCode()) % AvatarGradients.size] }
    val initials = remember(label) {
        val parts = label.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(pair.first, pair.second))),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.48f)
                )
            } else if (Validators.isSafeHttpsUrl(photoUrl)) {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = "$label avatar",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials,
                    style = if (size >= 56.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (online || showOfflineDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size((size * 0.28f).coerceIn(11.dp, 16.dp))
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(if (online) nexaColors.online else MaterialTheme.colorScheme.outline)
            )
        }
    }
}

@Composable
fun OfflineBanner(isOnline: Boolean, modifier: Modifier = Modifier) {
    if (isOnline) return
    Surface(
        color = LocalNexaColors.current.warning.copy(alpha = 0.16f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudOff,
                contentDescription = "Offline",
                tint = LocalNexaColors.current.warning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Offline — queued messages will retry when reconnected",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = tint.copy(alpha = 0.16f),
        contentColor = tint,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.border(0.5.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun UnreadBadge(count: Long, modifier: Modifier = Modifier) {
    if (count <= 0L) return
    Surface(
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = if (count > 99L) "99+" else count.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun NexaEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    @DrawableRes imageRes: Int? = null,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    actionTag: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (imageRes != null) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, LocalNexaColors.current.hairline, RoundedCornerShape(24.dp))
            )
        } else if (icon != null) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp)
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(14.dp),
                modifier = if (actionTag != null) Modifier.testTag(actionTag) else Modifier
            ) {
                Text(actionLabel)
            }
        }
    }
}

fun messageBubbleShape(style: BubbleStyle, outgoing: Boolean): Shape = when (style) {
    BubbleStyle.ROUNDED -> RoundedCornerShape(20.dp)
    BubbleStyle.MINIMAL -> RoundedCornerShape(10.dp)
    BubbleStyle.TAIL -> if (outgoing) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
    }
}

@Composable
fun ChatWallpaperBackground(
    preset: WallpaperPreset,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val outline = LocalNexaColors.current.hairline
    val isDark = LocalNexaColors.current.isDark

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(bg)
        val alphaBoost = if (isDark) 1f else 0.45f
        when (preset) {
            WallpaperPreset.NONE -> Unit
            WallpaperPreset.MIDNIGHT_MESH -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.14f * alphaBoost), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.18f),
                        radius = size.minDimension * 0.78f
                    ),
                    radius = size.minDimension * 0.78f,
                    center = Offset(size.width * 0.15f, size.height * 0.18f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = 0.12f * alphaBoost), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.78f),
                        radius = size.minDimension * 0.75f
                    ),
                    radius = size.minDimension * 0.75f,
                    center = Offset(size.width * 0.88f, size.height * 0.78f)
                )
            }
            WallpaperPreset.NEBULA_GLOW -> {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.12f * alphaBoost),
                            Color.Transparent,
                            secondary.copy(alpha = 0.14f * alphaBoost)
                        )
                    )
                )
            }
            WallpaperPreset.GRID_SLATE -> {
                val step = 36.dp.toPx()
                val lineColor = outline.copy(alpha = 0.25f)
                var x = 0f
                while (x <= size.width) {
                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y <= size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
        }
    }
}
