package com.example.nexa.navigation

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.UiState
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.datastore.AppPreferences
import com.example.nexa.core.datastore.AppearanceMode
import com.example.nexa.core.datastore.NotificationSound
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.core.design.NexaTheme
import com.example.nexa.core.media.MediaFileStager
import com.example.nexa.core.notifications.NexaNotificationHelper
import com.example.nexa.data.auth.authStateFlow
import com.example.nexa.data.auth.findActivity
import com.example.nexa.data.auth.signOut
import com.example.nexa.data.messaging.MessageDeliveryTracker
import com.example.nexa.data.messaging.PendingMessageSyncManager
import com.example.nexa.data.users.ProfileLoadResult
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.compareTimestamps
import com.google.firebase.Timestamp
import com.example.nexa.feature.assistant.AiAssistantScreen
import com.example.nexa.feature.assistant.AiAssistantViewModel
import com.example.nexa.feature.auth.AuthScreen
import com.example.nexa.feature.chats.ChatsScreen
import com.example.nexa.feature.chats.ChatsViewModel
import com.example.nexa.feature.communities.CommunitiesScreen
import com.example.nexa.feature.communities.CommunitiesViewModel
import com.example.nexa.feature.communities.CommunityDetailScreen
import com.example.nexa.feature.communities.CreateGroupScreen
import com.example.nexa.feature.updates.UpdatesScreen
import com.example.nexa.feature.conversation.ConversationScreen
import com.example.nexa.feature.conversation.ConversationViewModel
import com.example.nexa.feature.media.DocumentViewerScreen
import com.example.nexa.feature.media.MediaViewerScreen
import com.example.nexa.feature.media.SavedMessagesHubScreen
import com.example.nexa.feature.onboarding.OnboardingScreen
import com.example.nexa.feature.profile.ProfileSettingsScreen
import com.example.nexa.feature.profile.ProfileSetupScreen
import com.example.nexa.feature.search.GlobalSearchScreen
import com.example.nexa.feature.search.NewConversationScreen
import com.example.nexa.feature.settings.AboutNexaScreen
import com.example.nexa.feature.settings.AppearanceSettingsScreen
import com.example.nexa.feature.settings.BlockedUsersScreen
import com.example.nexa.feature.settings.NotificationSettingsScreen
import com.example.nexa.feature.settings.PrivacySettingsScreen
import com.example.nexa.feature.settings.SecurityAndDevicesScreen
import com.example.nexa.feature.settings.SettingsScreen
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class TopLevelDest(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TopLevelDests = listOf(
    TopLevelDest(NexaRoutes.CHATS, R.string.nav_chats, Icons.Filled.Forum, Icons.Outlined.Forum),
    TopLevelDest(NexaRoutes.UPDATES, R.string.nav_updates, Icons.Filled.AutoAwesomeMotion, Icons.Outlined.AutoAwesomeMotion),
    TopLevelDest(NexaRoutes.COMMUNITIES, R.string.nav_communities, Icons.Filled.Hub, Icons.Outlined.Hub),
    TopLevelDest(NexaRoutes.ASSISTANT, R.string.nav_assistant, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    TopLevelDest(NexaRoutes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
fun NexaApp(
    container: AppContainer,
    initialConversationId: String?,
    onConsumeInitialConversation: () -> Unit
) {
    val prefsOrNull by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = null)
    val prefs = prefsOrNull ?: AppPreferences()
    val scope = rememberCoroutineScope()

    NexaTheme(preferences = prefs) {
        val view = LocalView.current
        val isLight = prefs.appearance == AppearanceMode.LIGHT
        if (!view.isInEditMode) {
            SideEffect {
                val window = view.context.findActivity()?.window ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = isLight
                controller.isAppearanceLightNavigationBars = isLight
            }
        }

        if (prefsOrNull == null) {
            SplashLoadingView()
            return@NexaTheme
        }

        val currentUser by remember(container.auth) { container.auth.authStateFlow() }
            .collectAsStateWithLifecycle(initialValue = container.auth.currentUser)

        val signedIn = currentUser
        if (signedIn == null) {
            if (!prefs.onboardingSeen) {
                OnboardingScreen(
                    onFinished = { scope.launch { container.preferencesRepository.setOnboardingSeen(true) } }
                )
            } else {
                AuthScreen(onAuthSuccess = {})
            }
        } else {
            var retryNonce by remember(signedIn.uid) { mutableIntStateOf(0) }
            key(signedIn.uid, retryNonce) {
                AuthenticatedSession(
                    container = container,
                    firebaseUser = signedIn,
                    preferences = prefs,
                    onRetrySession = { retryNonce++ },
                    initialConversationId = initialConversationId,
                    onConsumeInitialConversation = onConsumeInitialConversation
                )
            }
        }
    }
}

@Composable
private fun SplashLoadingView() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Image(
                painter = painterResource(id = R.drawable.img_nexa_icon_1797600459458),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(24.dp))
            )
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
        }
    }
}

