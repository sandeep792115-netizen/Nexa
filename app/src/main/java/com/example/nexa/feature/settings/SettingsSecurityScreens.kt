package com.example.nexa.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.crypto.E2eeManager
import com.example.nexa.core.datastore.AppPreferences
import com.example.nexa.core.datastore.NotificationSound
import com.example.nexa.core.datastore.PreferencesRepository
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.core.design.StatusPill
import com.example.nexa.core.notifications.NexaNotificationHelper
import com.example.nexa.core.security.AppCheckState
import com.example.nexa.core.security.AppCheckStatus
import com.example.nexa.data.users.UserRepository
import com.example.nexa.domain.model.BlockRecord
import com.example.nexa.domain.model.PrivateUser
import com.example.nexa.domain.model.PublicUser
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsScreen(
    publicUser: PublicUser,
    privateUser: PrivateUser?,
    userRepository: UserRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var onlineVis by remember(publicUser.onlineVisibility, publicUser.showOnline) {
        mutableStateOf(
            publicUser.onlineVisibility.ifBlank { if (publicUser.showOnline) "everyone" else "nobody" }
        )
    }
    var lastSeenVis by remember(publicUser.lastSeenVisibility, publicUser.showLastSeen) {
        mutableStateOf(
            publicUser.lastSeenVisibility.ifBlank { if (publicUser.showLastSeen) "everyone" else "nobody" }
        )
    }
    var typingVis by remember(publicUser.typingVisibility, privateUser?.typingIndicators) {
        mutableStateOf(
            publicUser.typingVisibility.ifBlank { if (privateUser?.typingIndicators != false) "everyone" else "nobody" }
        )
    }
    var hideOnlineWhileUsing by remember(publicUser.hideOnlineWhileUsing) {
        mutableStateOf(publicUser.hideOnlineWhileUsing)
    }
    var allowUnknown by remember(publicUser.allowUnknownMessages) { mutableStateOf(publicUser.allowUnknownMessages) }
    var readReceipts by remember(privateUser?.readReceipts) { mutableStateOf(privateUser?.readReceipts != false) }
    var photoVis by remember(privateUser?.profilePhotoVisibility) {
        mutableStateOf(privateUser?.profilePhotoVisibility ?: "everyone")
    }
    var bioVis by remember(privateUser?.bioVisibility) {
        mutableStateOf(privateUser?.bioVisibility ?: "everyone")
    }
    var saving by remember { mutableStateOf(false) }

    fun persist() {
        saving = true
        scope.launch {
            val res = userRepository.updatePrivacySettings(
                showOnline = onlineVis != "nobody" && !hideOnlineWhileUsing,
                showLastSeen = lastSeenVis != "nobody",
                allowUnknownMessages = allowUnknown,
                readReceipts = readReceipts,
                typingIndicators = typingVis != "nobody",
                photoVisibility = photoVis,
                bioVisibility = bioVis,
                aiEnabled = privateUser?.aiEnabled != false,
                onlineVisibility = onlineVis,
                lastSeenVisibility = lastSeenVis,
                typingVisibility = typingVis,
                hideOnlineWhileUsing = hideOnlineWhileUsing
            )
            saving = false
            res.onSuccess { snackbar.showSnackbar("Privacy preferences saved.") }
                .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not update privacy.")) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("privacy_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            ThreeWayVisibilityPicker("Who can see my online status", onlineVis) { onlineVis = it }
            ThreeWayVisibilityPicker("Who can see my last seen", lastSeenVis) { lastSeenVis = it }
            ThreeWayVisibilityPicker("Who can see my typing status", typingVis) { typingVis = it }
            PrivacyToggleRow(
                "Hide online status while using Nexa",
                "Broadcast offline presence across your active devices even while chatting",
                hideOnlineWhileUsing
            ) { hideOnlineWhileUsing = it }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = LocalNexaColors.current.hairline)
            PrivacyToggleRow(
                "Read receipts",
                "Everyone / Nobody. Delivery checkmarks stay accurate even when turned off. Group-chat receipts may still show per-member status.",
                readReceipts
            ) { readReceipts = it }
            PrivacyToggleRow(
                "Allow direct messages from new users",
                "Anyone who knows your exact @username",
                allowUnknown
            ) { allowUnknown = it }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = LocalNexaColors.current.hairline)
            ThreeWayVisibilityPicker("Profile photo visibility", photoVis) { photoVis = it }
            ThreeWayVisibilityPicker("Bio visibility", bioVis) { bioVis = it }

            Text(
                text = "Blocked users are always excluded from seeing your online status, last seen, typing activity, and 24-hour status updates.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            Button(
                onClick = ::persist,
                enabled = !saving,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).height(52.dp).testTag("privacy_save_button")
            ) {
                Text(if (saving) "Saving…" else "Save privacy settings")
            }
        }
    }
}

