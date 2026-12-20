package com.example.nexa.feature.profile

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.data.users.UserRepository
import com.example.nexa.domain.model.PublicUser
import kotlinx.coroutines.launch

@Composable
fun ProfileSetupScreen(
    uid: String,
    initialDisplayName: String?,
    initialEmail: String?,
    initialPhotoUrl: String?,
    userRepository: UserRepository,
    onProfileCreated: () -> Unit
) {
    val suggestedHandle = remember(initialDisplayName, uid) {
        val raw = initialDisplayName?.takeIf { it.isNotBlank() } ?: "nexa_${uid.take(6)}"
        val cleaned = raw.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').take(20)
        if (cleaned.length >= 3) cleaned else "nexa_${uid.take(6).lowercase()}"
    }
    var displayName by rememberSaveable { mutableStateOf(initialDisplayName.orEmpty().take(60)) }
    var username by rememberSaveable { mutableStateOf(suggestedHandle) }
    var bio by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val usernameCheck = Validators.validateUsername(username)
    val nameCheck = Validators.validateDisplayName(displayName)
    val bioCheck = Validators.validateBio(bio)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .widthIn(max = 500.dp)
                .align(Alignment.Center)
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Create your profile",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Pick a unique handle so friends can find you without seeing your email address.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                NexaAvatar(
                    label = displayName.ifBlank { username.ifBlank { "N" } },
                    seed = uid,
                    photoUrl = initialPhotoUrl,
                    size = 84.dp
                )
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { if (it.length <= 60) displayName = it },
                label = { Text("Display name") },
                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                singleLine = true,
                isError = displayName.isNotEmpty() && !nameCheck.valid,
                supportingText = { Text(if (displayName.isNotEmpty() && !nameCheck.valid) nameCheck.error.orEmpty() else "${displayName.length}/60") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_display_name_input")
            )

            OutlinedTextField(
                value = username,
                onValueChange = { raw ->
                    val stripped = raw.removePrefix("@")
                    if (stripped.length <= 24) username = stripped
                },
                label = { Text("Username") },
                leadingIcon = { Icon(Icons.Outlined.AlternateEmail, contentDescription = null) },
                trailingIcon = {
                    if (usernameCheck.valid) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = "Valid username format",
                            tint = LocalNexaColors.current.online
                        )
                    }
                },
                singleLine = true,
                isError = username.isNotEmpty() && !usernameCheck.valid,
                supportingText = {
                    Text(
                        if (!usernameCheck.valid && username.isNotEmpty()) usernameCheck.error.orEmpty()
                        else "3–24 chars: letters, numbers, underscores (case-insensitive)."
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_username_input")
            )

            OutlinedTextField(
                value = bio,
                onValueChange = { if (it.length <= 240) bio = it },
                label = { Text("Bio (optional)") },
                minLines = 2,
                maxLines = 4,
                isError = !bioCheck.valid,
                supportingText = { Text("${bio.length}/240") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_bio_input")
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.75.dp, LocalNexaColors.current.hairline, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Private email stored only in your owner-restricted profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (errorText != null) {
                Text(
                    text = errorText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalNexaColors.current.danger
                )
            }

            Button(
                onClick = {
                    errorText = null
                    saving = true
                    scope.launch {
                        val res = userRepository.createInitialProfile(
                            username = username,
                            displayName = displayName,
                            bio = bio,
                            photoUrl = initialPhotoUrl,
                            email = initialEmail
                        )
                        saving = false
                        res.onSuccess { onProfileCreated() }
                            .onFailure { errorText = friendlyErrorMessage(it, "Could not save profile.") }
                    }
                },
                enabled = !saving && usernameCheck.valid && nameCheck.valid && bioCheck.valid,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("profile_create_submit_button")
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Continue to Nexa")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsScreen(
    currentUser: PublicUser,
    privateEmail: String?,
    userRepository: UserRepository,
    onBack: () -> Unit
) {
    var displayName by rememberSaveable(currentUser.displayName) { mutableStateOf(currentUser.displayName) }
    var username by rememberSaveable(currentUser.username) { mutableStateOf(currentUser.username) }
    var bio by rememberSaveable(currentUser.bio) { mutableStateOf(currentUser.bio) }
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val usernameCheck = Validators.validateUsername(username)
    val nameCheck = Validators.validateDisplayName(displayName)
    val bioCheck = Validators.validateBio(bio)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("profile_settings_back")) {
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
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                NexaAvatar(
                    label = displayName.ifBlank { currentUser.username },
                    seed = currentUser.effectiveUid,
                    photoUrl = currentUser.photoUrl,
                    size = 90.dp,
                    online = currentUser.showOnline && currentUser.online
                )
            }
            if (!privateEmail.isNullOrBlank()) {
                Text(
                    text = "Private account email: $privateEmail",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
            OutlinedTextField(
                value = displayName,
                onValueChange = { if (it.length <= 60) displayName = it },
                label = { Text("Display name") },
                singleLine = true,
                isError = !nameCheck.valid,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = username,
                onValueChange = { if (it.removePrefix("@").length <= 24) username = it.removePrefix("@") },
                label = { Text("Username") },
                prefix = { Text("@") },
                singleLine = true,
                isError = !usernameCheck.valid,
                supportingText = { Text(usernameCheck.error ?: "Unique, case-insensitive") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { if (it.length <= 240) bio = it },
                label = { Text("Bio") },
                minLines = 3,
                maxLines = 5,
                supportingText = { Text("${bio.length}/240") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Avatar photo uses your verified Google profile photo or monogram. Custom uploaded avatars require enabling Firebase Cloud Storage in the Firebase Console.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    saving = true
                    scope.launch {
                        val res = userRepository.updateProfile(
                            currentUsernameLower = currentUser.usernameLower,
                            newUsername = username,
                            displayName = displayName,
                            bio = bio
                        )
                        saving = false
                        res.onSuccess { snackbar.showSnackbar("Profile updated.") }
                            .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Update failed.")) }
                    }
                },
                enabled = !saving && nameCheck.valid && usernameCheck.valid && bioCheck.valid,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("profile_save_button")
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text("Save changes")
            }
        }
    }
}
