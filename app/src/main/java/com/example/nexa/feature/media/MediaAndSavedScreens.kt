package com.example.nexa.feature.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.core.media.VoicePlayerManager
import com.example.nexa.domain.model.BookmarkRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedMessagesHubScreen(
    container: AppContainer,
    currentUserId: String,
    bookmarks: List<BookmarkRecord>,
    onOpenConversation: (String) -> Unit,
    onOpenMediaViewer: (String) -> Unit,
    onOpenDocumentViewer: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tabIndex by remember { mutableIntStateOf(0) }
    val localMedia by container.localDatabase.localMediaDao()
        .observeAllForUser(currentUserId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val voicePlayer = remember { VoicePlayerManager() }
    val playback by voicePlayer.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { voicePlayer.stop() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved & Vault") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("saved_hub_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Saved Messages chat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Open your personal self-chat for cloud notes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                container.messagingRepository.getOrCreateSavedConversation()
                                    .onSuccess(onOpenConversation)
                            }
                        },
                        modifier = Modifier.testTag("open_saved_self_chat_button")
                    ) { Text("Open") }
                }
            }

            TabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Bookmarks (${bookmarks.size})") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Local Vault (${localMedia.size})") })
            }

            if (tabIndex == 0) {
                if (bookmarks.isEmpty()) {
                    NexaEmptyState(
                        title = "No bookmarks yet",
                        subtitle = "Long-press any message in a conversation and choose Bookmark to keep it here.",
                        icon = Icons.Outlined.BookmarkBorder,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(bookmarks, key = { it.id }) { bm ->
                            ListItem(
                                headlineContent = { Text(bm.senderName, fontWeight = FontWeight.SemiBold) },
                                supportingContent = { Text(bm.body, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                                trailingContent = {
                                    IconButton(onClick = { scope.launch { container.userRepository.removeBookmark(bm.id) } }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove bookmark")
                                    }
                                },
                                modifier = Modifier.clickable { onOpenConversation(bm.conversationId) }
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.storage_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
                if (localMedia.isEmpty()) {
                    NexaEmptyState(
                        title = "Local vault is empty",
                        subtitle = "Photos, documents, and voice notes you save stay privately inside Nexa's app storage.",
                        icon = Icons.Outlined.Folder,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                        items(localMedia, key = { it.mediaId }) { item ->
                            val isPlaying = playback.activeMediaId == item.mediaId && playback.playing
                            ListItem(
                                leadingContent = {
                                    when (item.kind) {
                                        "image" -> AsyncImage(
                                            model = File(item.localPath),
                                            contentDescription = item.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                        "voice" -> Icon(Icons.Outlined.GraphicEq, contentDescription = "Voice", tint = MaterialTheme.colorScheme.primary)
                                        else -> Icon(Icons.Outlined.Description, contentDescription = "Document", tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                                headlineContent = { Text(item.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        if (item.kind == "voice") "${DateFormatters.formatDuration(item.durationSeconds)} · ${DateFormatters.formatFileSize(item.sizeBytes)}"
                                        else "${item.mimeType} · ${DateFormatters.formatFileSize(item.sizeBytes)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                trailingContent = {
                                    Row {
                                        if (item.kind == "voice") {
                                            IconButton(onClick = { voicePlayer.togglePlay(item.mediaId, item.localPath) }) {
                                                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (isPlaying) "Pause" else "Play")
                                            }
                                        }
                                        IconButton(onClick = {
                                            scope.launch {
                                                withContext(Dispatchers.IO) { runCatching { File(item.localPath).delete() } }
                                                container.localDatabase.localMediaDao().deleteByIdForUser(currentUserId, item.mediaId)
                                            }
                                        }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete file")
                                        }
                                    }
                                },
                                modifier = Modifier.clickable {
                                    when (item.kind) {
                                        "image" -> onOpenMediaViewer(item.mediaId)
                                        "voice" -> voicePlayer.togglePlay(item.mediaId, item.localPath)
                                        else -> onOpenDocumentViewer(item.mediaId)
                                    }
                                }
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = LocalNexaColors.current.hairline)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    container: AppContainer,
    currentUserId: String,
    mediaId: String,
    onBack: () -> Unit
) {
    var entity by remember { mutableStateOf<LocalMediaEntity?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(currentUserId, mediaId) {
        entity = container.localDatabase.localMediaDao().getByIdForUser(currentUserId, mediaId)
    }

    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + offsetChange else Offset.Zero
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(entity?.fileName ?: "Media", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("media_viewer_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val item = entity
            val file = item?.let { File(it.localPath) }
            if (file != null && file.exists()) {
                AsyncImage(
                    model = file,
                    contentDescription = item.fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(state)
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                )
            } else {
                NexaEmptyState(
                    title = "Media unavailable",
                    subtitle = "This local file could not be found on this device.",
                    icon = Icons.Outlined.Image
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    container: AppContainer,
    currentUserId: String,
    mediaId: String,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var entity by remember { mutableStateOf<LocalMediaEntity?>(null) }
    var textPreview by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentUserId, mediaId) {
        val loaded = container.localDatabase.localMediaDao().getByIdForUser(currentUserId, mediaId)
        entity = loaded
        if (loaded != null && loaded.mimeType.startsWith("text/") && loaded.sizeBytes <= 256 * 1024) {
            textPreview = withContext(Dispatchers.IO) {
                runCatching { File(loaded.localPath).readText(Charsets.UTF_8).take(16_000) }.getOrNull()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entity?.fileName ?: "Document", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("doc_viewer_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    entity?.let { item ->
                        IconButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { File(item.localPath).delete() } }
                                container.localDatabase.localMediaDao().deleteByIdForUser(currentUserId, item.mediaId)
                                onBack()
                            }
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete document")
                        }
                    }
                }
            )
        }
    ) { padding ->
        val item = entity
        if (item == null) {
            NexaEmptyState(
                title = "Document not found",
                subtitle = "This local file is no longer in your vault.",
                icon = Icons.Outlined.Description,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.fileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Type: ${item.mimeType}", style = MaterialTheme.typography.bodySmall)
                        Text("Size: ${DateFormatters.formatFileSize(item.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (textPreview != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(textPreview.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp))
                    }
                } else {
                    Text(
                        text = "Binary preview is not available in-app for ${item.mimeType}. This validated file is kept privately in Nexa's app storage.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