@Composable
private fun AuthenticatedSession(
    container: AppContainer,
    firebaseUser: FirebaseUser,
    preferences: AppPreferences,
    onRetrySession: () -> Unit,
    initialConversationId: String?,
    onConsumeInitialConversation: () -> Unit
) {
    val uid = firebaseUser.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val sessionVm: SessionViewModel = viewModel(
        key = "session_$uid",
        factory = viewModelFactory { initializer { SessionViewModel(container, uid) } }
    )
    val profileState by sessionVm.publicProfile.collectAsStateWithLifecycle()

    suspend fun performSignOutCleanup() {
        withContext(NonCancellable) {
            runCatching { sessionVm.markOfflineBeforeSignOut() }
            withContext(Dispatchers.IO) {
                runCatching { container.mediaUploadManager.pauseAllForUser(uid) }
                runCatching { container.mediaDownloader.clearSharedCache() }
                runCatching { MediaFileStager.clearCameraCaptures(context) }
                runCatching { container.e2eeManager.clearMemoryCache() }
            }
        }
    }

    when (val p = profileState) {
        is ProfileLoadResult.Loading -> SplashLoadingView()
        is ProfileLoadResult.Missing -> {
            ProfileSetupScreen(
                uid = uid,
                initialDisplayName = firebaseUser.displayName,
                initialEmail = firebaseUser.email,
                initialPhotoUrl = firebaseUser.photoUrl?.toString(),
                userRepository = container.userRepository,
                onProfileCreated = {}
            )
        }
        is ProfileLoadResult.Error -> {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    NexaEmptyState(
                        title = "Couldn't load your profile",
                        subtitle = p.message,
                        icon = Icons.Outlined.ErrorOutline,
                        actionLabel = stringResource(R.string.action_retry),
                        onAction = onRetrySession
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        signOut(
                            credentialManager,
                            scope,
                            beforeSignOut = { performSignOutCleanup() }
                        )
                    }) { Text("Sign out") }
                }
            }
        }
        is ProfileLoadResult.Present -> {
            MainAppShell(
                container = container,
                sessionVm = sessionVm,
                currentUser = p.publicUser,
                preferences = preferences,
                initialConversationId = initialConversationId,
                onConsumeInitialConversation = onConsumeInitialConversation,
                onSignOut = {
                    signOut(
                        credentialManager,
                        scope,
                        beforeSignOut = { performSignOutCleanup() }
                    )
                },
                onDeleteAccount = {
                    withContext(NonCancellable) {
                        val res = container.userRepository.deleteAccountAndOwnedData(p.publicUser.usernameLower)
                        if (res.isSuccess) {
                            withContext(Dispatchers.IO) {
                                runCatching { container.e2eeManager.wipeAllForUser(uid) }
                                runCatching { container.mediaUploadManager.cancelAllForUser(uid) }
                                runCatching {
                                    container.localDatabase.localMediaDao().getAllForUser(uid).forEach { item ->
                                        runCatching { File(item.localPath).delete() }
                                    }
                                }
                                runCatching { container.localDatabase.localMediaDao().deleteAllForUser(uid) }
                                runCatching { container.localDatabase.draftDao().deleteAllForUser(uid) }
                                runCatching { container.localDatabase.pendingMessageDao().deleteAllForUser(uid) }
                                runCatching { container.mediaDownloader.clearSharedCache() }
                                runCatching { MediaFileStager.clearCameraCaptures(context) }
                            }
                            signOut(credentialManager, scope)
                        }
                        res
                    }
                }
            )
        }
    }
}

