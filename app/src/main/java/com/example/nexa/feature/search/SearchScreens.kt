package com.example.nexa.feature.search

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.domain.model.BookmarkRecord
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.PublicUser
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.ui.platform.LocalContext
import com.example.nexa.core.common.LinkUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewConversationScreen(
    container: AppContainer,
    currentUser: PublicUser,
    onCacheUser: (PublicUser) -> Unit,
    onOpenConversation: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onBack: () -> Unit
) {
    var handleInput by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchedOnce by remember { mutableStateOf(false) }
    var foundUser by remember { mutableStateOf<PublicUser?>(null) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var inviteCode by rememberSaveable { mutableStateOf("") }
    var joining by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun runLookup() {
        val check = Validators.validateUsername(handleInput)
        if (!check.valid) {
            searchError = check.error
            foundUser = null
            return
        }
        searchError = null
        searching = true
        searchedOnce = true
        scope.launch {
            val res = container.userRepository.findUserByUsername(handleInput)
            searching = false
            res.onSuccess { user ->
                foundUser = user
                if (user != null) onCacheUser(user)
            }.onFailure {
                foundUser = null
                searchError = friendlyErrorMessage(it, "Search failed.")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New conversation") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("new_chat_back")) {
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Find by exact @username",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "For privacy, Nexa looks up exact handles only — no public directory scraping or email exposure.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = handleInput,
                    onValueChange = { handleInput = it.removePrefix("@").take(24) },
                    placeholder = { Text("username") },
                    leadingIcon = { Icon(Icons.Outlined.AlternateEmail, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runLookup() }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("user_search_input")
                )
                Button(
                    onClick = ::runLookup,
                    enabled = !searching && handleInput.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("user_search_submit_button")
                ) {
                    if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Find")
                }
            }

            if (searchError != null) {
                Text(searchError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = LocalNexaColors.current.danger)
            }

            val result = foundUser
            if (result != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.75.dp, LocalNexaColors.current.hairline, RoundedCornerShape(18.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NexaAvatar(
                            label = result.displayName,
                            seed = result.effectiveUid,
                            photoUrl = result.photoUrl,
                            size = 52.dp,
                            online = result.showOnline && result.online
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(result.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("@${result.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            if (result.bio.isNotBlank()) {
                                Text(result.bio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                        if (result.effectiveUid == currentUser.effectiveUid) {
                            Text("You", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        container.messagingRepository.getOrCreateDirectConversation(result.effectiveUid)
                                            .onSuccess(onOpenConversation)
                                            .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not start chat.")) }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("start_dm_button")
                            ) {
                                Text("Message")
                            }
                        }
                    }
                }
            } else if (searchedOnce && !searching && searchError == null) {
                NexaEmptyState(
                    title = "No user found",
                    subtitle = "Check the spelling of @${handleInput.trim()} and try again.",
                    icon = Icons.Outlined.PersonSearch
                )
            }

            HorizontalDivider(color = LocalNexaColors.current.hairline)

            ListItem(
                headlineContent = { Text("New group") },
                supportingContent = { Text("Create a private group with roles and polls") },
                leadingContent = { Icon(Icons.Outlined.GroupAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier
                    .clickable(onClick = onCreateGroup)
                    .testTag("new_group_option")
            )
            ListItem(
                headlineContent = { Text("Join group with invite code") },
                supportingContent = { Text("Send a join request for admin approval") },
                leadingContent = { Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier
                    .clickable { showJoinDialog = true }
                    .testTag("join_group_code_option")
            )
            ListItem(
                headlineContent = { Text("Saved Messages") },
                supportingContent = { Text("Private self-chat for notes, voice clips, and files") },
                leadingContent = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier
                    .clickable {
                        scope.launch {
                            container.messagingRepository.getOrCreateSavedConversation()
                                .onSuccess(onOpenConversation)
                                .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not open Saved Messages.")) }
                        }
                    }
                    .testTag("open_saved_option")
            )
        }
    }

    if (showJoinDialog) {
        AlertDialog(
            onDismissRequest = { if (!joining) showJoinDialog = false },
            title = { Text("Join private group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter an invite code or nexa://join/CODE link. A group admin must approve your request before you are added.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = inviteCode,
                        onValueChange = { inviteCode = it.take(64) },
                        label = { Text("Invite code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !joining && inviteCode.isNotBlank(),
                    onClick = {
                        joining = true
                        scope.launch {
                            val res = container.messagingRepository.requestJoinByInviteCode(
                                codeRaw = inviteCode,
                                username = currentUser.username,
                                displayName = currentUser.displayName
                            )
                            joining = false
                            showJoinDialog = false
                            inviteCode = ""
                            res.onSuccess { title ->
                                snackbar.showSnackbar("Join request sent to \"$title\". Waiting for admin approval.")
                            }.onFailure {
                                snackbar.showSnackbar(friendlyErrorMessage(it, "Invalid invite code."))
                            }
                        }
                    }
                ) { Text("Request join") }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private enum class GlobalSearchScope(val label: String) {
    MESSAGES("Messages"),
    LINKS("Links"),
    MEDIA("Media"),
    CHATS("Chats"),
    GROUPS("Groups"),
    SAVED("Saved")
}

private enum class DateWindow(val label: String, val days: Int?) {
    ANY("Any time", null),
    TODAY("Today", 1),
    WEEK("7 days", 7),
    MONTH("30 days", 30)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    container: AppContainer,
    currentUserId: String,
    conversations: List<Conversation>,
    bookmarks: List<BookmarkRecord>,
    userCache: Map<String, PublicUser>,
    onOpenConversation: (String) -> Unit,
    onBack: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var scopeTab by remember { mutableStateOf(GlobalSearchScope.MESSAGES) }
    var dateWindow by remember { mutableStateOf(DateWindow.ANY) }
    var senderFilter by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var messageResults by remember { mutableStateOf<List<Pair<Conversation, Message>>>(emptyList()) }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    fun resolveTitle(conv: Conversation): String = when (conv.parsedType) {
        ConversationType.SAVED -> "Saved Messages"
        ConversationType.GROUP -> conv.title.ifBlank { "Group" }
        ConversationType.DIRECT -> {
            val peer = conv.otherMemberUid(currentUserId)?.let { userCache[it] }
            peer?.displayName ?: "Direct Chat"
        }
    }

    fun executeMessageSearch() {
        if (query.trim().isEmpty()) {
            messageResults = emptyList()
            return
        }
        searching = true
        coroutineScope.launch {
            messageResults = container.messagingRepository.searchMessagesInConversations(
                conversations = conversations,
                uid = currentUserId,
                query = query
            )
            searching = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Search") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("global_search_back")) {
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
                .padding(horizontal = 16.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search messages, chats, groups…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { executeMessageSearch() }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                if (scopeTab == GlobalSearchScope.MESSAGES || scopeTab == GlobalSearchScope.LINKS || scopeTab == GlobalSearchScope.MEDIA) {
                    Button(onClick = ::executeMessageSearch, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(52.dp)) {
                        Text("Go")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlobalSearchScope.entries.forEach { tab ->
                    FilterChip(
                        selected = scopeTab == tab,
                        onClick = { scopeTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }
            if (scopeTab == GlobalSearchScope.MESSAGES) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DateWindow.entries.forEach { w ->
                        FilterChip(
                            selected = dateWindow == w,
                            onClick = { dateWindow = w },
                            label = { Text(w.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = senderFilter,
                    onValueChange = { senderFilter = it.take(40) },
                    placeholder = { Text("Filter by sender name (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            val needle = query.trim().lowercase()
            when (scopeTab) {
                GlobalSearchScope.MESSAGES -> {
                    val cutoffSec = dateWindow.days?.let { (System.currentTimeMillis() / 1000L) - it * 86_400L }
                    val senderNeedle = senderFilter.trim().lowercase()
                    val filtered = messageResults.filter { (_, msg) ->
                        val okDate = cutoffSec == null || (msg.createdAt?.seconds ?: 0L) >= cutoffSec
                        val okSender = senderNeedle.isEmpty() || msg.senderName.lowercase().contains(senderNeedle)
                        okDate && okSender
                    }
                    when {
                        searching -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                        query.isBlank() -> NexaEmptyState(
                            title = "Search your messages",
                            subtitle = "Searches locally decrypted messages and legacy messages (up to 100 per chat across your 20 latest conversations).",
                            icon = Icons.Outlined.Search,
                            modifier = Modifier.fillMaxSize()
                        )
                        filtered.isEmpty() -> NexaEmptyState(
                            title = "No matching messages",
                            subtitle = "Tap Go to search or adjust the date and sender filters.",
                            icon = Icons.Outlined.Search,
                            modifier = Modifier.fillMaxSize()
                        )
                        else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                            items(filtered, key = { "${it.first.id}_${it.second.id}" }) { (conv, msg) ->
                                ListItem(
                                    headlineContent = { Text(resolveTitle(conv), fontWeight = FontWeight.SemiBold) },
                                    supportingContent = {
                                        Text("${msg.senderName}: ${msg.body}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    },
                                    trailingContent = {
                                        Text(DateFormatters.formatConversationTime(msg.createdAt), style = MaterialTheme.typography.labelSmall)
                                    },
                                    modifier = Modifier.clickable { onOpenConversation(conv.id) }
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
                            }
                        }
                    }
                }
                GlobalSearchScope.CHATS, GlobalSearchScope.GROUPS -> {
                    val list = conversations.filter { conv ->
                        val typeOk = scopeTab == GlobalSearchScope.CHATS || conv.parsedType == ConversationType.GROUP
                        typeOk && (needle.isEmpty() || resolveTitle(conv).lowercase().contains(needle) || conv.lastMessageText.lowercase().contains(needle))
                    }
                    if (list.isEmpty()) {
                        NexaEmptyState("No matches", "No conversations matched your query.", icon = Icons.Outlined.Search, modifier = Modifier.fillMaxSize())
                    } else {
                        LazyColumn {
                            items(list, key = { it.id }) { conv ->
                                ListItem(
                                    headlineContent = { Text(resolveTitle(conv)) },
                                    supportingContent = { Text(conv.lastMessageText.ifBlank { "No messages" }, maxLines = 1) },
                                    modifier = Modifier.clickable { onOpenConversation(conv.id) }
                                )
                            }
                        }
                    }
                }
                GlobalSearchScope.SAVED -> {
                    val list = bookmarks.filter {
                        needle.isEmpty() || it.body.lowercase().contains(needle) || it.senderName.lowercase().contains(needle)
                    }
                    if (list.isEmpty()) {
                        NexaEmptyState("No saved matches", "Bookmark any message to quickly find it here.", icon = Icons.Outlined.BookmarkBorder, modifier = Modifier.fillMaxSize())
                    } else {
                        LazyColumn {
                            items(list, key = { it.id }) { bm ->
                                ListItem(
                                    headlineContent = { Text(bm.senderName, fontWeight = FontWeight.SemiBold) },
                                    supportingContent = { Text(bm.body, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.clickable { onOpenConversation(bm.conversationId) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
