package com.example.nexa.feature.chats

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.UiState
import com.example.nexa.core.datastore.PreferencesRepository
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.core.design.OfflineBanner
import com.example.nexa.core.design.UnreadBadge
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.ConnectionState
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.presence.PresencePrivacyEvaluator
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.PublicUser
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatsScreen(
    viewModel: ChatsViewModel,
    currentUser: PublicUser,
    userCache: Map<String, PublicUser>,
    peerPresence: Map<String, AggregatedPresence>,
    blockedUids: Set<String>,
    contactUids: Set<String>,
    isOnline: Boolean,
    connectionState: ConnectionState,
    chatFolders: List<String>,
    preferencesRepository: PreferencesRepository,
    onEnsureUsersLoaded: (Collection<String>) -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenNewConversation: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenSavedMessages: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val state by viewModel.conversationsState.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val selectedFolder by viewModel.selectedFolder.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val typingByConv by viewModel.typingByConversation.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var actionTarget by remember { mutableStateOf<ConversationRowItem?>(null) }
    var showAddFolderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        feedback?.let {
            snackbar.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    LaunchedEffect(state) {
        val rows = (state as? UiState.Success)?.data ?: return@LaunchedEffect
        val peerIds = rows.flatMap { it.conversation.memberUids }.filter { it != currentUser.effectiveUid }
        onEnsureUsersLoaded(peerIds)
    }

    fun resolveTitle(conv: Conversation): String = when (conv.parsedType) {
        ConversationType.SAVED -> "Saved Messages"
        ConversationType.GROUP -> conv.title.ifBlank { "Untitled Group" }
        ConversationType.DIRECT -> {
            val other = conv.otherMemberUid(currentUser.effectiveUid)
            val peer = other?.let { userCache[it] }
            peer?.displayName?.ifBlank { "@${peer.username}" } ?: "Direct Chat"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(
                        onClick = onOpenProfile,
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .testTag("chats_profile_avatar_button")
                    ) {
                        NexaAvatar(
                            label = currentUser.displayName,
                            seed = currentUser.effectiveUid,
                            photoUrl = currentUser.photoUrl,
                            size = 34.dp,
                            online = currentUser.showOnline && currentUser.online && !currentUser.hideOnlineWhileUsing
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Chats",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val connLabel = PresenceFormatter.formatConnectionStatus(connectionState)
                        if (connLabel != null && isOnline) {
                            Text(
                                text = connLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSavedMessages,
                        modifier = Modifier.testTag("chats_saved_button")
                    ) {
                        Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Saved messages")
                    }
                    IconButton(
                        onClick = onOpenGlobalSearch,
                        modifier = Modifier.testTag("chats_global_search_button")
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = "Global search")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenNewConversation,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.testTag("new_conversation_fab")
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = "New conversation")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OfflineBanner(isOnline = isOnline)

            OutlinedTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Filter chats…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setQuery("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedBorderColor = LocalNexaColors.current.hairline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("chats_filter_search_input")
            )

            val allRows = (state as? UiState.Success)?.data ?: emptyList()
            val unreadTotal = allRows.count { it.pref?.archived != true && viewModel.isRowUnread(it) }
            val archivedTotal = allRows.count { it.pref?.archived == true }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatFilter.entries.forEach { chip ->
                    val label = when (chip) {
                        ChatFilter.UNREAD -> if (unreadTotal > 0) "Unread ($unreadTotal)" else "Unread"
                        ChatFilter.ARCHIVED -> if (archivedTotal > 0) "Archived ($archivedTotal)" else "Archived"
                        else -> chip.label
                    }
                    FilterChip(
                        selected = selectedFolder == null && filter == chip,
                        onClick = { viewModel.setFilter(chip) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("chats_filter_${chip.name.lowercase()}")
                    )
                }
                chatFolders.forEach { folderName ->
                    FilterChip(
                        selected = selectedFolder == folderName,
                        onClick = { viewModel.selectFolder(if (selectedFolder == folderName) null else folderName) },
                        label = { Text(folderName) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("chats_folder_$folderName")
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { showAddFolderDialog = true },
                    label = { Text("Folder") },
                    leadingIcon = {
                        Icon(Icons.Outlined.Add, contentDescription = "Add folder", modifier = Modifier.size(16.dp))
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("chats_add_folder_chip")
                )
            }

            when (val current = state) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    NexaEmptyState(
                        title = "Couldn't load chats",
                        subtitle = current.message,
                        icon = Icons.Outlined.Search,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                is UiState.Success -> {
                    val filtered = viewModel.filterRows(current.data, filter, query, selectedFolder, ::resolveTitle)
                    if (filtered.isEmpty()) {
                        if (filter == ChatFilter.ALL && selectedFolder == null && query.isBlank()) {
                            NexaEmptyState(
                                title = "No conversations yet",
                                subtitle = "Find someone by their exact @username, start a group, or jot notes in Saved Messages.",
                                imageRes = R.drawable.img_empty_chats_1797600462559,
                                actionLabel = "Start a conversation",
                                actionTag = "empty_start_chat_button",
                                onAction = onOpenNewConversation,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            NexaEmptyState(
                                title = "Nothing matches",
                                subtitle = "Try another filter, folder, or search term.",
                                icon = Icons.Outlined.Search,
                                actionLabel = "Reset filters",
                                onAction = {
                                    viewModel.setFilter(ChatFilter.ALL)
                                    viewModel.setQuery("")
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 92.dp, top = 4.dp)
                        ) {
                            items(filtered, key = { it.conversation.id }) { row ->
                                val conv = row.conversation
                                val otherUid = conv.otherMemberUid(currentUser.effectiveUid)
                                val peer = otherUid?.let { userCache[it] }
                                val isBlocked = otherUid != null && otherUid in blockedUids
                                val title = resolveTitle(conv)
                                val unread = viewModel.isRowUnread(row)
                                val unreadNum = (row.pref?.unreadCount ?: 0L).let { if (it > 0) it else if (unread) 1L else 0L }

                                val resolvedPresence = if (conv.parsedType == ConversationType.DIRECT && peer != null && !isBlocked) {
                                    PresencePrivacyEvaluator.resolveUserPresence(
                                        target = peer,
                                        aggregated = peerPresence[peer.effectiveUid],
                                        viewerUid = currentUser.effectiveUid,
                                        targetHasViewerAsContact = peer.effectiveUid in contactUids,
                                        blockedByTarget = false,
                                        blockedByViewer = isBlocked
                                    )
                                } else null

                                val allowedTyping = remember(typingByConv[conv.id], userCache, blockedUids, contactUids) {
                                    typingByConv[conv.id].orEmpty().filter { st ->
                                        PresencePrivacyEvaluator.canShowTypingFrom(
                                            senderProfile = userCache[st.uid],
                                            viewerUid = currentUser.effectiveUid,
                                            senderHasViewerAsContact = st.uid in contactUids,
                                            blockedBySender = false,
                                            blockedByViewer = st.uid in blockedUids
                                        )
                                    }
                                }
                                val liveActivityText = if (!isBlocked) {
                                    PresenceFormatter.formatTypingAndActivity(
                                        statuses = allowedTyping,
                                        isGroup = conv.parsedType == ConversationType.GROUP
                                    )
                                } else null

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onOpenConversation(conv.id) },
                                            onLongClick = { actionTarget = row }
                                        )
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .testTag("chat_row_${conv.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.size(50.dp)) {
                                        NexaAvatar(
                                            label = title,
                                            seed = conv.id,
                                            photoUrl = if (conv.parsedType == ConversationType.DIRECT) peer?.photoUrl else null,
                                            size = 50.dp,
                                            online = resolvedPresence?.showGreenDot == true,
                                            icon = when {
                                                conv.parsedType == ConversationType.SAVED -> Icons.Rounded.Bookmark
                                                conv.isChannel -> Icons.Outlined.Campaign
                                                conv.parsedType == ConversationType.GROUP -> Icons.Rounded.Groups
                                                else -> null
                                            }
                                        )
                                        if (resolvedPresence?.showGreyDot == true && !resolvedPresence.showGreenDot) {
                                            Box(
                                                modifier = Modifier
                                                    .size(13.dp)
                                                    .align(Alignment.BottomEnd)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.background)
                                                    .padding(2.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF94A3B8))
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (conv.parsedType == ConversationType.GROUP) {
                                                Icon(
                                                    if (conv.isChannel) Icons.Outlined.Campaign else Icons.Outlined.Group,
                                                    contentDescription = if (conv.isChannel) "Channel" else "Group",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                            }
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = DateFormatters.formatConversationTime(
                                                    conv.lastMessageAt ?: conv.updatedAt ?: conv.createdAt
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (unread) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val previewText = when {
                                                liveActivityText != null -> liveActivityText
                                                row.draft != null -> "Draft: ${row.draft}"
                                                row.pendingPreview != null -> row.pendingPreview
                                                isBlocked -> "Blocked user"
                                                conv.lastMessageText.isNotBlank() -> conv.lastMessageText
                                                else -> "No messages yet"
                                            }
                                            Text(
                                                text = previewText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (liveActivityText != null) FontWeight.Medium else FontWeight.Normal,
                                                color = when {
                                                    liveActivityText != null -> MaterialTheme.colorScheme.primary
                                                    row.draft != null -> MaterialTheme.colorScheme.primary
                                                    row.pendingPreview != null && row.hasFailedPending -> LocalNexaColors.current.danger
                                                    row.pendingPreview != null -> MaterialTheme.colorScheme.primary
                                                    unread -> MaterialTheme.colorScheme.onSurface
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            if (row.pref?.muted == true) {
                                                Icon(
                                                    Icons.Outlined.NotificationsOff,
                                                    contentDescription = "Muted",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            if (row.pref?.pinned == true) {
                                                Icon(
                                                    Icons.Outlined.PushPin,
                                                    contentDescription = "Pinned",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            UnreadBadge(count = unreadNum)
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 80.dp, end = 16.dp),
                                    thickness = 0.5.dp,
                                    color = LocalNexaColors.current.hairline
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    actionTarget?.let { target ->
        ModalBottomSheet(onDismissRequest = { actionTarget = null }) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = resolveTitle(target.conversation),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                val pinned = target.pref?.pinned == true
                ListItem(
                    headlineContent = { Text(if (pinned) "Unpin chat" else "Pin chat") },
                    leadingContent = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                    modifier = Modifier.combinedClickable(onClick = {
                        viewModel.togglePin(target); actionTarget = null
                    })
                )
                val archived = target.pref?.archived == true
                ListItem(
                    headlineContent = { Text(if (archived) "Unarchive" else "Archive") },
                    leadingContent = {
                        Icon(if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, contentDescription = null)
                    },
                    modifier = Modifier.combinedClickable(onClick = {
                        viewModel.toggleArchive(target); actionTarget = null
                    })
                )
                val muted = target.pref?.muted == true
                ListItem(
                    headlineContent = { Text(if (muted) "Unmute notifications" else "Mute notifications") },
                    leadingContent = {
                        Icon(if (muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff, contentDescription = null)
                    },
                    modifier = Modifier.combinedClickable(onClick = {
                        viewModel.toggleMute(target); actionTarget = null
                    })
                )
                ListItem(
                    headlineContent = { Text("Mark as read") },
                    leadingContent = { Icon(Icons.Outlined.DoneAll, contentDescription = null) },
                    modifier = Modifier.combinedClickable(onClick = {
                        viewModel.markRead(target); actionTarget = null
                    })
                )
                if (chatFolders.isNotEmpty()) {
                    Text(
                        text = "Move to folder",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = target.pref?.folder == null,
                            onClick = { viewModel.assignFolder(target, null); actionTarget = null },
                            label = { Text("None") }
                        )
                        chatFolders.forEach { folderName ->
                            FilterChip(
                                selected = target.pref?.folder == folderName,
                                onClick = { viewModel.assignFolder(target, folderName); actionTarget = null },
                                label = { Text(folderName) }
                            )
                        }
                    }
                }
                ListItem(
                    headlineContent = { Text("Clear history for me") },
                    leadingContent = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = LocalNexaColors.current.danger) },
                    modifier = Modifier.combinedClickable(onClick = {
                        viewModel.clearHistory(target); actionTarget = null
                    })
                )
            }
        }
    }

    if (showAddFolderDialog) {
        var newFolder by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFolderDialog = false },
            title = { Text("Create chat folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newFolder,
                        onValueChange = { if (it.length <= 24) newFolder = it.replace("|", "") },
                        label = { Text("Folder name (e.g. Work, Family)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("folder_name_input")
                    )
                    if (chatFolders.isNotEmpty()) {
                        Text(
                            "Tap an existing folder to remove it:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            chatFolders.forEach { existing ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val updated = chatFolders.filter { it != existing }
                                        scope.launch { preferencesRepository.setChatFolders(updated) }
                                        if (selectedFolder == existing) viewModel.selectFolder(null)
                                    },
                                    label = { Text("$existing ×") }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newFolder.trim()
                        if (clean.isNotEmpty() && clean !in chatFolders && chatFolders.size < 8) {
                            scope.launch { preferencesRepository.setChatFolders(chatFolders + clean) }
                        }
                        showAddFolderDialog = false
                    },
                    enabled = newFolder.trim().isNotEmpty()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFolderDialog = false }) { Text("Cancel") }
            }
        )
    }
}