@Composable
private fun MainAppShell(
    container: AppContainer,
    sessionVm: SessionViewModel,
    currentUser: PublicUser,
    preferences: AppPreferences,
    initialConversationId: String?,
    onConsumeInitialConversation: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: suspend () -> Result<Unit>
) {
    val uid = currentUser.effectiveUid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val latestDisplayName by rememberUpdatedState(currentUser.displayName)

    val syncManager = remember(uid) {
        PendingMessageSyncManager(
            uid = uid,
            senderNameProvider = { latestDisplayName },
            gateway = container.messagingRepository,
            pendingDao = container.localDatabase.pendingMessageDao(),
            connectivity = container.networkMonitor,
            scope = scope
        )
    }
    val deliveryTracker = remember(uid) {
        MessageDeliveryTracker(
            uid = uid,
            gateway = container.messagingRepository,
            connectivity = container.networkMonitor,
            scope = scope
        )
    }
    DisposableEffect(syncManager, deliveryTracker) {
        syncManager.start()
        deliveryTracker.start()
        onDispose {
            syncManager.stop()
            deliveryTracker.stop()
        }
    }

    val chatsVm: ChatsViewModel = viewModel(
        key = "chats_$uid",
        factory = viewModelFactory { initializer { ChatsViewModel(container, uid) } }
    )
    val communitiesVm: CommunitiesViewModel = viewModel(
        key = "communities_$uid",
        factory = viewModelFactory { initializer { CommunitiesViewModel(container, uid) } }
    )
    val aiVm: AiAssistantViewModel = viewModel(
        key = "ai_$uid",
        factory = viewModelFactory { initializer { AiAssistantViewModel(container.aiRepository) } }
    )

    val privateProfile by sessionVm.privateProfile.collectAsStateWithLifecycle()
    val blocks by sessionVm.blocks.collectAsStateWithLifecycle()
    val contacts by sessionVm.contacts.collectAsStateWithLifecycle()
    val statuses by sessionVm.statuses.collectAsStateWithLifecycle()
    val peerPresence by sessionVm.peerPresence.collectAsStateWithLifecycle()
    val connectionState by sessionVm.connectionState.collectAsStateWithLifecycle()
    val isOnline by sessionVm.isOnline.collectAsStateWithLifecycle()
    val userCache by sessionVm.userCache.collectAsStateWithLifecycle()
    val conversationsState by chatsVm.conversationsState.collectAsStateWithLifecycle()
    val communitiesState by communitiesVm.communitiesState.collectAsStateWithLifecycle()
    val bookmarks by remember(uid) {
        container.userRepository.observeBookmarks(uid)
            .catch { unwrapFirestoreErrorOrRethrow(it); emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val conversationRows = (conversationsState as? UiState.Success)?.data ?: emptyList()
    val allConversations = remember(conversationRows) { conversationRows.map { it.conversation } }
    val communities = (communitiesState as? UiState.Success)?.data ?: emptyList()
    val blockedUids = remember(blocks) { blocks.map { it.blockedUid }.toSet() }
    val contactUids = remember(contacts) { contacts.map { it.contactUid }.toSet() }
    val unreadChatsCount = remember(conversationRows) {
        conversationRows.count { it.pref?.archived != true && chatsVm.isRowUnread(it) }
    }
    LaunchedEffect(uid) {
        container.e2eeManager.ensureIdentityReady(uid)
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showNavChrome = currentRoute in NexaRoutes.topLevelRoutes
    val activeConversationId = if (currentRoute == NexaRoutes.CONVERSATION) {
        backStackEntry?.arguments?.getString("conversationId")?.let(Uri::decode)
    } else null

    // Handle deep link from local notification tap
    LaunchedEffect(initialConversationId) {
        val target = initialConversationId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        navController.navigate(NexaRoutes.conversation(target)) { launchSingleTop = true }
        onConsumeInitialConversation()
    }

    LaunchedEffect(isOnline, uid) {
        if (isOnline) {
            container.mediaUploadManager.requeuePendingForUser(uid)
        }
    }

    // Fire in-app Android notification when a newer incoming message arrives
    val lastNotifiedAt = remember(uid) { mutableStateMapOf<String, Timestamp?>() }
    var notificationSeeded by remember(uid) { mutableStateOf(false) }
    LaunchedEffect(conversationRows, blockedUids) {
        if (!notificationSeeded) {
            conversationRows.forEach { row ->
                lastNotifiedAt[row.conversation.id] = row.conversation.lastMessageAt
            }
            if (conversationsState is UiState.Success) notificationSeeded = true
            return@LaunchedEffect
        }
        if (!preferences.notificationsEnabled) return@LaunchedEffect
        conversationRows.forEach { row ->
            val conv = row.conversation
            val ts = conv.lastMessageAt ?: return@forEach
            val prev = lastNotifiedAt[conv.id]
            if (compareTimestamps(ts, prev) > 0) {
                lastNotifiedAt[conv.id] = ts
                val isIncoming = conv.lastMessageSenderId.isNotBlank() && conv.lastMessageSenderId != uid
                val notMuted = row.pref?.muted != true
                val notOpen = activeConversationId != conv.id
                val notBlocked = (conv.otherMemberUid(uid)?.let { it !in blockedUids } ?: true) &&
                    conv.lastMessageSenderId !in blockedUids
                if (isIncoming && notMuted && notOpen && notBlocked) {
                    val label = when (conv.parsedType) {
                        ConversationType.GROUP -> conv.title.ifBlank { "Group" }
                        ConversationType.DIRECT -> conv.otherMemberUid(uid)?.let { userCache[it]?.displayName } ?: "New message"
                        ConversationType.SAVED -> "Saved Messages"
                    }
                    NexaNotificationHelper.notifyMessage(
                        context = context,
                        conversationId = conv.id,
                        title = label,
                        preview = conv.lastMessageText,
                        isGroup = conv.parsedType == ConversationType.GROUP,
                        showPreview = preferences.showMessagePreviews,
                        silent = preferences.notificationSound == NotificationSound.SILENT
                    )
                }
            }
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showNavChrome && useRail) {
                NavigationRail(modifier = Modifier.fillMaxHeight()) {
                    Spacer(Modifier.height(12.dp))
                    TopLevelDests.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = {
                                NavIconWithBadge(
                                    icon = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes),
                                    count = if (dest.route == NexaRoutes.CHATS) unreadChatsCount else 0
                                )
                            },
                            label = { Text(stringResource(dest.labelRes)) },
                            modifier = Modifier.testTag("nav_${dest.route}")
                        )
                    }
                }
                VerticalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
            }

            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showNavChrome && !useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            TopLevelDests.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        NavIconWithBadge(
                                            icon = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                            count = if (dest.route == NexaRoutes.CHATS) unreadChatsCount else 0
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) { outerPadding ->
                NexaNavHost(
                    navController = navController,
                    container = container,
                    syncManager = syncManager,
                    sessionVm = sessionVm,
                    chatsVm = chatsVm,
                    communitiesVm = communitiesVm,
                    aiVm = aiVm,
                    currentUser = currentUser,
                    privateProfile = privateProfile,
                    preferences = preferences,
                    isOnline = isOnline,
                    connectionState = connectionState,
                    userCache = userCache,
                    peerPresence = peerPresence,
                    blockedUids = blockedUids,
                    contactUids = contactUids,
                    blocks = blocks,
                    statuses = statuses,
                    allConversations = allConversations,
                    communities = communities,
                    bookmarks = bookmarks,
                    onSignOut = onSignOut,
                    onDeleteAccount = onDeleteAccount,
                    onSetAiEnabled = { enabled -> scope.launch { container.preferencesRepository.setAiEnabled(enabled) } },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(outerPadding)
                        .consumeWindowInsets(outerPadding)
                )
            }
        }
    }
}

