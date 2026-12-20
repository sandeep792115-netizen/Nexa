package com.example.nexa.feature.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.data.updates.StatusRepository
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.StatusUpdate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(
    container: AppContainer,
    currentUser: PublicUser,
    statuses: List<StatusUpdate>,
    conversations: List<Conversation>,
    contactUids: Set<String>,
    onOpenConversation: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val uid = currentUser.effectiveUid
    var showCreateStatus by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val channels = remember(conversations) {
        conversations.filter { it.isChannel }
    }
    val audienceUids = remember(conversations, contactUids, uid) {
        buildSet {
            addAll(contactUids)
            conversations.forEach { conv -> addAll(conv.memberUids) }
            remove(uid)
        }
    }
    val myStatuses = remember(statuses, uid) { statuses.filter { it.ownerUid == uid } }
    val otherStatuses = remember(statuses, uid) { statuses.filter { it.ownerUid != uid } }

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = { Text("Updates", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(
                        onClick = { showCreateChannel = true },
                        modifier = Modifier.testTag("create_channel_button")
                    ) {
                        Icon(Icons.Outlined.Campaign, contentDescription = "Create channel")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateStatus = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Status") },
                modifier = Modifier.testTag("new_status_fab")
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!feedback.isNullOrBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = feedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            item {
                Text(
                    text = "24-HOUR STATUS",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            if (myStatuses.isEmpty() && otherStatuses.isEmpty()) {
                item {
                    NexaEmptyState(
                        title = "Share a moment",
                        subtitle = "Post a 24-hour text status visible only to your contacts and active chats.",
                        icon = Icons.Outlined.AutoAwesomeMotion,
                        actionLabel = "Post status",
                        onAction = { showCreateStatus = true }
                    )
                }
            } else {
                if (myStatuses.isNotEmpty()) {
                    item {
                        Text(
                            "My updates",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    items(myStatuses, key = { "mine_${it.id}" }) { status ->
                        StatusCard(
                            status = status,
                            isMine = true,
                            onDelete = {
                                scope.launch {
                                    container.statusRepository.deleteStatus(status.id)
                                        .onSuccess { feedback = "Status deleted." }
                                        .onFailure { feedback = it.message ?: "Couldn't delete status." }
                                }
                            }
                        )
                    }
                }
                if (otherStatuses.isNotEmpty()) {
                    item {
                        Text(
                            "Recent updates",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                    items(otherStatuses, key = { "other_${it.id}" }) { status ->
                        StatusCard(status = status, isMine = false, onDelete = {})
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "CHANNELS",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            if (channels.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Campaign,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "No channels yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Create a topic channel to post updates for your team or group.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { showCreateChannel = true }) {
                                Text("New")
                            }
                        }
                    }
                }
            } else {
                items(channels, key = { "ch_${it.id}" }) { ch ->
                    Card(
                        onClick = { onOpenConversation(ch.id) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (ch.isPublic) Icons.Outlined.Public else Icons.Outlined.Campaign,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    ch.title.ifBlank { "Channel" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    ch.topic.orEmpty().ifBlank { ch.description.ifBlank { "${ch.memberUids.size} members" } },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showCreateStatus) {
        CreateStatusDialog(
            audienceCount = audienceUids.size,
            onDismiss = { showCreateStatus = false },
            onSubmit = { text, accentHex ->
                showCreateStatus = false
                scope.launch {
                    container.statusRepository.postStatus(
                        ownerName = currentUser.displayName,
                        ownerUsername = currentUser.username,
                        text = text,
                        accentHex = accentHex,
                        audienceUids = audienceUids
                    ).onSuccess {
                        feedback = "Status posted for 24 hours."
                    }.onFailure {
                        feedback = it.message ?: "Could not post status."
                    }
                }
            }
        )
    }

    if (showCreateChannel) {
        CreateChannelDialog(
            onDismiss = { showCreateChannel = false },
            onSubmit = { title, topic ->
                showCreateChannel = false
                scope.launch {
                    container.messagingRepository.createGroupConversation(
                        title = title,
                        description = topic,
                        initialMemberUids = emptyList(),
                        creatorName = currentUser.displayName
                    ).onSuccess { convId ->
                        runCatching {
                            container.firestore.collection("conversations").document(convId)
                                .update(
                                    mapOf(
                                        "isChannel" to true,
                                        "topic" to topic.trim().take(120)
                                    )
                                )
                        }
                        onOpenConversation(convId)
                    }.onFailure {
                        feedback = it.message ?: "Could not create channel."
                    }
                }
            }
        )
    }
}

@Composable
private fun StatusCard(
    status: StatusUpdate,
    isMine: Boolean,
    onDelete: () -> Unit
) {
    val bgColor = remember(status.accentHex) {
        runCatching { Color(status.accentHex.toColorInt()) }.getOrElse { Color(0xFF4F46E5) }
    }
    val remainingHours = remember(status.expiresAtMs) {
        val diffMs = (status.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val hours = diffMs / 3_600_000L
        val mins = (diffMs % 3_600_000L) / 60_000L
        if (hours > 0L) "Expires in ${hours}h" else "Expires in ${mins.coerceAtLeast(1L)}m"
    }

    Surface(
        color = bgColor,
        contentColor = Color.White,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isMine) "You" else status.ownerName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "@${status.ownerUsername} · $remainingHours",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.82f)
                    )
                }
                if (isMine) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete status",
                            tint = Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                status.text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun CreateStatusDialog(
    audienceCount: Int,
    onDismiss: () -> Unit,
    onSubmit: (text: String, accentHex: String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var selectedHex by remember { mutableStateOf(StatusRepository.ACCENT_PALETTE.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Post 24-hour status") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 280) text = it },
                    label = { Text("What's on your mind?") },
                    supportingText = { Text("${text.length}/280 · Visible to $audienceCount contacts/peers") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("status_input")
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(StatusRepository.ACCENT_PALETTE) { hex ->
                        val color = remember(hex) { Color(hex.toColorInt()) }
                        val selected = selectedHex == hex
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedHex = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(text, selectedHex) },
                enabled = text.trim().isNotEmpty(),
                modifier = Modifier.testTag("post_status_confirm")
            ) {
                Text("Post")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CreateChannelDialog(
    onDismiss: () -> Unit,
    onSubmit: (title: String, topic: String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New channel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 60) title = it },
                    label = { Text("Channel name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { if (it.length <= 120) topic = it },
                    label = { Text("Topic / description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(title, topic) },
                enabled = title.trim().length >= 2
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
