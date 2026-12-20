package com.example.nexa.feature.communities

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.friendlyErrorMessage
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.domain.model.Community
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.PublicUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CommunitiesViewModel(
    private val container: AppContainer,
    val currentUserId: String
) : ViewModel() {
    val communitiesState: StateFlow<UiState<List<Community>>> =
        container.communityRepository.observeCommunities(currentUserId)
            .map<List<Community>, UiState<List<Community>>> { UiState.Success(it) }
            .catch { err ->
                val root = unwrapFirestoreErrorOrRethrow(err)
                emit(UiState.Error(friendlyErrorMessage(root, "Could not load communities.")))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    fun clearFeedback() { _feedback.value = null }

    fun createCommunity(title: String, description: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            container.communityRepository.createCommunity(title, description)
                .onSuccess(onCreated)
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not create community.") }
        }
    }

    fun postAnnouncement(communityId: String, announcement: String) {
        viewModelScope.launch {
            container.communityRepository.postAnnouncement(communityId, announcement)
                .onSuccess { _feedback.value = "Announcement updated." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not post announcement.") }
        }
    }

    fun linkGroup(community: Community, group: Conversation) {
        viewModelScope.launch {
            container.communityRepository.linkGroup(community, group.id, group.memberUids)
                .onSuccess { _feedback.value = "Linked \"${group.title}\"." }
                .onFailure { _feedback.value = friendlyErrorMessage(it, "Could not link group.") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunitiesScreen(
    viewModel: CommunitiesViewModel,
    groups: List<Conversation>,
    onOpenCommunity: (String) -> Unit,
    onOpenConversation: (String) -> Unit,
    onCreateGroup: (String?) -> Unit
) {
    val state by viewModel.communitiesState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        feedback?.let { snackbar.showSnackbar(it); viewModel.clearFeedback() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Communities", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { onCreateGroup(null) }, modifier = Modifier.testTag("communities_new_group_button")) {
                        Icon(Icons.Outlined.GroupAdd, contentDescription = "Create group")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.testTag("create_community_fab")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "New community")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        when (val current = state) {
            is UiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            is UiState.Error -> NexaEmptyState(
                title = "Couldn't load communities",
                subtitle = current.message,
                icon = Icons.Outlined.Hub,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            is UiState.Success -> {
                val communities = current.data
                val onlyGroups = groups.filter { it.parsedType == ConversationType.GROUP }
                if (communities.isEmpty() && onlyGroups.isEmpty()) {
                    NexaEmptyState(
                        title = "Organize your circles",
                        subtitle = "Bring related groups together under one community with shared announcements and invite codes.",
                        icon = Icons.Outlined.Hub,
                        actionLabel = "Create community",
                        actionTag = "empty_create_community_button",
                        onAction = { showCreateDialog = true },
                        modifier = Modifier.fillMaxSize().padding(padding)
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize().padding(padding)
                    ) {
                        if (communities.isNotEmpty()) {
                            item { Text("Your communities", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                            items(communities, key = { it.id }) { com ->
                                Surface(
                                    onClick = { onOpenCommunity(com.id) },
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(0.75.dp, LocalNexaColors.current.hairline, RoundedCornerShape(18.dp))
                                ) {
                                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        NexaAvatar(label = com.title, seed = com.id, size = 48.dp, icon = Icons.Outlined.Hub)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(com.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                text = com.description.ifBlank { "${com.groupIds.size} linked groups · ${com.memberUids.size} members" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (onlyGroups.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(6.dp))
                                Text("Your groups", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            items(onlyGroups, key = { it.id }) { grp ->
                                ListItem(
                                    leadingContent = { NexaAvatar(label = grp.title, seed = grp.id, size = 44.dp, icon = Icons.Rounded.Groups) },
                                    headlineContent = { Text(grp.title.ifBlank { "Group" }, fontWeight = FontWeight.Medium) },
                                    supportingContent = { Text("${grp.memberUids.size} members", style = MaterialTheme.typography.bodySmall) },
                                    modifier = Modifier.clickable { onOpenConversation(grp.id) }
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by rememberSaveable { mutableStateOf("") }
        var desc by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New community") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it.take(100) }, label = { Text("Community name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it.take(500) }, label = { Text("Description") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = Validators.validateGroupTitle(title).valid,
                    onClick = {
                        viewModel.createCommunity(title, desc) { id ->
                            showCreateDialog = false
                            onOpenCommunity(id)
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityDetailScreen(
    community: Community?,
    currentUserId: String,
    allGroups: List<Conversation>,
    viewModel: CommunitiesViewModel,
    onOpenConversation: (String) -> Unit,
    onCreateGroupInCommunity: (String) -> Unit,
    onBack: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    var showLinkDialog by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        feedback?.let { snackbar.showSnackbar(it); viewModel.clearFeedback() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(community?.title ?: "Community", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("community_detail_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (community == null) {
            NexaEmptyState("Community unavailable", "You may no longer have access to this community.", icon = Icons.Outlined.Hub, modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }
        val isAdmin = currentUserId in community.adminUids
        var announcement by rememberSaveable(community.announcement) { mutableStateOf(community.announcement.orEmpty()) }
        val linkedGroups = allGroups.filter { it.parsedType == ConversationType.GROUP && (it.id in community.groupIds || it.communityId == community.id) }
        val unlinkedGroups = allGroups.filter { it.parsedType == ConversationType.GROUP && it.id !in community.groupIds }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (community.description.isNotBlank()) {
                Text(community.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!community.inviteCode.isNullOrBlank()) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(community.inviteCode))
                        Toast.makeText(context, "Community code copied", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Code: ${community.inviteCode}")
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().border(0.75.dp, LocalNexaColors.current.hairline, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Announcement", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    if (isAdmin) {
                        OutlinedTextField(
                            value = announcement,
                            onValueChange = { announcement = it.take(500) },
                            placeholder = { Text("Share an update with members…") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = { viewModel.postAnnouncement(community.id, announcement) }) {
                            Text("Post update")
                        }
                    } else {
                        Text(community.announcement?.ifBlank { "No announcements yet." } ?: "No announcements yet.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Linked groups (${linkedGroups.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (isAdmin) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { showLinkDialog = true }) { Text("Link") }
                        TextButton(onClick = { onCreateGroupInCommunity(community.id) }) { Text("New") }
                    }
                }
            }

            if (linkedGroups.isEmpty()) {
                Text("No groups linked yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                linkedGroups.forEach { grp ->
                    ListItem(
                        leadingContent = { NexaAvatar(label = grp.title, seed = grp.id, size = 40.dp, icon = Icons.Outlined.Groups) },
                        headlineContent = { Text(grp.title.ifBlank { "Group" }) },
                        supportingContent = { Text("${grp.memberUids.size} members") },
                        modifier = Modifier.clickable { onOpenConversation(grp.id) }
                    )
                }
            }
        }

        if (showLinkDialog) {
            AlertDialog(
                onDismissRequest = { showLinkDialog = false },
                title = { Text("Link existing group") },
                text = {
                    if (unlinkedGroups.isEmpty()) {
                        Text("All your groups are already linked, or you haven't created a group yet.")
                    } else {
                        Column {
                            unlinkedGroups.forEach { grp ->
                                ListItem(
                                    headlineContent = { Text(grp.title) },
                                    modifier = Modifier.clickable {
                                        viewModel.linkGroup(community, grp)
                                        showLinkDialog = false
                                    }
                                )
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { showLinkDialog = false }) { Text("Close") } }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupScreen(
    container: AppContainer,
    currentUser: PublicUser,
    communityId: String?,
    onCacheUser: (PublicUser) -> Unit,
    onGroupCreated: (String) -> Unit,
    onBack: () -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var memberInput by rememberSaveable { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    val selectedMembers = remember { mutableStateListOf<PublicUser>() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val titleCheck = Validators.validateGroupTitle(title)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create group") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("create_group_back")) {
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
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(100) },
                label = { Text("Group name") },
                singleLine = true,
                isError = title.isNotEmpty() && !titleCheck.valid,
                supportingText = { Text(if (title.isNotEmpty() && !titleCheck.valid) titleCheck.error.orEmpty() else "${title.length}/100") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("create_group_name_input")
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it.take(400) },
                label = { Text("Description (optional)") },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = memberInput,
                    onValueChange = { memberInput = it.removePrefix("@").take(24) },
                    label = { Text("Add member @username") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        lookupError = null
                        scope.launch {
                            val res = container.userRepository.findUserByUsername(memberInput)
                            val user = res.getOrNull()
                            when {
                                res.isFailure -> lookupError = friendlyErrorMessage(res.exceptionOrNull()!!, "Lookup failed.")
                                user == null -> lookupError = "No user found for @${Validators.normalizeUsername(memberInput)}."
                                user.effectiveUid == currentUser.effectiveUid -> lookupError = "You are added automatically as admin."
                                selectedMembers.any { it.effectiveUid == user.effectiveUid } -> lookupError = "Already added."
                                else -> {
                                    onCacheUser(user)
                                    selectedMembers.add(user)
                                    memberInput = ""
                                }
                            }
                        }
                    },
                    enabled = memberInput.isNotBlank(),
                    modifier = Modifier.height(54.dp)
                ) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = "Add member")
                }
            }
            if (lookupError != null) {
                Text(lookupError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = LocalNexaColors.current.danger)
            }
            if (selectedMembers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    selectedMembers.forEach { member ->
                        InputChip(
                            selected = true,
                            onClick = { selectedMembers.remove(member) },
                            label = { Text("${member.displayName} (@${member.username})") },
                            trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    creating = true
                    scope.launch {
                        val res = container.messagingRepository.createGroupConversation(
                            title = title,
                            description = description,
                            initialMemberUids = selectedMembers.map { it.effectiveUid },
                            creatorName = currentUser.displayName,
                            communityId = communityId
                        )
                        creating = false
                        res.onSuccess(onGroupCreated)
                            .onFailure { snackbar.showSnackbar(friendlyErrorMessage(it, "Could not create group.")) }
                    }
                },
                enabled = !creating && titleCheck.valid,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("create_group_submit_button")
            ) {
                if (creating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text("Create group")
            }
        }
    }
}