@Composable
private fun NavIconWithBadge(icon: ImageVector, contentDescription: String, count: Int) {
    if (count > 0) {
        BadgedBox(badge = { Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
            Icon(icon, contentDescription = contentDescription)
        }
    } else {
        Icon(icon, contentDescription = contentDescription)
    }
}

@Composable
private fun NexaNavHost(
    navController: NavHostController,
    container: AppContainer,
    syncManager: PendingMessageSyncManager,
    sessionVm: SessionViewModel,
    chatsVm: ChatsViewModel,
    communitiesVm: CommunitiesViewModel,
    aiVm: AiAssistantViewModel,
    currentUser: PublicUser,
    privateProfile: com.example.nexa.domain.model.PrivateUser?,
    preferences: AppPreferences,
    isOnline: Boolean,
    connectionState: com.example.nexa.core.presence.ConnectionState,
    userCache: Map<String, PublicUser>,
    peerPresence: Map<String, com.example.nexa.core.presence.AggregatedPresence>,
    blockedUids: Set<String>,
    contactUids: Set<String>,
    blocks: List<com.example.nexa.domain.model.BlockRecord>,
    statuses: List<com.example.nexa.domain.model.StatusUpdate>,
    allConversations: List<com.example.nexa.domain.model.Conversation>,
    communities: List<com.example.nexa.domain.model.Community>,
    bookmarks: List<com.example.nexa.domain.model.BookmarkRecord>,
    onSignOut: () -> Unit,
    onDeleteAccount: suspend () -> Result<Unit>,
    onSetAiEnabled: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val uid = currentUser.effectiveUid

    NavHost(navController = navController, startDestination = NexaRoutes.CHATS, modifier = modifier) {
        composable(NexaRoutes.CHATS) {
            ChatsScreen(
                viewModel = chatsVm,
                currentUser = currentUser,
                userCache = userCache,
                peerPresence = peerPresence,
                blockedUids = blockedUids,
                contactUids = contactUids,
                isOnline = isOnline,
                connectionState = connectionState,
                chatFolders = preferences.chatFolders,
                preferencesRepository = container.preferencesRepository,
                onEnsureUsersLoaded = sessionVm::ensureUsersLoaded,
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) },
                onOpenNewConversation = { navController.navigate(NexaRoutes.NEW_CONVERSATION) },
                onOpenGlobalSearch = { navController.navigate(NexaRoutes.GLOBAL_SEARCH) },
                onOpenSavedMessages = { navController.navigate(NexaRoutes.SAVED_HUB) },
                onOpenProfile = { navController.navigate(NexaRoutes.PROFILE_SETTINGS) }
            )
        }
        composable(NexaRoutes.UPDATES) {
            UpdatesScreen(
                container = container,
                currentUser = currentUser,
                statuses = statuses,
                conversations = allConversations,
                contactUids = contactUids,
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) }
            )
        }
        composable(NexaRoutes.COMMUNITIES) {
            CommunitiesScreen(
                viewModel = communitiesVm,
                groups = allConversations,
                onOpenCommunity = { id -> navController.navigate(NexaRoutes.communityDetail(id)) },
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) },
                onCreateGroup = { cid -> navController.navigate(NexaRoutes.createGroup(cid)) }
            )
        }
        composable(NexaRoutes.ASSISTANT) {
            AiAssistantScreen(
                viewModel = aiVm,
                aiEnabled = preferences.aiEnabled,
                onSetAiEnabled = onSetAiEnabled
            )
        }
        composable(NexaRoutes.SETTINGS) {
            SettingsScreen(
                currentUser = currentUser,
                preferences = preferences,
                preferencesRepository = container.preferencesRepository,
                onOpenProfile = { navController.navigate(NexaRoutes.PROFILE_SETTINGS) },
                onOpenAppearance = { navController.navigate(NexaRoutes.APPEARANCE_SETTINGS) },
                onOpenPrivacy = { navController.navigate(NexaRoutes.PRIVACY_SETTINGS) },
                onOpenSecurity = { navController.navigate(NexaRoutes.SECURITY_SETTINGS) },
                onOpenNotifications = { navController.navigate(NexaRoutes.NOTIFICATION_SETTINGS) },
                onOpenBlocked = { navController.navigate(NexaRoutes.BLOCKED_USERS) },
                onOpenSavedHub = { navController.navigate(NexaRoutes.SAVED_HUB) },
                onOpenAbout = { navController.navigate(NexaRoutes.ABOUT) },
                onSignOut = onSignOut,
                onDeleteAccount = onDeleteAccount
            )
        }
        composable(NexaRoutes.NEW_CONVERSATION) {
            NewConversationScreen(
                container = container,
                currentUser = currentUser,
                onCacheUser = sessionVm::putCachedUser,
                onOpenConversation = { id ->
                    navController.popBackStack()
                    navController.navigate(NexaRoutes.conversation(id))
                },
                onCreateGroup = { navController.navigate(NexaRoutes.createGroup(null)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.GLOBAL_SEARCH) {
            GlobalSearchScreen(
                container = container,
                currentUserId = uid,
                conversations = allConversations,
                bookmarks = bookmarks,
                userCache = userCache,
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.SAVED_HUB) {
            SavedMessagesHubScreen(
                container = container,
                currentUserId = uid,
                bookmarks = bookmarks,
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) },
                onOpenMediaViewer = { mid -> navController.navigate(NexaRoutes.mediaViewer(mid)) },
                onOpenDocumentViewer = { mid -> navController.navigate(NexaRoutes.documentViewer(mid)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NexaRoutes.CONVERSATION,
            arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
        ) { entry ->
            val convId = entry.arguments?.getString("conversationId")?.let(Uri::decode).orEmpty()
            val convVm: ConversationViewModel = viewModel(
                key = "conv_${uid}_$convId",
                factory = viewModelFactory {
                    initializer { ConversationViewModel(container, uid, convId, currentUser.displayName, syncManager) }
                }
            )
            ConversationScreen(
                viewModel = convVm,
                currentUser = currentUser,
                privateProfile = privateProfile,
                aiEnabled = preferences.aiEnabled,
                isOnline = isOnline,
                connectionState = connectionState,
                userCache = userCache,
                peerPresence = peerPresence,
                blockedUids = blockedUids,
                contactUids = contactUids,
                allConversations = allConversations,
                onEnsureUsersLoaded = sessionVm::ensureUsersLoaded,
                onCacheUser = sessionVm::putCachedUser,
                onOpenSavedHub = { navController.navigate(NexaRoutes.SAVED_HUB) },
                onOpenMediaViewer = { mid -> navController.navigate(NexaRoutes.mediaViewer(mid)) },
                onOpenDocumentViewer = { mid -> navController.navigate(NexaRoutes.documentViewer(mid)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NexaRoutes.CREATE_GROUP,
            arguments = listOf(navArgument("communityId") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { entry ->
            val cid = entry.arguments?.getString("communityId")?.let(Uri::decode)
            CreateGroupScreen(
                container = container,
                currentUser = currentUser,
                communityId = cid,
                onCacheUser = sessionVm::putCachedUser,
                onGroupCreated = { convId ->
                    navController.popBackStack()
                    navController.navigate(NexaRoutes.conversation(convId))
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NexaRoutes.COMMUNITY_DETAIL,
            arguments = listOf(navArgument("communityId") { type = NavType.StringType })
        ) { entry ->
            val cid = entry.arguments?.getString("communityId")?.let(Uri::decode).orEmpty()
            CommunityDetailScreen(
                community = communities.firstOrNull { it.id == cid },
                currentUserId = uid,
                allGroups = allConversations,
                viewModel = communitiesVm,
                onOpenConversation = { id -> navController.navigate(NexaRoutes.conversation(id)) },
                onCreateGroupInCommunity = { id -> navController.navigate(NexaRoutes.createGroup(id)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NexaRoutes.MEDIA_VIEWER,
            arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
        ) { entry ->
            val mid = entry.arguments?.getString("mediaId")?.let(Uri::decode).orEmpty()
            MediaViewerScreen(container = container, currentUserId = uid, mediaId = mid, onBack = { navController.popBackStack() })
        }
        composable(
            route = NexaRoutes.DOCUMENT_VIEWER,
            arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
        ) { entry ->
            val mid = entry.arguments?.getString("mediaId")?.let(Uri::decode).orEmpty()
            DocumentViewerScreen(container = container, currentUserId = uid, mediaId = mid, onBack = { navController.popBackStack() })
        }
        composable(NexaRoutes.PROFILE_SETTINGS) {
            ProfileSettingsScreen(
                currentUser = currentUser,
                privateEmail = privateProfile?.email,
                userRepository = container.userRepository,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.APPEARANCE_SETTINGS) {
            AppearanceSettingsScreen(
                preferences = preferences,
                preferencesRepository = container.preferencesRepository,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.PRIVACY_SETTINGS) {
            PrivacySettingsScreen(
                publicUser = currentUser,
                privateUser = privateProfile,
                userRepository = container.userRepository,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.SECURITY_SETTINGS) {
            SecurityAndDevicesScreen(
                currentUserId = uid,
                currentDeviceId = preferences.deviceId,
                appLockEnabled = preferences.appLockEnabled,
                preferencesRepository = container.preferencesRepository,
                userRepository = container.userRepository,
                e2eeManager = container.e2eeManager,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.NOTIFICATION_SETTINGS) {
            NotificationSettingsScreen(
                preferences = preferences,
                preferencesRepository = container.preferencesRepository,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.BLOCKED_USERS) {
            BlockedUsersScreen(
                blocks = blocks,
                userRepository = container.userRepository,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NexaRoutes.ABOUT) {
            AboutNexaScreen(onBack = { navController.popBackStack() })
        }
    }
}
