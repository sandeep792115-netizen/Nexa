package com.example.nexa.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.nexa.core.datastore.AccentPreset
import com.example.nexa.core.datastore.AppPreferences
import com.example.nexa.core.datastore.AppearanceMode
import com.example.nexa.core.datastore.BubbleStyle
import com.example.nexa.core.datastore.PreferencesRepository
import com.example.nexa.core.datastore.WallpaperPreset
import com.example.nexa.core.design.ChatWallpaperBackground
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.StatusPill
import com.example.nexa.core.design.accentTokensFor
import com.example.nexa.core.design.messageBubbleShape
import com.example.nexa.domain.model.PublicUser
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentUser: PublicUser,
    preferences: AppPreferences,
    preferencesRepository: PreferencesRepository,
    onOpenProfile: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenSavedHub: () -> Unit,
    onOpenAbout: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: suspend () -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val nexaColors = LocalNexaColors.current
    var deleteStep by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) })
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            Surface(
                onClick = onOpenProfile,
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .border(0.75.dp, nexaColors.hairline, RoundedCornerShape(20.dp))
                    .testTag("settings_profile_card")
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    NexaAvatar(
                        label = currentUser.displayName,
                        seed = currentUser.effectiveUid,
                        photoUrl = currentUser.photoUrl,
                        size = 58.dp,
                        online = currentUser.showOnline && currentUser.online
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(currentUser.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("@${currentUser.username}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        if (currentUser.bio.isNotBlank()) {
                            Text(currentUser.bio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }

            ListItem(
                headlineContent = { Text("Appearance") },
                supportingContent = { Text("${preferences.appearance.label} · ${preferences.accent.label}") },
                leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenAppearance).testTag("settings_appearance_row")
            )
            ListItem(
                headlineContent = { Text("Privacy") },
                supportingContent = { Text("Online status, last seen, receipts, typing") },
                leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenPrivacy).testTag("settings_privacy_row")
            )
            ListItem(
                headlineContent = { Text("Security & devices") },
                supportingContent = { Text("Encryption status, App Check, active sessions") },
                leadingContent = { Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenSecurity).testTag("settings_security_row")
            )
            ListItem(
                headlineContent = { Text("Notifications") },
                supportingContent = { Text(if (preferences.notificationsEnabled) preferences.notificationSound.label else "Muted") },
                leadingContent = { Icon(Icons.Outlined.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenNotifications).testTag("settings_notifications_row")
            )
            ListItem(
                headlineContent = { Text("Blocked users") },
                leadingContent = { Icon(Icons.Outlined.Block, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenBlocked).testTag("settings_blocked_row")
            )
            ListItem(
                headlineContent = { Text("Saved messages & local vault") },
                leadingContent = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenSavedHub).testTag("settings_saved_row")
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = nexaColors.hairline)
            ListItem(
                headlineContent = { Text("AI Assistant") },
                supportingContent = { Text("Optional Gemini helper (App Check + approval required)") },
                leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = {
                    Switch(
                        checked = preferences.aiEnabled,
                        onCheckedChange = { enabled -> scope.launch { preferencesRepository.setAiEnabled(enabled) } },
                        modifier = Modifier.testTag("settings_ai_toggle")
                    )
                }
            )
            ListItem(
                headlineContent = { Text("About Nexa") },
                supportingContent = { Text("v${BuildConfig.VERSION_NAME} · Free forever, no ads") },
                leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = onOpenAbout).testTag("settings_about_row")
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = nexaColors.hairline)
            ListItem(
                headlineContent = { Text("Sign out") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onSignOut).testTag("settings_sign_out_row")
            )
            ListItem(
                headlineContent = { Text("Delete account", color = nexaColors.danger) },
                supportingContent = { Text("Removes your profile, username claim, and personal records") },
                leadingContent = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = nexaColors.danger) },
                modifier = Modifier.clickable { deleteStep = 1 }.testTag("settings_delete_account_row")
            )
        }
    }

    if (deleteStep == 1) {
        AlertDialog(
            onDismissRequest = { deleteStep = 0 },
            title = { Text("Delete your account?") },
            text = { Text("This deletes your public profile, releases @${currentUser.username}, and removes your devices, bookmarks, and block list. Shared group messages remain in those chats unless deleted individually.") },
            confirmButton = { TextButton(onClick = { deleteStep = 2 }) { Text("Continue", color = nexaColors.danger) } },
            dismissButton = { TextButton(onClick = { deleteStep = 0 }) { Text("Cancel") } }
        )
    } else if (deleteStep == 2) {
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteStep = 0 },
            title = { Text("Confirm permanent deletion") },
            text = { Text("This action cannot be undone. Firebase may require a recent sign-in to complete account deletion.") },
            confirmButton = {
                Button(
                    enabled = !deleting,
                    colors = ButtonDefaults.buttonColors(containerColor = nexaColors.danger),
                    onClick = {
                        deleting = true
                        scope.launch {
                            val res = onDeleteAccount()
                            deleting = false
                            deleteStep = 0
                            res.onFailure { snackbar.showSnackbar(it.message ?: "Account deletion failed. Try signing in again first.") }
                        }
                    }
                ) { Text(if (deleting) "Deleting…" else "Delete permanently") }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { deleteStep = 0 }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSettingsScreen(
    preferences: AppPreferences,
    preferencesRepository: PreferencesRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val nexaColors = LocalNexaColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Appearance") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("appearance_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Live chat bubble preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(0.75.dp, nexaColors.hairline, RoundedCornerShape(20.dp))
            ) {
                ChatWallpaperBackground(preset = preferences.wallpaper)
                Column(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                ) {
                    val inShape = messageBubbleShape(preferences.bubbleStyle, outgoing = false)
                    Box(
                        modifier = Modifier
                            .clip(inShape)
                            .background(nexaColors.bubbleIncoming)
                            .border(0.5.dp, nexaColors.hairline, inShape)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Hey! How does this theme look?", style = MaterialTheme.typography.bodyMedium, color = nexaColors.bubbleIncomingText)
                    }
                    val outShape = messageBubbleShape(preferences.bubbleStyle, outgoing = true)
                    Box(
                        modifier = Modifier
                            .align(Alignment.End)
                            .clip(outShape)
                            .background(Brush.linearGradient(listOf(nexaColors.bubbleOutgoingStart, nexaColors.bubbleOutgoingEnd)))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Crisp, clean, and super readable.", style = MaterialTheme.typography.bodyMedium, color = nexaColors.bubbleOutgoingText)
                    }
                }
            }

            Text("Theme mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppearanceMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.appearance == mode,
                        onClick = { scope.launch { preferencesRepository.setAppearance(mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }

            Text("Accent color", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentPreset.entries.forEach { preset ->
                    val tokens = accentTokensFor(preset)
                    val selected = preferences.accent == preset
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(tokens.bubbleStart, tokens.bubbleEnd)))
                            .border(if (selected) 2.5.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onBackground else nexaColors.hairline, CircleShape)
                            .clickable { scope.launch { preferencesRepository.setAccent(preset) } },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) Icon(Icons.Outlined.Check, contentDescription = preset.label, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Text("Chat wallpaper", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WallpaperPreset.entries.forEach { wp ->
                    FilterChip(
                        selected = preferences.wallpaper == wp,
                        onClick = { scope.launch { preferencesRepository.setWallpaper(wp) } },
                        label = { Text(wp.label) }
                    )
                }
            }

            Text("Bubble style", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BubbleStyle.entries.forEach { style ->
                    FilterChip(
                        selected = preferences.bubbleStyle == style,
                        onClick = { scope.launch { preferencesRepository.setBubbleStyle(style) } },
                        label = { Text(style.label) }
                    )
                }
            }

            Text("Text size (${String.format(Locale.US, "%.0f%%", preferences.fontScale * 100f)})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Slider(
                value = preferences.fontScale,
                onValueChange = { value -> scope.launch { preferencesRepository.setFontScale(value) } },
                valueRange = 0.85f..1.25f,
                steps = 7
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutNexaScreen(onBack: () -> Unit) {
    val nexaColors = LocalNexaColors.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About Nexa") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("about_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_nexa_icon_1797600459458),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(24.dp))
            )
            Text("Nexa v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            StatusPill(text = "100% FREE · NO SUBSCRIPTIONS · NO ADS", tint = MaterialTheme.colorScheme.primary)

            val items = listOf(
                "Messaging & groups" to "Active (real-time sync, folders, channels, 24h status updates, quiz polls, safe HTTPS link previews)",
                "Presence & live activity" to "Active via Firestore multi-device heartbeats (server timestamps + TTL + reconnect grace). Optional RTDB (.info/connected + onDisconnect()) rules bundled in database.rules.json.",
                "Voice & video messaging" to "Active — voice notes and recorded video messages (no real-time audio/video calling in this build).",
                "End-to-end encryption" to "Active — HPKE X25519 + AES-256-GCM + Ed25519 (Google Tink). Single-device keys; not Signal Double Ratchet. Polls, stickers, system notices & metadata are unencrypted.",
                "Stickers & emojis" to "Built-in offline emoji picker and Nexa stickers active. Online GIF search requires an external GIF API key.",
                "AI Assistant & tools" to "Active & optional (Gemini via Firebase AI Logic + App Check; sent text is not E2EE)",
                "Remote media uploads" to "Stream-encrypted on-device (AES-256-GCM-HKDF) before Cloud Storage upload; enable bucket & deploy storage.rules",
                "Background push alerts" to "Requires FCM + server sender (local channels active in-app)"
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().border(0.75.dp, nexaColors.hairline, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Capability & infrastructure status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    items.forEach { (feature, status) ->
                        Column {
                            Text(feature, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
