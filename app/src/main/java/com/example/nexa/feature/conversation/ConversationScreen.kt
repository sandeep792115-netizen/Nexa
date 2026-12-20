package com.example.nexa.feature.conversation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import coil.compose.AsyncImage
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.Validators
import com.example.nexa.core.crypto.E2eeDecryptionStatus
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.design.ChatWallpaperBackground
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.core.design.OfflineBanner
import com.example.nexa.core.design.messageBubbleShape
import com.example.nexa.core.media.LocationAndFileHelper
import com.example.nexa.core.media.MediaFileStager
import com.example.nexa.core.media.SimpleLocation
import com.example.nexa.core.media.VoicePlaybackState
import com.example.nexa.core.media.VoicePlayerManager
import com.example.nexa.data.ai.AI_TRANSLATION_LANGUAGES
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.MessageType
import com.example.nexa.domain.model.PendingMessageStatus
import com.example.nexa.domain.model.PrivateUser
import com.example.nexa.domain.model.PublicUser
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.example.nexa.core.common.DetectedLink
import com.example.nexa.core.common.LinkCategory
import com.example.nexa.core.common.LinkUtils
import com.example.nexa.core.common.NexaStickers
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.ConnectionState
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.presence.PresencePrivacyEvaluator
import com.example.nexa.core.presence.ResolvedUserPresence
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    viewModel: ConversationViewModel,
    currentUser: PublicUser,
    privateProfile: PrivateUser?,
    aiEnabled: Boolean,
    isOnline: Boolean,
    connectionState: ConnectionState,
    userCache: Map<String, PublicUser>,
    peerPresence: Map<String, AggregatedPresence>,
    blockedUids: Set<String>,
    contactUids: Set<String>,
    allConversations: List<Conversation>,
    onEnsureUsersLoaded: (Collection<String>) -> Unit,
    onCacheUser: (PublicUser) -> Unit,
    onOpenSavedHub: () -> Unit,
    onOpenMediaViewer: (String) -> Unit,
    onOpenDocumentViewer: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val nexaColors = LocalNexaColors.current
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val conversation by viewModel.conversation.collectAsStateWithLifecycle()
    val chatPref by viewModel.chatPref.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val typingUsers by viewModel.typingUsers.collectAsStateWithLifecycle()
    val pendingMessages by viewModel.visiblePendingMessages.collectAsStateWithLifecycle()
    val mediaUploads by viewModel.visibleMediaUploads.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val trustedPeers by viewModel.trustedPeers.collectAsStateWithLifecycle()
    val peerVerification by viewModel.peerVerification.collectAsStateWithLifecycle()
    val pageLimit by viewModel.pageLimit.collectAsStateWithLifecycle()
    val localMediaMap by viewModel.localMediaMap.collectAsStateWithLifecycle()
    val joinRequests by viewModel.joinRequests.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val replyTo by viewModel.replyTo.collectAsStateWithLifecycle()
    val editingMessage by viewModel.editingMessage.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val smartReplies by viewModel.smartReplies.collectAsStateWithLifecycle()
    val aiConsent by viewModel.aiConsent.collectAsStateWithLifecycle()
    val aiBusy by viewModel.aiBusy.collectAsStateWithLifecycle()
    val aiStreamingText by viewModel.aiStreamingText.collectAsStateWithLifecycle()
    val aiError by viewModel.aiError.collectAsStateWithLifecycle()
    val aiOutputTitle by viewModel.aiOutputTitle.collectAsStateWithLifecycle()
    val aiOutputText by viewModel.aiOutputText.collectAsStateWithLifecycle()

    LaunchedEffect(aiEnabled) {
        if (!aiEnabled) viewModel.onAiDisabled()
    }

    val voicePlayer = remember { VoicePlayerManager(context.applicationContext) }
    val playbackState by voicePlayer.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        onDispose {
            voicePlayer.stop()
            viewModel.broadcastActivity(LiveActivity.IDLE)
        }
    }
    LaunchedEffect(playbackState.playing) {
        while (playbackState.playing) {
            delay(250L)
            voicePlayer.refreshProgress()
        }
    }

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var aiMenuExpanded by remember { mutableStateOf(false) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    var translateTargetText by remember { mutableStateOf<String?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showGroupInfo by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showStickerSheet by remember { mutableStateOf(false) }
    var showMediaGallery by remember { mutableStateOf(false) }
    var showPeerProfile by remember { mutableStateOf(false) }
    var pendingLocation by remember { mutableStateOf<SimpleLocation?>(null) }
    var showStorageNotice by remember { mutableStateOf(false) }
    var selectedActionMessage by remember { mutableStateOf<Message?>(null) }
    var editHistoryMessage by remember { mutableStateOf<Message?>(null) }
    var forwardMessageTarget by remember { mutableStateOf<Message?>(null) }
    var reportTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val multiSelectActive = selectedIds.isNotEmpty()
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVideoCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var capturedVideoPreviewFile by remember { mutableStateOf<File?>(null) }
    var viewingImage by remember { mutableStateOf<Pair<Any, String>?>(null) }
    var viewingVideo by remember { mutableStateOf<Pair<String, String>?>(null) }

    val storageNoticeText = stringResource(R.string.storage_notice)

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val loc = LocationAndFileHelper.getLastKnownLocation(context)
            if (loc != null) pendingLocation = loc
            else scope.launch { snackbar.showSnackbar("No recent location available on this device.") }
        } else {
            scope.launch { snackbar.showSnackbar("Location permission declined.") }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) viewModel.sendPickedMedia(uri)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.sendPickedMedia(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val path = pendingCameraPath
        pendingCameraPath = null
        val file = path?.let(::File) ?: return@rememberLauncherForActivityResult
        if (success && file.exists() && file.length() > 0L) {
            viewModel.sendCameraPhoto(file)
        } else {
            runCatching { file.delete() }
        }
    }

    fun launchCameraCapture() {
        MediaFileStager.createCameraCaptureUri(context)
            .onSuccess { (uri, file) ->
                pendingCameraPath = file.absolutePath
                runCatching { cameraLauncher.launch(uri) }.onFailure {
                    pendingCameraPath = null
                    runCatching { file.delete() }
                    scope.launch { snackbar.showSnackbar("No camera app available on this device.") }
                }
            }
            .onFailure { err ->
                scope.launch { snackbar.showSnackbar(err.localizedMessage ?: "Could not prepare camera capture.") }
            }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            scope.launch { snackbar.showSnackbar("Camera permission is required to take a photo.") }
        }
    }

    val videoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CaptureVideo()
    ) { success: Boolean ->
        viewModel.broadcastActivity(LiveActivity.IDLE)
        val path = pendingVideoCapturePath
        pendingVideoCapturePath = null
        val file = path?.let(::File) ?: return@rememberLauncherForActivityResult
        if (success && file.exists() && file.length() > 0L) {
            capturedVideoPreviewFile = file
        } else {
            runCatching { file.delete() }
        }
    }

    fun launchVideoCapture() {
        MediaFileStager.createCameraVideoCaptureUri(context)
            .onSuccess { (uri, file) ->
                pendingVideoCapturePath = file.absolutePath
                viewModel.broadcastActivity(
                    LiveActivity.RECORDING_VIDEO,
                    sendTypingEnabled = privateProfile?.typingIndicators == true
                )
                runCatching { videoCaptureLauncher.launch(uri) }.onFailure {
                    pendingVideoCapturePath = null
                    viewModel.broadcastActivity(LiveActivity.IDLE)
                    runCatching { file.delete() }
                    scope.launch { snackbar.showSnackbar("No camera app available to record video.") }
                }
            }
            .onFailure { err ->
                scope.launch { snackbar.showSnackbar(err.localizedMessage ?: "Could not prepare video capture.") }
            }
    }

    val videoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVideoCapture()
        } else {
            scope.launch { snackbar.showSnackbar("Camera permission is required to record a video message.") }
        }
    }

    LaunchedEffect(feedback) {
        feedback?.let {
            snackbar.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    LaunchedEffect(isOnline) {
        if (isOnline) viewModel.retryAllPendingIfOnline()
    }

    LaunchedEffect(conversation?.memberUids) {
        val members = conversation?.memberUids ?: return@LaunchedEffect
        onEnsureUsersLoaded(members.filter { it != currentUser.effectiveUid })
    }

    val rawMessages = (messagesState as? UiState.Success)?.data ?: emptyList()
    val clearedBefore = chatPref?.clearedBeforeMs ?: 0L
    val visibleMessages = remember(rawMessages, clearedBefore, searchOpen, searchQuery) {
        val needle = if (searchOpen) searchQuery.trim().lowercase(Locale.US) else ""
        rawMessages.filter { msg ->
            val msgMs = msg.createdAt?.toDate()?.time ?: Long.MAX_VALUE
            val afterClear = clearedBefore == 0L || msgMs >= clearedBefore
            val matchesSearch = needle.isEmpty() ||
                msg.body.lowercase(Locale.US).contains(needle) ||
                msg.senderName.lowercase(Locale.US).contains(needle)
            afterClear && matchesSearch
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isResumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    val undeliveredIds = remember(rawMessages, currentUser.effectiveUid) {
        rawMessages
            .filter { it.senderId != currentUser.effectiveUid && currentUser.effectiveUid !in it.deliveredToUids }
            .map { it.id }
    }
    val unreadIds = remember(rawMessages, currentUser.effectiveUid) {
        rawMessages
            .filter { it.senderId != currentUser.effectiveUid && currentUser.effectiveUid !in it.readByUids }
            .map { it.id }
    }

    LaunchedEffect(undeliveredIds, isOnline) {
        if (isOnline && undeliveredIds.isNotEmpty()) {
            viewModel.acknowledgeDelivered(rawMessages)
        }
    }

    LaunchedEffect(unreadIds, privateProfile?.readReceipts, isResumed, isOnline) {
        val profile = privateProfile ?: return@LaunchedEffect
        if (isResumed && isOnline && rawMessages.isNotEmpty()) {
            viewModel.acknowledgeRead(rawMessages, profile.readReceipts)
        }
    }

    val hasLoadMore = rawMessages.size >= pageLimit && pageLimit < 500L
    val lastDisplayId = mediaUploads.lastOrNull()?.uploadId
        ?: pendingMessages.lastOrNull()?.messageId
        ?: visibleMessages.lastOrNull()?.id
    LaunchedEffect(lastDisplayId) {
        if (!searchOpen && lastDisplayId != null) {
            val total = visibleMessages.size + pendingMessages.size + mediaUploads.size + if (hasLoadMore) 1 else 0
            if (total > 0) listState.animateScrollToItem(total - 1)
        }
    }

    val conv = conversation
    val otherUid = conv?.otherMemberUid(currentUser.effectiveUid)
    val peer = otherUid?.let { userCache[it] }
    val title = when (conv?.parsedType) {
        ConversationType.SAVED -> "Saved Messages"
        ConversationType.GROUP -> conv.title.ifBlank { "Group" }
        ConversationType.DIRECT -> peer?.displayName?.ifBlank { "@${peer.username}" } ?: "Direct Chat"
        null -> "Conversation"
    }
    val peerResolvedPresence = remember(peer, otherUid, peerPresence, currentUser.effectiveUid, contactUids, blockedUids) {
        if (peer == null || otherUid == null) {
            ResolvedUserPresence(
                showGreenDot = false,
                showGreyDot = false,
                statusText = "",
                isOnlineVisible = false,
                isRecentlyActive = false,
                hiddenByPrivacy = true
            )
        } else {
            PresencePrivacyEvaluator.resolveUserPresence(
                target = peer,
                aggregated = peerPresence[otherUid],
                viewerUid = currentUser.effectiveUid,
                targetHasViewerAsContact = otherUid in contactUids,
                blockedByTarget = false,
                blockedByViewer = otherUid in blockedUids
            )
        }
    }
    val visibleTypingUsers = remember(typingUsers, userCache, currentUser.effectiveUid, contactUids, blockedUids) {
        typingUsers.filter { st ->
            PresencePrivacyEvaluator.canShowTypingFrom(
                senderProfile = userCache[st.uid],
                viewerUid = currentUser.effectiveUid,
                senderHasViewerAsContact = st.uid in contactUids,
                blockedBySender = false,
                blockedByViewer = st.uid in blockedUids
            )
        }
    }
    val liveActivityLabel = remember(visibleTypingUsers, conv?.parsedType) {
        PresenceFormatter.formatTypingAndActivity(
            statuses = visibleTypingUsers,
            isGroup = conv?.parsedType == ConversationType.GROUP
        )
    }
    val groupOnlineCount = remember(conv, peerPresence, userCache, currentUser.effectiveUid, contactUids, blockedUids) {
        if (conv?.parsedType != ConversationType.GROUP) 0
        else conv.memberUids.count { memberId ->
            if (memberId == currentUser.effectiveUid) return@count false
            val u = userCache[memberId] ?: return@count false
            PresencePrivacyEvaluator.resolveUserPresence(
                target = u,
                aggregated = peerPresence[memberId],
                viewerUid = currentUser.effectiveUid,
                targetHasViewerAsContact = memberId in contactUids,
                blockedByTarget = false,
                blockedByViewer = memberId in blockedUids
            ).isOnlineVisible
        }
    }
    val connectionLabel = PresenceFormatter.formatConnectionStatus(connectionState)
    val subtitle = when {
        connectionLabel != null -> connectionLabel
        liveActivityLabel != null -> liveActivityLabel
        conv?.parsedType == ConversationType.SAVED -> "Private cloud notes · local vault"
        conv?.parsedType == ConversationType.GROUP -> buildString {
            append("${conv.memberUids.size} members")
            if (groupOnlineCount > 0) append(" · $groupOnlineCount online")
            if (!conv.topic.isNullOrBlank()) append(" · ${conv.topic}")
        }
        conv?.parsedType == ConversationType.DIRECT -> when {
            peerResolvedPresence.statusText.isNotBlank() -> peerResolvedPresence.statusText
            peer != null -> "@${peer.username}"
            else -> ""
        }
        else -> ""
    }

    val pinnedMessage = remember(visibleMessages) { visibleMessages.lastOrNull { it.pinned && !it.deletedForEveryone } }
    val changedPeerUid = remember(conv, otherUid, trustedPeers, currentUser.effectiveUid) {
        when (conv?.parsedType) {
            ConversationType.DIRECT -> otherUid?.takeIf { trustedPeers[it]?.keyChanged == true }
            ConversationType.GROUP -> conv.memberUids.firstOrNull {
                it != currentUser.effectiveUid && trustedPeers[it]?.keyChanged == true
            }
            else -> null
        }
    }

    fun triggerLocationPick() {
        if (LocationAndFileHelper.hasLocationPermission(context)) {
            val loc = LocationAndFileHelper.getLastKnownLocation(context)
            if (loc != null) pendingLocation = loc
            else scope.launch { snackbar.showSnackbar("No recent location available on this device.") }
        } else {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    fun triggerCameraCapture() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun triggerVideoCapture() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchVideoCapture()
        } else {
            videoPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (multiSelectActive) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel selection")
                        }
                    },
                    title = { Text("${selectedIds.size} selected", fontWeight = FontWeight.SemiBold) },
                    actions = {
                        IconButton(onClick = {
                            val copied = visibleMessages.filter { it.id in selectedIds }
                                .joinToString("\n") { "${it.senderName}: ${it.body}" }
                            clipboard.setText(AnnotatedString(copied))
                            Toast.makeText(context, "Copied ${selectedIds.size} messages", Toast.LENGTH_SHORT).show()
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy selected")
                        }
                        IconButton(onClick = {
                            visibleMessages.filter { it.id in selectedIds }.forEach(viewModel::bookmark)
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Bookmark selected")
                        }
                        IconButton(onClick = {
                            visibleMessages.filter { it.id in selectedIds }.forEach(viewModel::deleteForMe)
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hide selected for me")
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("conversation_back_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when (conv?.parsedType) {
                                        ConversationType.GROUP -> showGroupInfo = true
                                        ConversationType.DIRECT -> if (peer != null) showPeerProfile = true
                                        else -> Unit
                                    }
                                }
                        ) {
                            NexaAvatar(
                                label = title,
                                seed = conv?.id ?: viewModel.conversationId,
                                photoUrl = if (conv?.parsedType == ConversationType.DIRECT) peer?.photoUrl else null,
                                size = 38.dp,
                                online = conv?.parsedType == ConversationType.DIRECT && peerResolvedPresence.showGreenDot,
                                showOfflineDot = conv?.parsedType == ConversationType.DIRECT && peerResolvedPresence.showGreyDot,
                                icon = when (conv?.parsedType) {
                                    ConversationType.SAVED -> Icons.Rounded.Bookmark
                                    ConversationType.GROUP -> Icons.Rounded.Groups
                                    else -> null
                                }
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            connectionLabel != null -> MaterialTheme.colorScheme.tertiary
                                            liveActivityLabel != null -> MaterialTheme.colorScheme.primary
                                            subtitle == "Online" -> nexaColors.online
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showMediaGallery = true },
                            modifier = Modifier.testTag("conversation_media_gallery_button")
                        ) {
                            Icon(Icons.Outlined.PermMedia, contentDescription = "Media, files and links")
                        }
                        if (conv?.parsedType == ConversationType.GROUP) {
                            IconButton(
                                onClick = { showGroupInfo = true },
                                modifier = Modifier.testTag("conversation_group_info_button")
                            ) {
                                Icon(Icons.Outlined.Info, contentDescription = "Group info")
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.testTag("conversation_overflow_button")
                            ) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (searchOpen) "Close search" else "Search in chat") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                    onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = ""; menuExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (chatPref?.muted == true) "Unmute notifications" else "Mute notifications") },
                                    leadingIcon = {
                                        Icon(
                                            if (chatPref?.muted == true) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = { viewModel.toggleMute(); menuExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (chatPref?.pinned == true) "Unpin conversation" else "Pin conversation") },
                                    leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                                    onClick = { viewModel.toggleChatPin(); menuExpanded = false }
                                )
                                val canEditTimer = conv != null && (conv.parsedType != ConversationType.GROUP ||
                                    currentUser.effectiveUid in conv.adminUids || currentUser.effectiveUid in conv.moderatorUids)
                                if (canEditTimer) {
                                    DropdownMenuItem(
                                        text = { Text("Disappearing timer") },
                                        leadingIcon = { Icon(Icons.Outlined.Timer, contentDescription = null) },
                                        onClick = { showTimerDialog = true; menuExpanded = false }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Media, files & links") },
                                    leadingIcon = { Icon(Icons.Outlined.PermMedia, contentDescription = null) },
                                    onClick = { menuExpanded = false; showMediaGallery = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Media, files & links") },
                                    leadingIcon = { Icon(Icons.Outlined.PermMedia, contentDescription = null) },
                                    onClick = { menuExpanded = false; showMediaGallery = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Bookmarks & local vault") },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenSavedHub() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear history for me") },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
                                    onClick = { viewModel.clearHistoryForMe(); menuExpanded = false }
                                )
                                if (conv?.parsedType == ConversationType.DIRECT && otherUid != null) {
                                    DropdownMenuItem(
                                        text = { Text("Verify safety number") },
                                        leadingIcon = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                                        onClick = { viewModel.openPeerVerification(otherUid); menuExpanded = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Block user") },
                                        leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null, tint = nexaColors.danger) },
                                        onClick = {
                                            viewModel.block(otherUid, peer?.username ?: title)
                                            menuExpanded = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Report user") },
                                        leadingIcon = { Icon(Icons.Outlined.Report, contentDescription = null, tint = nexaColors.danger) },
                                        onClick = { reportTarget = otherUid to null; menuExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding()
        ) {
            ChatWallpaperBackground(preset = nexaColors.wallpaper)

            Column(modifier = Modifier.fillMaxSize()) {
                OfflineBanner(isOnline = isOnline)

                if (changedPeerUid != null) {
                    val changedName = userCache[changedPeerUid]?.displayName ?: "A member"
                    Surface(
                        color = nexaColors.danger.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openPeerVerification(changedPeerUid) }
                            .testTag("key_changed_warning_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = nexaColors.danger, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$changedName's security key changed — tap to verify safety number.",
                                style = MaterialTheme.typography.bodySmall,
                                color = nexaColors.danger,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = searchOpen) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it.take(80) },
                            placeholder = { Text("Search messages in this chat…") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = {
                                    if (searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = false
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close search")
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("in_chat_search_input")
                        )
                    }
                }

                if (!conv?.announcement.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Campaign, contentDescription = "Announcement", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = conv?.announcement.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (pinnedMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val idx = visibleMessages.indexOfFirst { it.id == pinnedMessage.id }
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.PushPin, contentDescription = "Pinned", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pinned message", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Text(pinnedMessage.body, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = nexaColors.hairline)
                }

                if (aiBusy) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (aiStreamingText.isBlank()) "Working with Gemini…" else aiStreamingText.take(120),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = viewModel::cancelAiTask,
                                    modifier = Modifier.testTag("ai_cancel_button")
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }

                aiError?.let { errMsg ->
                    Surface(
                        color = nexaColors.danger.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.ErrorOutline,
                                contentDescription = "AI error",
                                tint = nexaColors.danger,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = errMsg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = viewModel::retryLastAiConsent,
                                modifier = Modifier.testTag("ai_retry_button")
                            ) {
                                Text("Retry")
                            }
                            IconButton(
                                onClick = viewModel::clearAiError,
                                modifier = Modifier.testTag("ai_error_dismiss_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss AI error", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (val state = messagesState) {
                        is UiState.Loading -> {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                        }
                        is UiState.Error -> {
                            NexaEmptyState(
                                title = "Unable to load messages",
                                subtitle = state.message,
                                icon = Icons.Outlined.ErrorOutline,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        is UiState.Success -> {
                            if (visibleMessages.isEmpty() && pendingMessages.isEmpty() && mediaUploads.isEmpty()) {
                                NexaEmptyState(
                                    title = if (conv?.parsedType == ConversationType.SAVED) "Your private space" else "Say hello",
                                    subtitle = if (conv?.parsedType == ConversationType.SAVED)
                                        "Keep notes, bookmarks, local photos, documents, and voice clips synced to your account (media stays privately on this device)."
                                    else stringResource(R.string.e2ee_chat_banner),
                                    icon = if (conv?.parsedType == ConversationType.SAVED) Icons.Rounded.Bookmark else Icons.Outlined.Schedule,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    if (hasLoadMore) {
                                        item(key = "load_more") {
                                            Box(Modifier.fillMaxWidth(), Alignment.Center) {
                                                OutlinedButton(
                                                    onClick = viewModel::loadMore,
                                                    shape = RoundedCornerShape(999.dp),
                                                    modifier = Modifier.testTag("load_older_messages_button")
                                                ) {
                                                    Text("Load older messages")
                                                }
                                            }
                                        }
                                    }

                                    itemsIndexed(visibleMessages, key = { _, m -> m.id }) { index, msg ->
                                        val prev = visibleMessages.getOrNull(index - 1)
                                        val showDate = prev == null || !DateFormatters.isSameDay(
                                            prev.createdAt?.toDate(),
                                            msg.createdAt?.toDate()
                                        )
                                        if (showDate) {
                                            DateSeparatorChip(DateFormatters.formatDateSeparator(msg.createdAt))
                                        }

                                        if (msg.parsedType == MessageType.SYSTEM) {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                                                    shape = RoundedCornerShape(999.dp)
                                                ) {
                                                    Text(
                                                        text = msg.body,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textAlign = TextAlign.Center,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                                    )
                                                }
                                            }
                                        } else {
                                            val isMine = msg.senderId == currentUser.effectiveUid
                                            val isSelected = msg.id in selectedIds
                                            val localMedia = msg.localMediaId?.let { localMediaMap[it] }
                                            val downloadProgress = downloadStates[msg.id]
                                            val cachedFile = remember(msg.id, msg.mediaUrl, downloadProgress) {
                                                viewModel.cachedMediaFile(msg)
                                            }
                                            MessageBubbleRow(
                                                message = msg,
                                                isMine = isMine,
                                                isGroup = conv?.parsedType == ConversationType.GROUP,
                                                selected = isSelected,
                                                memberCount = conv?.memberUids?.size ?: 1,
                                                currentUserId = currentUser.effectiveUid,
                                                localMedia = localMedia,
                                                playbackState = playbackState,
                                                downloadProgress = downloadProgress,
                                                cachedFile = cachedFile,
                                                aiEnabled = aiEnabled,
                                                onClick = {
                                                    if (multiSelectActive) {
                                                        selectedIds = if (isSelected) selectedIds - msg.id else selectedIds + msg.id
                                                    } else if (!msg.deletedForEveryone) {
                                                        when (msg.parsedType) {
                                                            MessageType.LOCATION -> {
                                                                val lat = msg.locationLat
                                                                val lng = msg.locationLng
                                                                if (lat != null && lng != null && !lat.isNaN() && !lng.isNaN() && lat in -90.0..90.0 && lng in -180.0..180.0) {
                                                                    val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(msg.locationLabel ?: "Location")})")
                                                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, geoUri)) }
                                                                        .onFailure {
                                                                            scope.launch { snackbar.showSnackbar("No maps app found to open location.") }
                                                                        }
                                                                }
                                                            }
                                                            MessageType.LOCAL_ATTACHMENT -> {
                                                                if (localMedia != null) {
                                                                    if (localMedia.kind == "image") onOpenMediaViewer(localMedia.mediaId)
                                                                    else onOpenDocumentViewer(localMedia.mediaId)
                                                                }
                                                            }
                                                            else -> Unit
                                                        }
                                                    }
                                                },
                                                onLongClick = {
                                                    if (multiSelectActive) {
                                                        selectedIds = if (isSelected) selectedIds - msg.id else selectedIds + msg.id
                                                    } else if (!msg.deletedForEveryone) {
                                                        selectedActionMessage = msg
                                                    }
                                                },
                                                onToggleReaction = { emoji -> viewModel.toggleReaction(msg, emoji) },
                                                onVotePoll = { idx -> viewModel.votePoll(msg, idx) },
                                                onToggleVoicePlay = { media -> voicePlayer.togglePlay(media.mediaId, media.localPath) },
                                                onCycleVoiceSpeed = { voicePlayer.cycleSpeed() },
                                                onTranscribeVoice = { media ->
                                                    val file = File(media.localPath)
                                                    viewModel.requestAudioTranscription(
                                                        audioFile = file,
                                                        durationLabel = DateFormatters.formatDuration(media.durationSeconds),
                                                        mimeType = media.mimeType,
                                                        aiEnabledHint = aiEnabled
                                                    )
                                                },
                                                onOpenImage = { model, label -> viewingImage = model to label },
                                                onOpenVideo = { url, label -> viewingVideo = url to label },
                                                onToggleRemoteAudio = { mediaId, source -> voicePlayer.togglePlay(mediaId, source) },
                                                onSeekAudio = { mediaId, fraction -> voicePlayer.seekTo(mediaId, fraction) },
                                                onTranscribeRemoteAudio = { target -> viewModel.requestRemoteAudioTranscription(target) },
                                                onDownloadAndOpenDocument = { target -> viewModel.downloadAndOpenDocument(context, target) },
                                                onDownloadEncryptedMedia = { target, onReady -> viewModel.downloadMediaForMessage(target, onReady) }
                                            )
                                        }
                                    }

                                    itemsIndexed(pendingMessages, key = { _, p -> "pending_${p.messageId}" }) { _, pending ->
                                        PendingMessageBubble(
                                            pending = pending,
                                            onRetry = { viewModel.retryPending(pending) },
                                            onDiscard = { viewModel.discardPending(pending.messageId) }
                                        )
                                    }

                                    itemsIndexed(mediaUploads, key = { _, u -> "upload_${u.uploadId}" }) { _, upload ->
                                        MediaUploadProgressBubble(
                                            upload = upload,
                                            onRetry = { viewModel.retryMediaUpload(upload.uploadId) },
                                            onCancel = { viewModel.cancelMediaUpload(upload.uploadId) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Smart reply chips
                AnimatedVisibility(visible = smartReplies.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        smartReplies.forEach { reply ->
                            AssistChip(
                                onClick = {
                                    viewModel.onComposerChanged(reply, sendTypingEnabled = false)
                                    viewModel.clearSmartReplies()
                                },
                                label = { Text(reply, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(999.dp)
                            )
                        }
                        IconButton(onClick = viewModel::clearSmartReplies) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss smart replies", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Reply or Edit bar
                if (replyTo != null || editingMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (editingMessage != null) "Editing message" else "Replying to ${replyTo?.senderName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = (editingMessage ?: replyTo)?.body.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = {
                                if (editingMessage != null) viewModel.cancelEditing() else viewModel.setReplyTo(null)
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // Composer bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        IconButton(
                            onClick = { showAttachSheet = true },
                            modifier = Modifier.testTag("composer_attach_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Attach")
                        }
                        IconButton(
                            onClick = { showStickerSheet = true },
                            modifier = Modifier.testTag("composer_sticker_button")
                        ) {
                            Icon(Icons.Outlined.EmojiEmotions, contentDescription = "Emoji and stickers")
                        }
                        IconButton(
                            onClick = { showStickerSheet = true },
                            modifier = Modifier.testTag("composer_sticker_button")
                        ) {
                            Icon(Icons.Outlined.EmojiEmotions, contentDescription = "Emoji and stickers")
                        }

                        if (aiEnabled) {
                            Box {
                                IconButton(
                                    onClick = { aiMenuExpanded = true },
                                    modifier = Modifier.testTag("composer_ai_button")
                                ) {
                                    Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI writing tools", tint = MaterialTheme.colorScheme.primary)
                                }
                                DropdownMenu(expanded = aiMenuExpanded, onDismissRequest = { aiMenuExpanded = false }) {
                                    AiChatTask.entries.filter { it.showInComposerMenu }.forEach { task ->
                                        DropdownMenuItem(
                                            text = { Text(task.label) },
                                            onClick = {
                                                aiMenuExpanded = false
                                                if (task == AiChatTask.TRANSLATE) {
                                                    if (composerText.isBlank()) {
                                                        viewModel.requestAiTask(task, aiEnabledHint = aiEnabled)
                                                    } else {
                                                        translateTargetText = null
                                                        showTranslateDialog = true
                                                    }
                                                } else {
                                                    viewModel.requestAiTask(task, aiEnabledHint = aiEnabled)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = composerText,
                            onValueChange = {
                                viewModel.onComposerChanged(it, sendTypingEnabled = privateProfile?.typingIndicators == true)
                            },
                            placeholder = { Text(if (editingMessage != null) "Edit message…" else "Message") },
                            maxLines = 5,
                            shape = RoundedCornerShape(22.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                unfocusedBorderColor = nexaColors.hairline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("message_composer_input")
                        )

                        Spacer(Modifier.width(4.dp))

                        val hasText = composerText.isNotBlank()
                        if (hasText) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .combinedClickable(
                                        onClick = { viewModel.sendCurrentText() },
                                        onLongClick = { if (editingMessage == null) showScheduleDialog = true }
                                    )
                                    .testTag("send_message_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send message",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { showVoiceSheet = true },
                                modifier = Modifier.testTag("record_voice_button")
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = "Record voice note")
                            }
                        }
                    }
                }
            }
        }
    }

    // Attachment picker sheet
    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text("Attach", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ListItem(
                    headlineContent = { Text("Photo or video") },
                    supportingContent = { Text("Uses the zero-permission Android Photo Picker (15 MB / 50 MB)") },
                    leadingContent = { Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable {
                        showAttachSheet = false
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }
                )
                ListItem(
                    headlineContent = { Text("Take photo") },
                    supportingContent = { Text("Capture a photo with your camera") },
                    leadingContent = { Icon(Icons.Outlined.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier
                        .clickable {
                            showAttachSheet = false
                            triggerCameraCapture()
                        }
                        .testTag("attach_take_photo")
                )
                ListItem(
                    headlineContent = { Text("Video message") },
                    supportingContent = { Text("Record a video clip with preview before sending") },
                    leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier
                        .clickable {
                            showAttachSheet = false
                            triggerVideoCapture()
                        }
                        .testTag("attach_video_message")
                )
                ListItem(
                    headlineContent = { Text("Video message") },
                    supportingContent = { Text("Record a video clip with preview before sending") },
                    leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier
                        .clickable {
                            showAttachSheet = false
                            triggerVideoCapture()
                        }
                        .testTag("attach_video_message")
                )
                ListItem(
                    headlineContent = { Text("Document or audio") },
                    supportingContent = { Text("PDF, text, CSV, Office, ZIP, or audio file") },
                    leadingContent = { Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable {
                        showAttachSheet = false
                        documentPickerLauncher.launch(Validators.DOCUMENT_AND_AUDIO_PICKER_MIMES)
                    }
                )
                ListItem(
                    headlineContent = { Text("Voice message") },
                    supportingContent = { Text("Record, preview, pause, and send audio") },
                    leadingContent = { Icon(Icons.Outlined.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable { showAttachSheet = false; showVoiceSheet = true }
                )
                ListItem(
                    headlineContent = { Text("Share location") },
                    supportingContent = { Text("Requires explicit preview confirmation") },
                    leadingContent = { Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable { showAttachSheet = false; triggerLocationPick() }
                )
                if (conv?.parsedType == ConversationType.GROUP) {
                    ListItem(
                        headlineContent = { Text("Create poll") },
                        supportingContent = { Text("Ask members to vote live") },
                        leadingContent = { Icon(Icons.Outlined.Poll, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { showAttachSheet = false; showPollDialog = true }
                    )
                }
                if (editingMessage == null && composerText.isNotBlank()) {
                    ListItem(
                        headlineContent = { Text("Schedule message") },
                        supportingContent = { Text("Tag a reminder time (stores metadata only)") },
                        leadingContent = { Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { showAttachSheet = false; showScheduleDialog = true }
                    )
                }
            }
        }
    }

    // Location explicit consent dialog
    pendingLocation?.let { loc ->
        var label by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingLocation = null },
            title = { Text("Share approximate location?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Only send this if you want everyone in this chat to see coordinates ${String.format(Locale.US, "%.4f, %.4f", loc.latitude, loc.longitude)}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it.take(120) },
                        label = { Text("Label (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.sendLocation(loc.latitude, loc.longitude, label)
                    pendingLocation = null
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLocation = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showStorageNotice) {
        AlertDialog(
            onDismissRequest = { showStorageNotice = false },
            title = { Text("Saved to local private vault") },
            text = { Text(storageNoticeText) },
            confirmButton = {
                TextButton(onClick = { showStorageNotice = false; onOpenSavedHub() }) { Text("Open vault") }
            },
            dismissButton = {
                TextButton(onClick = { showStorageNotice = false }) { Text("OK") }
            }
        )
    }

    if (showScheduleDialog) {
        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            title = { Text("Schedule metadata") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Without a backend scheduler, Nexa sends the message now with a scheduled timestamp label. Reliable delayed delivery requires Cloud Functions.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    listOf("In 15 minutes" to 15 * 60_000L, "In 1 hour" to 60 * 60_000L, "In 24 hours" to 24 * 60 * 60_000L).forEach { (lbl, ms) ->
                        TextButton(
                            onClick = { showScheduleDialog = false; viewModel.sendCurrentText(ms) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(lbl) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showScheduleDialog = false }) { Text("Cancel") } }
        )
    }

    if (showVoiceSheet) {
        VoiceRecorderSheet(
            ownerUid = currentUser.effectiveUid,
            isSavedChat = conv?.parsedType == ConversationType.SAVED,
            aiEnabled = aiEnabled,
            onDismiss = { showVoiceSheet = false },
            onSendVoice = { recorded ->
                showVoiceSheet = false
                viewModel.sendVoiceRecording(recorded)
            },
            onSaveLocal = { entity, postInSaved ->
                viewModel.saveAndAttachLocalMedia(entity, postInSavedChat = postInSaved) {
                    showVoiceSheet = false
                    if (!postInSaved) showStorageNotice = true
                    else scope.launch { snackbar.showSnackbar("Voice note saved to Saved Messages.") }
                }
            },
            onTranscribe = { file, durationLabel ->
                showVoiceSheet = false
                viewModel.requestAudioTranscription(file, durationLabel, mimeType = "audio/mp4", aiEnabledHint = aiEnabled)
            },
            onActivityChanged = { activity ->
                viewModel.broadcastActivity(activity, sendTypingEnabled = privateProfile?.typingIndicators == true)
            }
        )
    }

    if (showPollDialog) {
        CreatePollDialog(
            onDismiss = { showPollDialog = false },
            onCreate = { q, opts, correctIdx, explanation ->
                viewModel.sendPoll(q, opts, correctIdx, explanation)
                showPollDialog = false
            }
        )
    }

    if (showStickerSheet) {
        StickerEmojiPickerSheet(
            onDismiss = { showStickerSheet = false },
            onPickEmoji = { emoji ->
                viewModel.onComposerChanged(composerText + emoji, sendTypingEnabled = privateProfile?.typingIndicators == true)
            },
            onPickSticker = { stickerId ->
                showStickerSheet = false
                viewModel.sendSticker(stickerId)
            }
        )
    }

    if (showMediaGallery) {
        ChatMediaGallerySheet(
            messages = rawMessages,
            onDismiss = { showMediaGallery = false },
            onOpenImage = { url, label -> viewingImage = url to label },
            onOpenVideo = { url, label -> viewingVideo = url to label },
            onOpenDocument = { msg -> viewModel.downloadAndOpenDocument(context, msg) }
        )
    }

    if (showPeerProfile && peer != null && otherUid != null) {
        PeerProfileDialog(
            peer = peer,
            resolvedPresence = peerResolvedPresence,
            aggregatedPresence = peerPresence[otherUid],
            isContact = otherUid in contactUids,
            onToggleContact = {
                viewModel.toggleContact(otherUid, peer.username, peer.displayName, currentlyContact = otherUid in contactUids)
            },
            onVerifySafetyNumber = { viewModel.openPeerVerification(otherUid) },
            onDismiss = { showPeerProfile = false }
        )
    }

    capturedVideoPreviewFile?.let { videoFile ->
        AlertDialog(
            onDismissRequest = {
                runCatching { videoFile.delete() }
                capturedVideoPreviewFile = null
            },
            title = { Text("Send video message?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "File: ${videoFile.name} (${DateFormatters.formatFileSize(videoFile.length())})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Your video will be stream-encrypted on-device before upload.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val f = videoFile
                    capturedVideoPreviewFile = null
                    viewModel.sendVideoMessage(f)
                }) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = {
                    runCatching { videoFile.delete() }
                    capturedVideoPreviewFile = null
                }) { Text("Discard") }
            }
        )
    }

    if (showTimerDialog && conv != null) {
        DisappearingTimerDialog(
            currentSeconds = conv.disappearingSeconds,
            onDismiss = { showTimerDialog = false },
            onSelect = { sec -> viewModel.setDisappearingTimer(sec); showTimerDialog = false }
        )
    }

    selectedActionMessage?.let { msg ->
        val canPin = conv?.parsedType != ConversationType.GROUP ||
            currentUser.effectiveUid in conv.adminUids ||
            currentUser.effectiveUid in conv.moderatorUids
        MessageActionsSheet(
            message = msg,
            isMine = msg.senderId == currentUser.effectiveUid,
            aiEnabled = aiEnabled,
            canPin = canPin,
            memberUids = conv?.memberUids.orEmpty(),
            userCache = userCache,
            currentUserId = currentUser.effectiveUid,
            onDismiss = { selectedActionMessage = null },
            onReact = { emoji -> viewModel.toggleReaction(msg, emoji); selectedActionMessage = null },
            onReply = { viewModel.setReplyTo(msg); selectedActionMessage = null },
            onCopy = {
                clipboard.setText(AnnotatedString(msg.body))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                selectedActionMessage = null
            },
            onEdit = { viewModel.startEditing(msg); selectedActionMessage = null },
            onShowHistory = { editHistoryMessage = msg; selectedActionMessage = null },
            onDeleteForMe = { viewModel.deleteForMe(msg); selectedActionMessage = null },
            onDeleteForEveryone = { viewModel.deleteForEveryone(msg); selectedActionMessage = null },
            onForward = { forwardMessageTarget = msg; selectedActionMessage = null },
            onTogglePin = { viewModel.togglePin(msg); selectedActionMessage = null },
            onBookmark = { viewModel.bookmark(msg); selectedActionMessage = null },
            onSelectMultiple = { selectedIds = setOf(msg.id); selectedActionMessage = null },
            onAiTask = { task ->
                val body = msg.body
                selectedActionMessage = null
                if (task == AiChatTask.TRANSLATE) {
                    translateTargetText = body
                    showTranslateDialog = true
                } else {
                    viewModel.requestAiTask(task, targetText = body, aiEnabledHint = aiEnabled)
                }
            },
            onReport = { reportTarget = msg.senderId to msg.id; selectedActionMessage = null }
        )
    }

    editHistoryMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { editHistoryMessage = null },
            title = { Text("Edit history") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (msg.editedHistory ?: emptyList()).forEachIndexed { idx, old ->
                        Text("${idx + 1}. $old", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Current: ${msg.body}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = { TextButton(onClick = { editHistoryMessage = null }) { Text("Close") } }
        )
    }

    forwardMessageTarget?.let { msg ->
        AlertDialog(
            onDismissRequest = { forwardMessageTarget = null },
            title = { Text("Forward message") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val targets = allConversations.filter { it.id != viewModel.conversationId }
                    if (targets.isEmpty()) {
                        Text("No other conversations available.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        targets.take(10).forEach { target ->
                            val label = when (target.parsedType) {
                                ConversationType.SAVED -> "Saved Messages"
                                ConversationType.GROUP -> target.title.ifBlank { "Group" }
                                ConversationType.DIRECT -> target.otherMemberUid(currentUser.effectiveUid)?.let { userCache[it]?.displayName } ?: "Direct Chat"
                            }
                            ListItem(
                                headlineContent = { Text(label) },
                                modifier = Modifier.clickable {
                                    viewModel.forwardMessage(msg, target)
                                    forwardMessageTarget = null
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { forwardMessageTarget = null }) { Text("Cancel") } }
        )
    }

    if (showTranslateDialog) {
        AiTranslateLanguageDialog(
            languages = AI_TRANSLATION_LANGUAGES,
            onDismiss = {
                showTranslateDialog = false
                translateTargetText = null
            },
            onSelect = { lang ->
                val text = translateTargetText
                showTranslateDialog = false
                translateTargetText = null
                viewModel.requestAiTask(
                    task = AiChatTask.TRANSLATE,
                    targetText = text,
                    targetLanguage = lang,
                    aiEnabledHint = aiEnabled
                )
            }
        )
    }

    aiConsent?.let { req ->
        AiConsentDialog(
            request = req,
            onDismiss = viewModel::dismissAiConsent,
            onApprove = viewModel::approveAiConsent
        )
    }

    if (aiOutputTitle != null && aiOutputText != null) {
        AiOutputDialog(
            title = aiOutputTitle.orEmpty(),
            text = aiOutputText.orEmpty(),
            onInsert = viewModel::insertAiOutputIntoComposer,
            onCopy = {
                clipboard.setText(AnnotatedString(aiOutputText.orEmpty()))
                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            },
            onDismiss = viewModel::clearAiOutput
        )
    }

    if (showGroupInfo && conv != null && conv.parsedType == ConversationType.GROUP) {
        GroupInfoSheet(
            conversation = conv,
            currentUserId = currentUser.effectiveUid,
            userCache = userCache,
            joinRequests = joinRequests,
            onDismiss = { showGroupInfo = false },
            onUpdateDetails = { t, d, a, sec -> viewModel.updateGroupDetails(t, d, a, sec) },
            onAddMember = { handle -> viewModel.addMemberByUsername(handle, onCacheUser) },
            onRemoveMember = viewModel::removeMember,
            onSetRole = viewModel::setMemberRole,
            onGenerateInvite = {
                viewModel.generateInviteCode { code ->
                    clipboard.setText(AnnotatedString("nexa://join/$code"))
                    Toast.makeText(context, "Invite link copied", Toast.LENGTH_SHORT).show()
                }
            },
            onCopyInvite = { code ->
                clipboard.setText(AnnotatedString("nexa://join/$code"))
                Toast.makeText(context, "Invite link copied", Toast.LENGTH_SHORT).show()
            },
            onReviewJoinRequest = viewModel::reviewJoinRequest,
            onLeaveGroup = {
                viewModel.leaveGroup {
                    showGroupInfo = false
                    onBack()
                }
            }
        )
    }

    reportTarget?.let { (targetUid, msgId) ->
        ReportUserDialog(
            onDismiss = { reportTarget = null },
            onSubmit = { reason, details ->
                viewModel.report(targetUid, msgId, reason, details)
                reportTarget = null
            }
        )
    }

    viewingImage?.let { (model, label) ->
        RemoteImageViewerDialog(
            imageModel = model,
            title = label,
            onDismiss = { viewingImage = null }
        )
    }

    viewingVideo?.let { (url, label) ->
        VideoPlayerDialog(
            videoUrl = url,
            title = label,
            onDismiss = { viewingVideo = null }
        )
    }

    peerVerification?.let { vState ->
        val peerName = userCache[vState.peerUid]?.displayName
            ?: if (vState.peerUid == otherUid) title else "Contact"
        SafetyNumberDialog(
            state = vState,
            peerDisplayName = peerName,
            onDismiss = viewModel::dismissPeerVerification,
            onUpdateTrust = { verified, ack -> viewModel.updatePeerTrust(vState.peerUid, verified, ack) },
            onRetry = { viewModel.openPeerVerification(vState.peerUid) }
        )
    }
}

@Composable
private fun DateSeparatorChip(label: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.border(0.5.dp, LocalNexaColors.current.hairline, RoundedCornerShape(999.dp))
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleRow(
    message: Message,
    isMine: Boolean,
    isGroup: Boolean,
    selected: Boolean,
    memberCount: Int,
    currentUserId: String,
    localMedia: LocalMediaEntity?,
    playbackState: VoicePlaybackState,
    downloadProgress: Float?,
    cachedFile: File?,
    aiEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onVotePoll: (Int) -> Unit,
    onToggleVoicePlay: (LocalMediaEntity) -> Unit,
    onCycleVoiceSpeed: () -> Unit,
    onTranscribeVoice: (LocalMediaEntity) -> Unit,
    onOpenImage: (Any, String) -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onToggleRemoteAudio: (String, String) -> Unit,
    onSeekAudio: (String, Float) -> Unit,
    onTranscribeRemoteAudio: (Message) -> Unit,
    onDownloadAndOpenDocument: (Message) -> Unit,
    onDownloadEncryptedMedia: (Message, (File) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val context = LocalContext.current
    val nexaColors = LocalNexaColors.current
    val shape = messageBubbleShape(nexaColors.bubbleStyle, outgoing = isMine)
    val textColor = if (isMine) nexaColors.bubbleOutgoingText else nexaColors.bubbleIncomingText

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(shape)
                .then(
                    if (isMine) Modifier.background(Brush.linearGradient(listOf(nexaColors.bubbleOutgoingStart, nexaColors.bubbleOutgoingEnd)))
                    else Modifier
                        .background(nexaColors.bubbleIncoming)
                        .border(0.5.dp, nexaColors.hairline, shape)
                )
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 13.dp, vertical = 9.dp)
                .testTag("message_bubble_${message.id}")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isGroup && !isMine && !message.deletedForEveryone) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (message.forwarded && !message.deletedForEveryone) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Rounded.Forward, contentDescription = null, tint = textColor.copy(alpha = 0.75f), modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Forwarded", style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic, color = textColor.copy(alpha = 0.75f))
                    }
                }
                if (!message.replyToPreview.isNullOrBlank() && !message.deletedForEveryone) {
                    Surface(
                        color = textColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = message.replyToPreview,
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.9f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }

                when {
                    message.deletedForEveryone -> {
                        Text(
                            text = "This message was deleted",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = textColor.copy(alpha = 0.7f)
                        )
                    }
                    message.e2eeStatus == E2eeDecryptionStatus.FAILED -> {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Unable to decrypt message",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = textColor.copy(alpha = 0.85f)
                            )
                            if (!message.e2eeError.isNullOrBlank()) {
                                Text(
                                    text = message.e2eeError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = textColor.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                    message.parsedType == MessageType.LOCATION -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = "Location", tint = textColor, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(message.locationLabel ?: "Shared location", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = textColor)
                                val lat = message.locationLat ?: 0.0
                                val lng = message.locationLng ?: 0.0
                                Text(String.format(Locale.US, "%.4f, %.4f · Tap to open maps", lat, lng), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                            }
                        }
                    }
                    message.parsedType == MessageType.POLL -> {
                        PollBubbleContent(message = message, currentUserId = currentUserId, textColor = textColor, onVote = onVotePoll)
                    }
                    message.parsedType in setOf(
                        MessageType.IMAGE,
                        MessageType.VIDEO,
                        MessageType.AUDIO,
                        MessageType.DOCUMENT
                    ) || (message.parsedType == MessageType.VOICE_NOTE && !message.mediaUrl.isNullOrBlank()) -> {
                        RemoteMediaBubbleContent(
                            message = message,
                            textColor = textColor,
                            playbackState = playbackState,
                            downloadProgress = downloadProgress,
                            cachedFile = cachedFile,
                            aiEnabled = aiEnabled,
                            onOpenImage = onOpenImage,
                            onOpenVideo = onOpenVideo,
                            onToggleAudioPlay = onToggleRemoteAudio,
                            onSeekAudio = onSeekAudio,
                            onCycleAudioSpeed = onCycleVoiceSpeed,
                            onTranscribeAudio = onTranscribeRemoteAudio,
                            onDownloadAndOpenDocument = onDownloadAndOpenDocument,
                            onDownloadEncryptedMedia = onDownloadEncryptedMedia
                        )
                    }
                    message.parsedType == MessageType.VOICE_NOTE && localMedia != null -> {
                        val active = playbackState.activeMediaId == localMedia.mediaId
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(min = 210.dp)) {
                            IconButton(onClick = { onToggleVoicePlay(localMedia) }) {
                                Icon(
                                    imageVector = if (active && playbackState.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (active && playbackState.playing) "Pause voice note" else "Play voice note",
                                    tint = textColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = textColor, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Voice note", style = MaterialTheme.typography.labelMedium, color = textColor)
                                }
                                if (active && playbackState.durationMs > 0) {
                                    LinearProgressIndicator(
                                        progress = { (playbackState.positionMs.toFloat() / playbackState.durationMs).coerceIn(0f, 1f) },
                                        color = textColor,
                                        trackColor = textColor.copy(alpha = 0.25f),
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    )
                                }
                                Text(DateFormatters.formatDuration(localMedia.durationSeconds), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                            }
                            TextButton(onClick = onCycleVoiceSpeed) {
                                Text("${playbackState.speed}x", color = textColor, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (aiEnabled) {
                            TextButton(onClick = { onTranscribeVoice(localMedia) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                Text("Transcribe with AI", color = textColor.copy(alpha = 0.9f), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    message.parsedType == MessageType.LOCAL_ATTACHMENT && localMedia != null -> {
                        if (localMedia.kind == "image") {
                            AsyncImage(
                                model = File(localMedia.localPath),
                                contentDescription = localMedia.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Text(localMedia.fileName, style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Description, contentDescription = "Document", tint = textColor, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(localMedia.fileName, style = MaterialTheme.typography.bodyMedium, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(DateFormatters.formatFileSize(localMedia.sizeBytes), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                                }
                            }
                        }
                    }
                    message.parsedType == MessageType.STICKER -> {
                        StickerBubbleContent(
                            stickerId = message.stickerId,
                            fallbackBody = message.body,
                            textColor = textColor
                        )
                    }
                    else -> {
                        RichLinkTextAndPreview(
                            body = message.body,
                            textColor = textColor,
                            onOpenUrl = { url ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            }
                        )
                    }
                }

                if (message.scheduledForMs != null && message.scheduledForMs > System.currentTimeMillis()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, contentDescription = null, tint = textColor.copy(alpha = 0.75f), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scheduled tag", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.75f))
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!message.deletedForEveryone) {
                        when {
                            message.e2eeStatus == E2eeDecryptionStatus.KEY_CHANGED -> {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = "Sender key changed",
                                    tint = if (isMine) textColor.copy(alpha = 0.85f) else nexaColors.danger,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            message.e2eeStatus == E2eeDecryptionStatus.FAILED -> {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = "Decryption failed",
                                    tint = if (isMine) textColor.copy(alpha = 0.85f) else nexaColors.danger,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            message.isEncrypted && message.e2eeStatus == E2eeDecryptionStatus.DECRYPTED -> {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = "End-to-end encrypted",
                                    tint = textColor.copy(alpha = 0.72f),
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            message.parsedType == MessageType.POLL -> {
                                Text("not E2EE", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.65f))
                            }
                            message.parsedType != MessageType.LOCAL_ATTACHMENT -> {
                                Text("unencrypted", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.65f))
                            }
                        }
                    }
                    if (message.pinned && !message.deletedForEveryone) {
                        Icon(Icons.Outlined.PushPin, contentDescription = "Pinned", tint = textColor.copy(alpha = 0.75f), modifier = Modifier.size(12.dp))
                    }
                    if (message.edited && !message.deletedForEveryone) {
                        Text("edited", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.72f))
                    }
                    Text(
                        text = DateFormatters.formatMessageTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.76f)
                    )
                    if (isMine && !message.deletedForEveryone) {
                        val otherCount = (memberCount - 1).coerceAtLeast(0)
                        val readOthers = message.readByUids.count { it != currentUserId }
                        val deliveredOthers = message.deliveredToUids.count { it != currentUserId }
                        val isPending = message.pendingWrite
                        val readComplete = otherCount > 0 && readOthers >= otherCount
                        val deliveredAny = otherCount > 0 && (deliveredOthers > 0 || readOthers > 0)
                        Icon(
                            imageVector = when {
                                isPending -> Icons.Outlined.Schedule
                                readComplete || deliveredAny -> Icons.Outlined.DoneAll
                                else -> Icons.Outlined.Check
                            },
                            contentDescription = when {
                                isPending -> "Sending"
                                readComplete -> if (isGroup) "Read by all" else "Read"
                                readOthers > 0 -> "Read by $readOthers of $otherCount"
                                deliveredAny -> if (isGroup) "Delivered to $deliveredOthers of $otherCount" else "Delivered"
                                else -> "Sent"
                            },
                            tint = if (!isPending && readComplete) nexaColors.info else textColor.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        if (message.reactions.isNotEmpty() && !message.deletedForEveryone) {
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                message.reactions.entries.forEach { (emoji, uids) ->
                    if (uids.isEmpty()) return@forEach
                    val reacted = currentUserId in uids
                    Surface(
                        onClick = { onToggleReaction(emoji) },
                        color = if (reacted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.border(
                            0.75.dp,
                            if (reacted) MaterialTheme.colorScheme.primary else nexaColors.hairline,
                            RoundedCornerShape(999.dp)
                        )
                    ) {
                        Text(
                            text = "$emoji ${uids.size}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StickerBubbleContent(
    stickerId: String?,
    fallbackBody: String,
    textColor: Color
) {
    val sticker = remember(stickerId) { NexaStickers.findById(stickerId) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = sticker?.emoji ?: fallbackBody.take(4),
            fontSize = 52.sp
        )
        Text(
            text = sticker?.label ?: fallbackBody,
            style = MaterialTheme.typography.labelMedium,
            color = textColor.copy(alpha = 0.9f)
        )
    }
}

@Composable
private fun RichLinkTextAndPreview(
    body: String,
    textColor: Color,
    onOpenUrl: (String) -> Unit
) {
    val links = remember(body) { LinkUtils.extractLinks(body) }
    if (links.isEmpty()) {
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor
        )
        return
    }
    val annotated = remember(body, links, textColor) {
        buildAnnotatedString {
            append(body)
            links.forEach { link ->
                addStyle(
                    style = SpanStyle(
                        color = textColor,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium
                    ),
                    start = link.startIndex,
                    end = link.endIndex.coerceAtMost(body.length)
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = annotated,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            modifier = Modifier.clickable { onOpenUrl(links.first().url) }
        )
        LinkPreviewCard(
            link = links.first(),
            textColor = textColor,
            onOpen = { onOpenUrl(links.first().url) }
        )
    }
}

@Composable
private fun LinkPreviewCard(
    link: DetectedLink,
    textColor: Color,
    onOpen: () -> Unit
) {
    Surface(
        color = textColor.copy(alpha = 0.12f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("link_preview_card_${link.category.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = when (link.category) {
                    LinkCategory.YOUTUBE -> Icons.Outlined.Videocam
                    else -> Icons.Outlined.Link
                },
                contentDescription = link.category.label,
                tint = textColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = LinkUtils.previewTitleFor(link),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = LinkUtils.previewSubtitleFor(link),
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.OpenInNew,
                contentDescription = "Open link",
                tint = textColor.copy(alpha = 0.8f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun PollBubbleContent(
    message: Message,
    currentUserId: String,
    textColor: Color,
    onVote: (Int) -> Unit
) {
    val options = message.pollOptions ?: emptyList()
    val votes = message.pollVotes ?: emptyMap()
    val totalVotes = votes.size
    val myVote = votes[currentUserId]?.toInt()
    val correctOpt = message.quizCorrectOption
    val isQuiz = correctOpt != null
    val revealed = isQuiz && myVote != null
    val nexaColors = LocalNexaColors.current

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.widthIn(min = 210.dp)) {
        if (isQuiz) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Quiz, contentDescription = "Quiz", tint = textColor, modifier = Modifier.size(14.dp))
                Text("Quiz", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = textColor.copy(alpha = 0.9f))
            }
        }
        Text(message.pollQuestion ?: message.body, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = textColor)
        options.forEachIndexed { idx, option ->
            val count = votes.values.count { it.toInt() == idx }
            val frac = if (totalVotes > 0) count.toFloat() / totalVotes else 0f
            val picked = myVote == idx
            val isCorrect = revealed && idx == correctOpt
            val isWrongPick = revealed && picked && idx != correctOpt
            val optionBg = when {
                isCorrect -> nexaColors.online.copy(alpha = 0.28f)
                isWrongPick -> nexaColors.danger.copy(alpha = 0.28f)
                picked -> textColor.copy(alpha = 0.24f)
                else -> textColor.copy(alpha = 0.12f)
            }
            Surface(
                onClick = { onVote(idx) },
                color = optionBg,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            if (isCorrect) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = "Correct", tint = textColor, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                            } else if (isWrongPick) {
                                Icon(Icons.Outlined.Cancel, contentDescription = "Incorrect", tint = textColor, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(option, style = MaterialTheme.typography.bodySmall, color = textColor, fontWeight = if (picked || isCorrect) FontWeight.Bold else FontWeight.Normal)
                        }
                        Text("$count", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.85f))
                    }
                    if (totalVotes > 0) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { frac },
                            color = textColor,
                            trackColor = textColor.copy(alpha = 0.2f),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }
        if (revealed && !message.quizExplanation.isNullOrBlank()) {
            Surface(
                color = textColor.copy(alpha = 0.12f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = message.quizExplanation,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.92f),
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
        Text(
            text = if (isQuiz && !revealed) "Tap an option to answer · $totalVotes answered"
            else "$totalVotes vote${if (totalVotes == 1) "" else "s"}",
            style = MaterialTheme.typography.labelSmall,
            color = textColor.copy(alpha = 0.75f)
        )
    }
}

@Composable
private fun PendingMessageBubble(
    pending: PendingMessageEntity,
    onRetry: () -> Unit,
    onDiscard: () -> Unit
) {
    val nexaColors = LocalNexaColors.current
    val isPermanent = pending.status == PendingMessageStatus.PERMANENT_FAILED
    val isFailed = pending.status == PendingMessageStatus.FAILED || isPermanent
    val isSending = pending.status == PendingMessageStatus.SENDING
    val containerColor = if (isFailed) nexaColors.danger.copy(alpha = 0.15f)
    else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val borderColor = if (isFailed) nexaColors.danger.copy(alpha = 0.5f)
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val statusColor = if (isFailed) nexaColors.danger else MaterialTheme.colorScheme.onSurfaceVariant
    val statusLabel = when {
        isFailed -> pending.failedReason ?: "Failed to send"
        isSending -> "Sending…"
        else -> pending.failedReason ?: "Queued offline"
    }
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            color = containerColor,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .widthIn(max = 300.dp)
                .border(0.75.dp, borderColor, RoundedCornerShape(16.dp))
                .testTag("pending_bubble_${pending.messageId}")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!pending.replyToPreview.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = pending.replyToPreview,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(pending.body, style = MaterialTheme.typography.bodyMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isFailed) Icons.Outlined.ErrorOutline else Icons.Outlined.Schedule,
                        contentDescription = statusLabel,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(statusLabel, style = MaterialTheme.typography.labelSmall, color = statusColor)
                }
                if (isFailed) {
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDiscard) { Text("Discard") }
                        if (!isPermanent) {
                            TextButton(onClick = onRetry) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
    }
}