@Composable
private fun PrivacyToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) }
    )
}

@Composable
private fun ThreeWayVisibilityPicker(label: String, selected: String, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "everyone" to "Everyone",
                "contacts" to "My Contacts",
                "nobody" to "Nobody"
            ).forEach { (key, title) ->
                FilterChip(
                    selected = selected == key,
                    onClick = { onSelect(key) },
                    label = { Text(title) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityAndDevicesScreen(
    currentUserId: String,
    currentDeviceId: String,
    appLockEnabled: Boolean,
    preferencesRepository: PreferencesRepository,
    userRepository: UserRepository,
    e2eeManager: E2eeManager,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val nexaColors = LocalNexaColors.current
    val devices by remember(currentUserId) {
        userRepository.observeDevices(currentUserId)
            .catch { unwrapFirestoreErrorOrRethrow(it); emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val identity by remember(currentUserId) {
        e2eeManager.observeIdentity(currentUserId)
    }.collectAsStateWithLifecycle(initialValue = null)
    var showRotateConfirm by remember { mutableStateOf(false) }
    var keyBusy by remember { mutableStateOf(false) }

    val appCheckTint = when (AppCheckState.status) {
        AppCheckStatus.RECAPTCHA_ACTIVE -> nexaColors.online
        AppCheckStatus.DEBUG_ACTIVE -> MaterialTheme.colorScheme.primary
        AppCheckStatus.NOT_CONFIGURED, AppCheckStatus.FAILED -> nexaColors.danger
        AppCheckStatus.UNINITIALIZED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Security & devices") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("security_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ListItem(
                    headlineContent = { Text("App lock") },
                    supportingContent = { Text("Require device PIN, pattern, or biometrics when returning to NEXA") },
                    leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = {
                        Switch(
                            checked = appLockEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { preferencesRepository.setAppLockEnabled(enabled) }
                            },
                            modifier = Modifier.testTag("security_app_lock_toggle")
                        )
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = nexaColors.hairline)
            }
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).border(0.75.dp, nexaColors.hairline, RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Transport & encryption", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(stringResource(R.string.e2ee_honest_notice), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = appCheckTint)
                            Text(
                                text = "App Check: ${AppCheckState.statusLabel()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = appCheckTint
                            )
                        }
                    }
                }
            }
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).border(0.75.dp, nexaColors.hairline, RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("This device's identity key", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        val id = identity
                        if (id == null) {
                            Text(
                                "No local encryption key generated yet. Tap below to initialize and publish your public key bundle.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    keyBusy = true
                                    scope.launch {
                                        val res = e2eeManager.ensureIdentityReady(currentUserId, forcePublish = true)
                                        keyBusy = false
                                        res.onSuccess { snackbar.showSnackbar("Encryption key published (v${it.keyVersion}).") }
                                            .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not publish key.")) }
                                    }
                                },
                                enabled = !keyBusy,
                                modifier = Modifier.testTag("e2ee_init_key_button")
                            ) {
                                Text(if (keyBusy) "Publishing…" else "Initialize & publish key")
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(text = "Key v${id.keyVersion}", tint = MaterialTheme.colorScheme.primary)
                                StatusPill(
                                    text = if (id.publishedToServer) "Published" else "Pending publish",
                                    tint = if (id.publishedToServer) nexaColors.online else nexaColors.danger
                                )
                            }
                            Text("Public key fingerprint (SHA-256):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SelectionContainer {
                                Text(
                                    text = id.fingerprint.chunked(8).chunked(4).joinToString("\n") { it.joinToString(" ") },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = stringResource(R.string.e2ee_protocol_details),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!id.publishedToServer) {
                                    Button(
                                        onClick = {
                                            keyBusy = true
                                            scope.launch {
                                                val res = e2eeManager.ensureIdentityReady(currentUserId, forcePublish = true)
                                                keyBusy = false
                                                res.onSuccess { snackbar.showSnackbar("Public key published.") }
                                                    .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not publish key.")) }
                                            }
                                        },
                                        enabled = !keyBusy,
                                        modifier = Modifier.testTag("e2ee_republish_key_button")
                                    ) {
                                        Text("Republish key")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showRotateConfirm = true },
                                    enabled = !keyBusy,
                                    modifier = Modifier.testTag("e2ee_rotate_key_button")
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (keyBusy) "Rotating…" else "Rotate identity keys")
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "Registered devices (${devices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
            }
            items(devices, key = { it.id }) { dev ->
                val isCurrent = dev.id == currentDeviceId
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(dev.deviceName)
                            if (isCurrent) StatusPill(text = "This device", tint = nexaColors.online)
                        }
                    },
                    supportingContent = {
                        Text("Android · v${dev.appVersion} · Active ${DateFormatters.formatConversationTime(dev.lastActiveAt)}")
                    },
                    trailingContent = {
                        if (!isCurrent) {
                            IconButton(onClick = {
                                scope.launch {
                                    userRepository.removeDevice(dev.id)
                                        .onSuccess { snackbar.showSnackbar("Device removed.") }
                                        .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not remove device.")) }
                                }
                            }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove device", tint = nexaColors.danger)
                            }
                        }
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = nexaColors.hairline)
            }
        }
    }

    if (showRotateConfirm) {
        AlertDialog(
            onDismissRequest = { showRotateConfirm = false },
            title = { Text("Rotate identity keys?") },
            text = {
                Text(
                    "Rotating generates a new HPKE + Ed25519 keypair and publishes it. Contacts will see a security-key-changed warning and must re-verify your safety number before sending. Older messages not already cached on this device cannot be decrypted with the new key."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRotateConfirm = false
                        keyBusy = true
                        scope.launch {
                            val res = e2eeManager.rotateIdentity(currentUserId)
                            keyBusy = false
                            res.onSuccess { snackbar.showSnackbar("Identity keys rotated to v${it.keyVersion}.") }
                                .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not rotate keys.")) }
                        }
                    },
                    modifier = Modifier.testTag("e2ee_rotate_confirm_button")
                ) {
                    Text("Rotate", color = nexaColors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRotateConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    preferences: AppPreferences,
    preferencesRepository: PreferencesRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasPermission by remember { mutableStateOf(NexaNotificationHelper.hasPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("notifications_back")) {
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
                .padding(bottom = 24.dp)
        ) {
            if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Notification permission required", fontWeight = FontWeight.SemiBold)
                        Text("Allow Nexa to display Android message alerts.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow notifications")
                        }
                    }
                }
            }
            ListItem(
                headlineContent = { Text("Enable alerts") },
                supportingContent = { Text("Display local notifications while Nexa is active") },
                trailingContent = {
                    Switch(
                        checked = preferences.notificationsEnabled,
                        onCheckedChange = { scope.launch { preferencesRepository.setNotificationsEnabled(it) } }
                    )
                }
            )
            ListItem(
                headlineContent = { Text("Show message previews") },
                supportingContent = { Text("Hide sender text on lock screens when turned off") },
                trailingContent = {
                    Switch(
                        checked = preferences.showMessagePreviews,
                        onCheckedChange = { scope.launch { preferencesRepository.setShowMessagePreviews(it) } }
                    )
                }
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = LocalNexaColors.current.hairline)
            Text("Notification sound", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            NotificationSound.entries.forEach { sound ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { scope.launch { preferencesRepository.setNotificationSound(sound) } }.padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = preferences.notificationSound == sound,
                        onClick = { scope.launch { preferencesRepository.setNotificationSound(sound) } }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(sound.label)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = LocalNexaColors.current.hairline)
            Text(
                text = "Registered channels: Direct Messages, Group Messages, Mentions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            Text(
                text = stringResource(R.string.fcm_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedUsersScreen(
    blocks: List<BlockRecord>,
    userRepository: UserRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked users") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("blocked_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (blocks.isEmpty()) {
            NexaEmptyState(
                title = "No blocked users",
                subtitle = "You can block someone anytime from the menu inside a direct chat.",
                icon = Icons.Outlined.Block,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(blocks, key = { it.id }) { block ->
                    ListItem(
                        headlineContent = { Text("@${block.blockedUsername}") },
                        supportingContent = { Text("Blocked ${DateFormatters.formatConversationTime(block.createdAt)}") },
                        trailingContent = {
                            TextButton(onClick = {
                                scope.launch {
                                    userRepository.unblockUser(block.blockedUid)
                                        .onSuccess { snackbar.showSnackbar("Unblocked @${block.blockedUsername}.") }
                                        .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not unblock.")) }
                                }
                            }) { Text("Unblock") }
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
                }
            }
        }
    }
}
