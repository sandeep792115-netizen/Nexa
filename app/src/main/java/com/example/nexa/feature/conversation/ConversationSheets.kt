package com.example.nexa.feature.conversation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.LocalMediaEntity
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaAvatar
import com.example.nexa.core.design.StatusPill
import com.example.nexa.core.media.RecordedVoiceNote
import com.example.nexa.core.media.VoicePlayerManager
import com.example.nexa.core.media.VoiceRecorderManager
import com.example.nexa.domain.model.Conversation
import com.example.nexa.domain.model.JoinRequest
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.MessageType
import com.example.nexa.domain.model.PublicUser
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.example.nexa.core.common.LinkUtils
import com.example.nexa.core.common.NexaStickers
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.presence.ResolvedUserPresence
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.example.nexa.core.common.LinkUtils
import com.example.nexa.core.common.NexaStickers
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.presence.ResolvedUserPresence
import kotlinx.coroutines.delay
import java.io.File

private val QuickReactions = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionsSheet(
    message: Message,
    isMine: Boolean,
    aiEnabled: Boolean,
    canPin: Boolean = true,
    memberUids: List<String> = emptyList(),
    userCache: Map<String, PublicUser> = emptyMap(),
    currentUserId: String = "",
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onShowHistory: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    onForward: () -> Unit,
    onTogglePin: () -> Unit,
    onBookmark: () -> Unit,
    onSelectMultiple: () -> Unit,
    onAiTask: (AiChatTask) -> Unit,
    onReport: () -> Unit
) {
    val nexaColors = LocalNexaColors.current
    var showAiSubmenu by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                QuickReactions.forEach { emoji ->
                    IconButton(onClick = { onReact(emoji) }) {
                        Text(emoji, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            if (isMine && !message.deletedForEveryone) {
                val others = memberUids.filter { it != currentUserId }.distinct()
                val deliveredOthers = message.deliveredToUids.filter { it != currentUserId }.distinct()
                val readOthers = message.readByUids.filter { it != currentUserId }.distinct()
                val summary = when {
                    message.pendingWrite -> "Status: Sending…"
                    others.size <= 1 -> when {
                        readOthers.isNotEmpty() -> "Status: Read"
                        deliveredOthers.isNotEmpty() -> "Status: Delivered"
                        else -> "Status: Sent"
                    }
                    else -> {
                        val readerNames = readOthers.take(3).mapNotNull { userCache[it]?.displayName }
                        val readSuffix = if (readerNames.isNotEmpty()) " (${readerNames.joinToString(", ")}${if (readOthers.size > 3) " +${readOthers.size - 3}" else ""})" else ""
                        "Delivered to ${deliveredOthers.size}/${others.size} · Read by ${readOthers.size}/${others.size}$readSuffix"
                    }
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            HorizontalDivider(color = nexaColors.hairline)

            ListItem(
                headlineContent = { Text("Reply") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onReply)
            )
            if (message.body.isNotBlank()) {
                ListItem(
                    headlineContent = { Text("Copy text") },
                    leadingContent = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onCopy)
                )
            }
            if (isMine && message.parsedType == MessageType.TEXT && message.e2eeStatus != "failed") {
                ListItem(
                    headlineContent = { Text("Edit message") },
                    leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onEdit)
                )
            }
            if (message.edited && !message.editedHistory.isNullOrEmpty()) {
                ListItem(
                    headlineContent = { Text("View edit history") },
                    leadingContent = { Icon(Icons.Outlined.History, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onShowHistory)
                )
            }
            if (message.e2eeStatus != "failed") {
                ListItem(
                    headlineContent = { Text("Forward") },
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.Forward, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onForward)
                )
            }
            if (canPin) {
                ListItem(
                    headlineContent = { Text(if (message.pinned) "Unpin message" else "Pin message") },
                    leadingContent = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onTogglePin)
                )
            }
            ListItem(
                headlineContent = { Text("Bookmark") },
                leadingContent = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onBookmark)
            )
            ListItem(
                headlineContent = { Text("Select multiple") },
                leadingContent = { Icon(Icons.Outlined.CheckBox, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onSelectMultiple)
            )
            if (aiEnabled && message.parsedType == MessageType.TEXT && message.body.isNotBlank()) {
                ListItem(
                    headlineContent = { Text("AI assist on this message") },
                    leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable { showAiSubmenu = !showAiSubmenu }
                )
                if (showAiSubmenu) {
                    listOf(
                        AiChatTask.TRANSLATE,
                        AiChatTask.GRAMMAR,
                        AiChatTask.REWRITE_FRIENDLY,
                        AiChatTask.REWRITE_PRO,
                        AiChatTask.REWRITE_SHORT
                    ).forEach { task ->
                        ListItem(
                            headlineContent = { Text("• ${task.label}", style = MaterialTheme.typography.bodyMedium) },
                            modifier = Modifier.padding(start = 32.dp).clickable { onAiTask(task) }
                        )
                    }
                }
            }
            ListItem(
                headlineContent = { Text("Delete for me") },
                leadingContent = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onDeleteForMe)
            )
            if (isMine) {
                ListItem(
                    headlineContent = { Text("Delete for everyone", color = nexaColors.danger) },
                    leadingContent = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = nexaColors.danger) },
                    modifier = Modifier.clickable(onClick = onDeleteForEveryone)
                )
            } else {
                ListItem(
                    headlineContent = { Text("Report message", color = nexaColors.danger) },
                    leadingContent = { Icon(Icons.Outlined.Report, contentDescription = null, tint = nexaColors.danger) },
                    modifier = Modifier.clickable(onClick = onReport)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceRecorderSheet(
    ownerUid: String,
    isSavedChat: Boolean,
    aiEnabled: Boolean,
    onDismiss: () -> Unit,
    onSendVoice: (RecordedVoiceNote) -> Unit,
    onSaveLocal: (LocalMediaEntity, Boolean) -> Unit,
    onTranscribe: (File, String) -> Unit,
    onActivityChanged: (LiveActivity) -> Unit = {}
) {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorderManager(context) }
    val previewPlayer = remember { VoicePlayerManager(context.applicationContext) }
    val previewState by previewPlayer.state.collectAsStateWithLifecycle()
    var hasPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var recording by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var recorded by remember { mutableStateOf<RecordedVoiceNote?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val bars = remember { mutableStateListOf<Float>() }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
        if (!granted) errorText = "Microphone permission is required to record voice messages."
    }

    DisposableEffect(Unit) {
        onDispose {
            onActivityChanged(LiveActivity.IDLE)
            previewPlayer.stop()
            recorder.stopAndDiscard()
        }
    }

    LaunchedEffect(recording, paused) {
        onActivityChanged(if (recording && !paused) LiveActivity.RECORDING_VOICE else LiveActivity.IDLE)
        while (recording && !paused) {
            delay(120L)
            elapsed = recorder.elapsedSeconds()
            bars.add(recorder.readAmplitudeNormalized())
            if (bars.size > 40) bars.removeAt(0)
            if (elapsed >= Validators.MAX_VOICE_DURATION_SEC) {
                recording = false
                paused = false
                recorder.stopAndSave()
                    .onSuccess { recorded = it }
                    .onFailure { errorText = it.message ?: "Recording failed." }
            }
        }
    }

    LaunchedEffect(previewState.playing) {
        while (previewState.playing) {
            delay(200L)
            previewPlayer.refreshProgress()
        }
    }

    ModalBottomSheet(onDismissRequest = {
        previewPlayer.stop()
        recorder.stopAndDiscard()
        recorded?.let { runCatching { it.file.delete() } }
        onDismiss()
    }) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Voice message", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Recorded at 96 kbps AAC (up to 5:00). Send directly in chat via Cloud Storage or save privately to your local vault.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = DateFormatters.formatDuration(recorded?.durationSeconds ?: elapsed),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )

            val waveColor = MaterialTheme.colorScheme.primary
            Canvas(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                val count = 40
                val gap = 4.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                val startIdx = (count - bars.size).coerceAtLeast(0)
                for (i in 0 until count) {
                    val amp = if (i >= startIdx) bars[i - startIdx] else 0.08f
                    val h = (size.height * amp).coerceAtLeast(6f)
                    val x = i * (barW + gap)
                    drawRoundRect(
                        color = waveColor.copy(alpha = if (recording && !paused) 0.95f else 0.4f),
                        topLeft = Offset(x, (size.height - h) / 2f),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }

            if (paused) {
                Text("Paused", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }

            if (errorText != null) {
                Text(errorText.orEmpty(), style = MaterialTheme.typography.bodySmall, color = LocalNexaColors.current.danger)
            }

            val done = recorded
            if (done != null) {
                val isPlaying = previewState.activeMediaId == done.mediaId && previewState.playing
                val frac = if (previewState.activeMediaId == done.mediaId && previewState.durationMs > 0) {
                    (previewState.positionMs.toFloat() / previewState.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { previewPlayer.togglePlay(done.mediaId, done.file.absolutePath) },
                            modifier = Modifier.testTag("voice_preview_play_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause preview" else "Play preview"
                            )
                        }
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        previewPlayer.stop()
                        recorded = null
                        onSendVoice(done)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("voice_send_button")
                ) {
                    Text("Send voice message")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            previewPlayer.stop()
                            runCatching { done.file.delete() }
                            recorded = null
                            bars.clear()
                            elapsed = 0L
                        },
                        modifier = Modifier.weight(1f).testTag("voice_discard_button")
                    ) { Text("Discard") }
                    OutlinedButton(
                        onClick = {
                            previewPlayer.stop()
                            val entity = LocalMediaEntity(
                                mediaId = done.mediaId,
                                ownerUid = ownerUid,
                                kind = "voice",
                                fileName = done.fileName,
                                mimeType = "audio/mp4",
                                localPath = done.file.absolutePath,
                                sizeBytes = done.sizeBytes,
                                durationSeconds = done.durationSeconds,
                                createdAtMs = System.currentTimeMillis()
                            )
                            recorded = null
                            onSaveLocal(entity, isSavedChat)
                        },
                        modifier = Modifier.weight(1f).testTag("voice_save_local_button")
                    ) { Text(if (isSavedChat) "Save to vault" else "Save locally") }
                }
                if (aiEnabled) {
                    TextButton(onClick = {
                        previewPlayer.stop()
                        onTranscribe(done.file, DateFormatters.formatDuration(done.durationSeconds))
                    }) { Text("Transcribe with AI (Gemini)") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (recording) {
                        OutlinedButton(onClick = {
                            recorder.stopAndDiscard()
                            recording = false
                            paused = false
                            bars.clear()
                            elapsed = 0L
                        }) { Text("Cancel") }
                    }
                    FilledIconButton(
                        onClick = {
                            errorText = null
                            if (!hasPerm) {
                                permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@FilledIconButton
                            }
                            if (recording) {
                                recording = false
                                paused = false
                                recorder.stopAndSave()
                                    .onSuccess { recorded = it }
                                    .onFailure { errorText = it.message ?: "Recording failed." }
                            } else {
                                bars.clear()
                                elapsed = 0L
                                paused = false
                                recorder.startRecording()
                                    .onSuccess { recording = true }
                                    .onFailure { errorText = it.message ?: "Could not start microphone." }
                            }
                        },
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (recording) LocalNexaColors.current.danger else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.size(68.dp).testTag("voice_record_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (recording) Icons.Outlined.Stop else Icons.Outlined.Mic,
                            contentDescription = if (recording) "Stop recording" else "Start recording",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    if (recording) {
                        OutlinedButton(
                            onClick = {
                                if (paused) {
                                    recorder.resumeRecording().onSuccess { paused = false }
                                } else {
                                    recorder.pauseRecording().onSuccess { paused = true }
                                }
                            },
                            modifier = Modifier.testTag("voice_pause_resume_button")
                        ) {
                            Icon(
                                imageVector = if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (paused) "Resume" else "Pause")
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun CreatePollDialog(
    onDismiss: () -> Unit,
    onCreate: (question: String, options: List<String>, quizCorrectOption: Int?, quizExplanation: String?) -> Unit
) {
    var question by rememberSaveable { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var quizMode by rememberSaveable { mutableStateOf(false) }
    var correctIdx by rememberSaveable { mutableIntStateOf(0) }
    var explanation by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (quizMode) "Create quiz poll" else "Create poll") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Quiz, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("Quiz mode", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(checked = quizMode, onCheckedChange = { quizMode = it })
                }
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it.take(300) },
                    label = { Text("Question") },
                    modifier = Modifier.fillMaxWidth()
                )
                options.forEachIndexed { idx, opt ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        if (quizMode) {
                            RadioButton(
                                selected = correctIdx == idx,
                                onClick = { correctIdx = idx }
                            )
                        }
                        OutlinedTextField(
                            value = opt,
                            onValueChange = { options[idx] = it.take(100) },
                            label = {
                                Text(if (quizMode && correctIdx == idx) "Option ${idx + 1} (Correct)" else "Option ${idx + 1}")
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (options.size < 6) {
                    TextButton(onClick = { options.add("") }) { Text("+ Add option") }
                }
                if (quizMode) {
                    OutlinedTextField(
                        value = explanation,
                        onValueChange = { explanation = it.take(300) },
                        label = { Text("Explanation (optional)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Tap the radio button next to the correct answer. Members see the reveal after voting.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            val validOpts = options.map { it.trim() }.filter { it.isNotEmpty() }
            val mappedCorrect = if (quizMode) {
                val raw = options.getOrNull(correctIdx)?.trim().orEmpty()
                validOpts.indexOfFirst { it == raw }.takeIf { it >= 0 } ?: 0
            } else null
            TextButton(
                enabled = question.isNotBlank() && validOpts.size >= 2,
                onClick = {
                    onCreate(
                        question,
                        validOpts,
                        mappedCorrect,
                        explanation.takeIf { quizMode && it.isNotBlank() }
                    )
                }
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun DisappearingTimerDialog(
    currentSeconds: Long,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit
) {
    val choices = listOf(
        "Off" to 0L,
        "1 hour" to 3_600L,
        "24 hours" to 86_400L,
        "7 days" to 604_800L,
        "30 days" to 2_592_000L
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Disappearing messages") },
        text = {
            Column {
                Text(
                    "New messages will include an expiration timestamp and automatically hide once expired.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                choices.forEach { (label, sec) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(sec) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = currentSeconds == sec, onClick = { onSelect(sec) })
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun AiTranslateLanguageDialog(
    languages: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translate to") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                languages.forEach { lang ->
                    ListItem(
                        headlineContent = { Text(lang) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(lang) }
                            .testTag("ai_translate_lang_${lang.lowercase()}")
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AiConsentDialog(
    request: AiConsentRequest,
    onDismiss: () -> Unit,
    onApprove: () -> Unit
) {
    val taskTitle = request.task.effectiveLabel(request.targetLanguage)
    val metaLines = buildList {
        if (request.audioFile != null) {
            add("File: ${request.audioFile.name}")
            request.audioMimeType?.let { add("Format: $it") }
            request.audioDurationLabel?.let { add("Duration: $it") }
            request.audioSizeBytes?.takeIf { it > 0L }?.let { add("Size: ${DateFormatters.formatFileSize(it)}") }
        } else {
            if (request.includedMessageCount > 0) {
                add(
                    if (request.includedMessageCount == 1) "1 message/draft included (emails & phone numbers redacted)"
                    else "${request.includedMessageCount} messages included (speakers anonymized, emails & phone numbers redacted)"
                )
            }
            if (request.skippedMediaCount > 0) {
                add("${request.skippedMediaCount} non-text/media message(s) excluded")
            }
            if (request.skippedUndecryptableCount > 0) {
                add("${request.skippedUndecryptableCount} undecryptable encrypted message(s) excluded")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (request.audioFile != null) "Transcribe voice note?" else "$taskTitle?")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.ai_privacy_notice), style = MaterialTheme.typography.bodySmall)
                if (metaLines.isNotEmpty()) {
                    Text(
                        text = metaLines.joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = if (request.audioFile != null) "Audio details to send:" else "Exact preview to send:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().border(0.75.dp, LocalNexaColors.current.hairline, RoundedCornerShape(12.dp))
                ) {
                    Text(
                        text = request.previewText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onApprove, modifier = Modifier.testTag("ai_consent_approve_button")) {
                Text("Approve & send")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("ai_consent_cancel_button")) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AiOutputDialog(
    title: String,
    text: String,
    onInsert: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onInsert, modifier = Modifier.testTag("ai_output_insert_button")) { Text("Insert") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onCopy, modifier = Modifier.testTag("ai_output_copy_button")) { Text("Copy") }
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("ai_output_close_button")) { Text("Close") }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoSheet(
    conversation: Conversation,
    currentUserId: String,
    userCache: Map<String, PublicUser>,
    joinRequests: List<JoinRequest>,
    onDismiss: () -> Unit,
    onUpdateDetails: (String, String, String, Long) -> Unit,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onSetRole: (String, String) -> Unit,
    onGenerateInvite: () -> Unit,
    onCopyInvite: (String) -> Unit,
    onReviewJoinRequest: (JoinRequest, Boolean) -> Unit,
    onLeaveGroup: () -> Unit
) {
    val isAdmin = currentUserId in conversation.adminUids
    val isMod = isAdmin || currentUserId in conversation.moderatorUids
    var title by rememberSaveable(conversation.title) { mutableStateOf(conversation.title) }
    var description by rememberSaveable(conversation.description) { mutableStateOf(conversation.description) }
    var announcement by rememberSaveable(conversation.announcement) { mutableStateOf(conversation.announcement.orEmpty()) }
    var addHandle by rememberSaveable { mutableStateOf("") }
    val nexaColors = LocalNexaColors.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Group info", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (isMod) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(100) }, label = { Text("Group name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it.take(400) }, label = { Text("Description") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = announcement, onValueChange = { announcement = it.take(500) }, label = { Text("Pinned announcement") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = { onUpdateDetails(title, description, announcement, conversation.disappearingSeconds) },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save group details") }
            } else {
                Text(conversation.title, style = MaterialTheme.typography.titleLarge)
                if (conversation.description.isNotBlank()) Text(conversation.description, style = MaterialTheme.typography.bodyMedium)
            }

            if (isAdmin) {
                HorizontalDivider(color = nexaColors.hairline)
                Text("Invite link", style = MaterialTheme.typography.titleMedium)
                if (!conversation.inviteCode.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("nexa://join/${conversation.inviteCode}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { onCopyInvite(conversation.inviteCode) }) {
                            Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy")
                        }
                    }
                }
                OutlinedButton(onClick = onGenerateInvite, modifier = Modifier.fillMaxWidth()) {
                    Text(if (conversation.inviteCode.isNullOrBlank()) "Generate invite code" else "Rotate invite code")
                }

                if (joinRequests.isNotEmpty()) {
                    Text("Pending join requests", style = MaterialTheme.typography.titleMedium)
                    joinRequests.forEach { req ->
                        ListItem(
                            headlineContent = { Text(req.displayName) },
                            supportingContent = { Text("@${req.username}") },
                            trailingContent = {
                                Row {
                                    TextButton(onClick = { onReviewJoinRequest(req, false) }) { Text("Decline") }
                                    TextButton(onClick = { onReviewJoinRequest(req, true) }) { Text("Approve") }
                                }
                            }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = addHandle,
                        onValueChange = { addHandle = it.removePrefix("@").take(24) },
                        label = { Text("Add by @username") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onAddMember(addHandle); addHandle = "" },
                        enabled = addHandle.isNotBlank()
                    ) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = "Add member")
                    }
                }
            }

            HorizontalDivider(color = nexaColors.hairline)
            Text("Members (${conversation.memberUids.size}/50)", style = MaterialTheme.typography.titleMedium)
            conversation.memberUids.forEach { uid ->
                val user = userCache[uid]
                val role = when {
                    uid in conversation.adminUids -> "Admin"
                    uid in conversation.moderatorUids -> "Mod"
                    else -> "Member"
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NexaAvatar(label = user?.displayName ?: "Member", seed = uid, photoUrl = user?.photoUrl, size = 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (uid == currentUserId) "You" else user?.displayName ?: uid.take(10), fontWeight = FontWeight.Medium)
                        user?.username?.takeIf { it.isNotBlank() }?.let {
                            Text("@$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    StatusPill(text = role, tint = if (role == "Admin") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                    if (isAdmin && uid != currentUserId) {
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = {
                            val next = when (role) {
                                "Member" -> "moderator"
                                "Mod" -> "admin"
                                else -> "member"
                            }
                            onSetRole(uid, next)
                        }) { Text("Role") }
                        TextButton(onClick = { onRemoveMember(uid) }) { Text("Remove", color = nexaColors.danger) }
                    }
                }
            }

            OutlinedButton(
                onClick = onLeaveGroup,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = nexaColors.danger),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp)
            ) {
                Text(if (conversation.memberUids.size <= 1) "Delete group" else "Leave group")
            }
        }
    }
}

@Composable
fun ReportUserDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    val reasons = listOf("Spam", "Harassment", "Impersonation", "Unsafe content", "Other")
    var selected by rememberSaveable { mutableStateOf(reasons.first()) }
    var details by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Submit report") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                reasons.forEach { reason ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { selected = reason },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == reason, onClick = { selected = reason })
                        Spacer(Modifier.width(6.dp))
                        Text(reason)
                    }
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it.take(1000) },
                    label = { Text("Additional details (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(selected, details) }) { Text("Submit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerEmojiPickerSheet(
    onDismiss: () -> Unit,
    onPickEmoji: (String) -> Unit,
    onPickSticker: (String) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val categories = remember { NexaStickers.EMOJI_CATEGORIES.keys.toList() }
    var activeCategory by rememberSaveable { mutableStateOf(categories.first()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .padding(horizontal = 16.dp)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Emoji") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Stickers") }
                )
            }
            Spacer(Modifier.height(10.dp))
            if (selectedTab == 0) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = activeCategory == cat,
                            onClick = { activeCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val emojis = NexaStickers.EMOJI_CATEGORIES[activeCategory].orEmpty()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(emojis) { emoji ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPickEmoji(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 26.sp)
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.stickers_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(NexaStickers.PACK, key = { it.id }) { sticker ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPickSticker(sticker.id) }
                                .testTag("sticker_item_${sticker.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(sticker.emoji, fontSize = 32.sp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = sticker.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMediaGallerySheet(
    messages: List<Message>,
    onDismiss: () -> Unit,
    onOpenImage: (String, String) -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onOpenDocument: (Message) -> Unit
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val photos = remember(messages) { messages.filter { it.parsedType == MessageType.IMAGE && !it.deletedForEveryone } }
    val videos = remember(messages) { messages.filter { it.parsedType == MessageType.VIDEO && !it.deletedForEveryone } }
    val docs = remember(messages) {
        messages.filter {
            !it.deletedForEveryone && it.parsedType in setOf(MessageType.DOCUMENT, MessageType.AUDIO, MessageType.VOICE_NOTE)
        }
    }
    val links = remember(messages) {
        messages.filter { !it.deletedForEveryone }.flatMap { msg ->
            LinkUtils.extractLinks(msg.body).map { link -> msg to link }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().height(440.dp)) {
            Text(
                text = "Media, files & links",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Photos (${photos.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Videos (${videos.size})") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Docs (${docs.size})") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Links (${links.size})") })
            }
            when (tab) {
                0 -> if (photos.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No photos shared in this chat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(photos, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: "Photo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    val url = msg.mediaUrl
                                    if (!url.isNullOrBlank()) {
                                        onDismiss()
                                        onOpenImage(url, msg.mediaFileName ?: "Photo")
                                    }
                                }
                            )
                        }
                    }
                }
                1 -> if (videos.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No videos shared in this chat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(videos, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: "Video", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    val url = msg.mediaUrl
                                    if (!url.isNullOrBlank()) {
                                        onDismiss()
                                        onOpenVideo(url, msg.mediaFileName ?: "Video")
                                    }
                                }
                            )
                        }
                    }
                }
                2 -> if (docs.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No documents or audio shared.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(docs, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: msg.type, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onOpenDocument(msg)
                                }
                            )
                        }
                    }
                }
                else -> if (links.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No HTTPS links shared yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(links, key = { "${it.first.id}_${it.second.startIndex}" }) { (msg, link) ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(LinkUtils.previewTitleFor(link), fontWeight = FontWeight.SemiBold) },
                                supportingContent = {
                                    Text("${link.displayUrl}\n${msg.senderName}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.clickable {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PeerProfileDialog(
    peer: PublicUser,
    resolvedPresence: ResolvedUserPresence,
    aggregatedPresence: AggregatedPresence?,
    isContact: Boolean,
    onToggleContact: () -> Unit,
    onVerifySafetyNumber: () -> Unit,
    onDismiss: () -> Unit
) {
    val detailedLastActive = remember(resolvedPresence, aggregatedPresence, peer) {
        when {
            resolvedPresence.hiddenByPrivacy -> "Status hidden by privacy settings"
            resolvedPresence.isOnlineVisible -> "Online now"
            else -> {
                val ms = aggregatedPresence?.lastActiveAtMs ?: peer.lastSeenAt?.toDate()?.time
                if (ms != null && ms > 0L) PresenceFormatter.formatLastActiveDetailed(ms)
                else resolvedPresence.statusText.ifBlank { "Offline" }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NexaAvatar(
                    label = peer.displayName,
                    seed = peer.effectiveUid,
                    photoUrl = peer.photoUrl,
                    size = 48.dp,
                    online = resolvedPresence.showGreenDot,
                    showOfflineDot = resolvedPresence.showGreyDot
                )
                Column {
                    Text(peer.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("@${peer.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (peer.bio.isNotBlank()) {
                    Text(peer.bio, style = MaterialTheme.typography.bodyMedium)
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = detailedLastActive,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (resolvedPresence.isOnlineVisible) LocalNexaColors.current.online else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = onToggleContact,
                    modifier = Modifier.fillMaxWidth().testTag("peer_toggle_contact_button")
                ) {
                    Icon(
                        if (isContact) Icons.Outlined.PersonRemove else Icons.Outlined.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isContact) "Remove from contacts" else "Add to contacts")
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onVerifySafetyNumber()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verify safety number")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerEmojiPickerSheet(
    onDismiss: () -> Unit,
    onPickEmoji: (String) -> Unit,
    onPickSticker: (String) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val categories = remember { NexaStickers.EMOJI_CATEGORIES.keys.toList() }
    var activeCategory by rememberSaveable { mutableStateOf(categories.first()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .padding(horizontal = 16.dp)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Emoji") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Stickers") }
                )
            }
            Spacer(Modifier.height(10.dp))
            if (selectedTab == 0) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = activeCategory == cat,
                            onClick = { activeCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val emojis = NexaStickers.EMOJI_CATEGORIES[activeCategory].orEmpty()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(emojis) { emoji ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPickEmoji(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 26.sp)
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.stickers_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(NexaStickers.PACK, key = { it.id }) { sticker ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPickSticker(sticker.id) }
                                .testTag("sticker_item_${sticker.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(sticker.emoji, fontSize = 32.sp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = sticker.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMediaGallerySheet(
    messages: List<Message>,
    onDismiss: () -> Unit,
    onOpenImage: (String, String) -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onOpenDocument: (Message) -> Unit
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val photos = remember(messages) { messages.filter { it.parsedType == MessageType.IMAGE && !it.deletedForEveryone } }
    val videos = remember(messages) { messages.filter { it.parsedType == MessageType.VIDEO && !it.deletedForEveryone } }
    val docs = remember(messages) {
        messages.filter {
            !it.deletedForEveryone && it.parsedType in setOf(MessageType.DOCUMENT, MessageType.AUDIO, MessageType.VOICE_NOTE)
        }
    }
    val links = remember(messages) {
        messages.filter { !it.deletedForEveryone }.flatMap { msg ->
            LinkUtils.extractLinks(msg.body).map { link -> msg to link }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().height(440.dp)) {
            Text(
                text = "Media, files & links",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Photos (${photos.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Videos (${videos.size})") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Docs (${docs.size})") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Links (${links.size})") })
            }
            when (tab) {
                0 -> if (photos.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No photos shared in this chat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(photos, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: "Photo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    val url = msg.mediaUrl
                                    if (!url.isNullOrBlank()) {
                                        onDismiss()
                                        onOpenImage(url, msg.mediaFileName ?: "Photo")
                                    }
                                }
                            )
                        }
                    }
                }
                1 -> if (videos.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No videos shared in this chat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(videos, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: "Video", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    val url = msg.mediaUrl
                                    if (!url.isNullOrBlank()) {
                                        onDismiss()
                                        onOpenVideo(url, msg.mediaFileName ?: "Video")
                                    }
                                }
                            )
                        }
                    }
                }
                2 -> if (docs.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No documents or audio shared.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(docs, key = { it.id }) { msg ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(msg.mediaFileName ?: msg.type, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${msg.senderName} · ${DateFormatters.formatConversationTime(msg.createdAt)}") },
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onOpenDocument(msg)
                                }
                            )
                        }
                    }
                }
                else -> if (links.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("No HTTPS links shared yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(links, key = { "${it.first.id}_${it.second.startIndex}" }) { (msg, link) ->
                            ListItem(
                                leadingContent = { Icon(Icons.Outlined.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(LinkUtils.previewTitleFor(link), fontWeight = FontWeight.SemiBold) },
                                supportingContent = {
                                    Text("${link.displayUrl}\n${msg.senderName}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.clickable {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PeerProfileDialog(
    peer: PublicUser,
    resolvedPresence: ResolvedUserPresence,
    aggregatedPresence: AggregatedPresence?,
    isContact: Boolean,
    onToggleContact: () -> Unit,
    onVerifySafetyNumber: () -> Unit,
    onDismiss: () -> Unit
) {
    val detailedLastActive = remember(resolvedPresence, aggregatedPresence, peer) {
        when {
            resolvedPresence.hiddenByPrivacy -> "Status hidden by privacy settings"
            resolvedPresence.isOnlineVisible -> "Online now"
            else -> {
                val ms = aggregatedPresence?.lastActiveAtMs ?: peer.lastSeenAt?.toDate()?.time
                if (ms != null && ms > 0L) PresenceFormatter.formatLastActiveDetailed(ms)
                else resolvedPresence.statusText.ifBlank { "Offline" }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NexaAvatar(
                    label = peer.displayName,
                    seed = peer.effectiveUid,
                    photoUrl = peer.photoUrl,
                    size = 48.dp,
                    online = resolvedPresence.showGreenDot,
                    showOfflineDot = resolvedPresence.showGreyDot
                )
                Column {
                    Text(peer.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("@${peer.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (peer.bio.isNotBlank()) {
                    Text(peer.bio, style = MaterialTheme.typography.bodyMedium)
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = detailedLastActive,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (resolvedPresence.isOnlineVisible) LocalNexaColors.current.online else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = onToggleContact,
                    modifier = Modifier.fillMaxWidth().testTag("peer_toggle_contact_button")
                ) {
                    Icon(
                        if (isContact) Icons.Outlined.PersonRemove else Icons.Outlined.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isContact) "Remove from contacts" else "Add to contacts")
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onVerifySafetyNumber()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verify safety number")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
