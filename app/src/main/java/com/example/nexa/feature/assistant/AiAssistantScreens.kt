package com.example.nexa.feature.assistant

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.design.NexaEmptyState
import com.example.nexa.data.ai.AI_TRANSLATION_LANGUAGES
import com.example.nexa.data.ai.AiTurn
import com.example.nexa.data.ai.MAX_AI_INLINE_AUDIO_BYTES
import com.example.nexa.data.ai.NexaAiService
import com.example.nexa.data.ai.friendlyAiErrorMessage
import com.example.nexa.data.ai.normalizeAiAudioMime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class AssistantToolMode(val label: String, val placeholder: String) {
    CHAT("Chat", "Ask Nexa Assistant…"),
    TRANSLATE("Translate", "Paste or type text to translate…"),
    GRAMMAR("Fix grammar", "Paste text to check spelling & grammar…"),
    FRIENDLY("Friendly", "Paste a message to rewrite warmly…"),
    PROFESSIONAL("Professional", "Paste a message to rewrite professionally…"),
    CONCISE("Concise", "Paste a message to shorten clearly…"),
    SUMMARIZE("Summarize", "Paste notes or messages to summarize…"),
    DRAFT_REPLY("Draft reply", "Describe the message you want to reply to…")
}

data class PendingAssistantAudio(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

class AiAssistantViewModel(
    private val aiRepository: NexaAiService
) : ViewModel() {
    private val _turns = MutableStateFlow<List<AiTurn>>(emptyList())
    val turns: StateFlow<List<AiTurn>> = _turns.asStateFlow()

    private val _streaming = MutableStateFlow(false)
    val streaming: StateFlow<Boolean> = _streaming.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _pendingAudio = MutableStateFlow<PendingAssistantAudio?>(null)
    val pendingAudio: StateFlow<PendingAssistantAudio?> = _pendingAudio.asStateFlow()

    private var activeJob: Job? = null
    private var lastFailedPrompt: String? = null

    fun formatPromptForMode(
        rawInput: String,
        mode: AssistantToolMode,
        targetLanguage: String
    ): String {
        val text = rawInput.trim()
        return when (mode) {
            AssistantToolMode.CHAT -> text
            AssistantToolMode.TRANSLATE ->
                "Translate the following text into clear, natural $targetLanguage. Return only the translation.\n\n$text"
            AssistantToolMode.GRAMMAR ->
                "Fix spelling and grammar while keeping the exact meaning and tone:\n\n$text"
            AssistantToolMode.FRIENDLY ->
                "Rewrite this message to sound warm, polite, and friendly:\n\n$text"
            AssistantToolMode.PROFESSIONAL ->
                "Rewrite this message to sound clear, respectful, and professional:\n\n$text"
            AssistantToolMode.CONCISE ->
                "Rewrite this message to be shorter and clearer without losing key details:\n\n$text"
            AssistantToolMode.SUMMARIZE ->
                "Summarize the following text into 3–5 concise bullet points:\n\n$text"
            AssistantToolMode.DRAFT_REPLY ->
                "Draft 3 short, natural reply options (friendly, neutral, concise) for:\n\n$text"
        }
    }

    fun send(
        prompt: String,
        mode: AssistantToolMode = AssistantToolMode.CHAT,
        targetLanguage: String = "Spanish",
        aiEnabled: Boolean = true
    ) {
        if (!aiEnabled) {
            onAiDisabled()
            return
        }
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || _streaming.value) return
        val formatted = formatPromptForMode(trimmed, mode, targetLanguage)
        sendFormatted(
            displayText = if (mode == AssistantToolMode.CHAT) trimmed
            else if (mode == AssistantToolMode.TRANSLATE) "[Translate → $targetLanguage]\n$trimmed"
            else "[${mode.label}]\n$trimmed",
            apiPrompt = formatted
        )
    }

    private fun sendFormatted(displayText: String, apiPrompt: String) {
        _error.value = null
        lastFailedPrompt = null
        val historyBefore = _turns.value
        _turns.value = historyBefore + AiTurn("user", displayText) + AiTurn("model", "")
        _streaming.value = true

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val res = aiRepository.streamChatReply(historyBefore, apiPrompt) { partial ->
                val list = _turns.value.toMutableList()
                if (list.isNotEmpty() && list.last().role == "model") {
                    list[list.lastIndex] = AiTurn("model", partial)
                    _turns.value = list
                }
            }
            _streaming.value = false
            res.onFailure { err ->
                lastFailedPrompt = apiPrompt
                _turns.value = _turns.value.dropLastWhile { it.role == "model" && it.text.isBlank() }
                _error.value = friendlyAiErrorMessage(err, "Assistant request failed. Messaging is unaffected.")
            }
        }
    }

    fun retryLast(aiEnabled: Boolean = true) {
        if (!aiEnabled) {
            onAiDisabled()
            return
        }
        val prompt = lastFailedPrompt ?: return
        sendFormatted(displayText = "Retry request", apiPrompt = prompt)
    }

    fun stageAudioForConsent(audio: PendingAssistantAudio, aiEnabled: Boolean = true) {
        if (!aiEnabled) {
            runCatching { audio.file.delete() }
            onAiDisabled()
            return
        }
        _pendingAudio.value?.let { old -> runCatching { old.file.delete() } }
        _error.value = null
        _pendingAudio.value = audio
    }

    fun dismissPendingAudio() {
        _pendingAudio.value?.let { old -> runCatching { old.file.delete() } }
        _pendingAudio.value = null
    }

    fun approveAudioTranscription(aiEnabled: Boolean = true) {
        val pending = _pendingAudio.value ?: return
        _pendingAudio.value = null
        if (!aiEnabled) {
            runCatching { pending.file.delete() }
            onAiDisabled()
            return
        }
        if (_streaming.value) {
            runCatching { pending.file.delete() }
            return
        }

        _error.value = null
        lastFailedPrompt = null
        val historyBefore = _turns.value
        _turns.value = historyBefore +
            AiTurn("user", "[Transcribe audio: ${pending.displayName}]") +
            AiTurn("model", "")
        _streaming.value = true

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                val res = aiRepository.transcribeVoiceNote(
                    audioFile = pending.file,
                    mimeType = pending.mimeType
                ) { partial ->
                    val list = _turns.value.toMutableList()
                    if (list.isNotEmpty() && list.last().role == "model") {
                        list[list.lastIndex] = AiTurn("model", partial)
                        _turns.value = list
                    }
                }
                res.onSuccess { transcript ->
                    val list = _turns.value.toMutableList()
                    if (list.isNotEmpty() && list.last().role == "model") {
                        list[list.lastIndex] = AiTurn("model", transcript)
                        _turns.value = list
                    }
                }.onFailure { err ->
                    _turns.value = _turns.value.dropLastWhile { it.role == "model" && it.text.isBlank() }
                    _error.value = friendlyAiErrorMessage(err, "Transcription failed. Messaging is unaffected.")
                }
            } finally {
                _streaming.value = false
                runCatching { pending.file.delete() }
            }
        }
    }

    fun cancelStreaming() {
        activeJob?.cancel()
        activeJob = null
        _streaming.value = false
        _turns.value = _turns.value.dropLastWhile { it.role == "model" && it.text.isBlank() }
    }

    fun clearError() {
        _error.value = null
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        _streaming.value = false
        _error.value = null
        lastFailedPrompt = null
        dismissPendingAudio()
        _turns.value = emptyList()
    }

    fun onAiDisabled() {
        cancelStreaming()
        _error.value = null
        lastFailedPrompt = null
        dismissPendingAudio()
    }

    override fun onCleared() {
        dismissPendingAudio()
        super.onCleared()
    }
}

private suspend fun stagePickedAudioFile(
    context: Context,
    uri: Uri
): Result<PendingAssistantAudio> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        var displayName = "audio_clip"
        var declaredSize = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) declaredSize = c.getLong(sizeIdx)
            }
        }
        val safeName = displayName.substringAfterLast('/').substringAfterLast('\\').take(100).ifBlank { "audio_clip" }
        val rawMime = resolver.getType(uri)
        val mimeType = normalizeAiAudioMime(rawMime, safeName)
            ?: throw IllegalArgumentException("Unsupported audio format (${rawMime ?: safeName}).")
        if (declaredSize > MAX_AI_INLINE_AUDIO_BYTES) {
            throw IllegalArgumentException("Audio file exceeds the 18 MB transcription limit.")
        }

        val dir = File(context.cacheDir, "ai_audio_tmp").apply { mkdirs() }
        val tempFile = File.createTempFile("transcribe_", ".tmp", dir)
        var total = 0L
        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_AI_INLINE_AUDIO_BYTES) {
                            throw IllegalArgumentException("Audio file exceeds the 18 MB transcription limit.")
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: throw IllegalStateException("Could not open selected audio file.")
            if (total <= 0L) throw IllegalArgumentException("Selected audio file is empty.")
            PendingAssistantAudio(
                file = tempFile,
                displayName = safeName,
                mimeType = mimeType,
                sizeBytes = total
            )
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantScreen(
    viewModel: AiAssistantViewModel,
    aiEnabled: Boolean,
    onSetAiEnabled: (Boolean) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val turns by viewModel.turns.collectAsStateWithLifecycle()
    val streaming by viewModel.streaming.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val pendingAudio by viewModel.pendingAudio.collectAsStateWithLifecycle()

    var input by rememberSaveable { mutableStateOf("") }
    var selectedMode by rememberSaveable { mutableStateOf(AssistantToolMode.CHAT) }
    var targetLanguage by rememberSaveable { mutableStateOf("Spanish") }
    var audioStageError by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val nexaColors = LocalNexaColors.current

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        audioStageError = null
        scope.launch {
            stagePickedAudioFile(context, uri)
                .onSuccess { staged -> viewModel.stageAudioForConsent(staged, aiEnabled = aiEnabled) }
                .onFailure { err -> audioStageError = friendlyAiErrorMessage(err, "Could not read audio file.") }
        }
    }

    LaunchedEffect(aiEnabled) {
        if (!aiEnabled) viewModel.onAiDisabled()
    }

    LaunchedEffect(turns.size, turns.lastOrNull()?.text?.length) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.lastIndex)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Assistant", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) },
                actions = {
                    if (aiEnabled) {
                        IconButton(
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            enabled = !streaming,
                            modifier = Modifier.testTag("ai_pick_audio_button")
                        ) {
                            Icon(Icons.Outlined.AudioFile, contentDescription = "Transcribe audio file")
                        }
                        if (turns.isNotEmpty()) {
                            IconButton(onClick = viewModel::clear, modifier = Modifier.testTag("ai_clear_chat_button")) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear conversation")
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (!aiEnabled) {
            NexaEmptyState(
                title = "AI Assistant is turned off",
                subtitle = "Nexa Assistant is completely optional. Enable it anytime for translation, voice transcription, smart replies, writing help, and summaries. Regular messaging works normally without it.",
                icon = Icons.Outlined.AutoAwesome,
                actionLabel = "Enable AI Assistant",
                actionTag = "enable_ai_assistant_button",
                onAction = { onSetAiEnabled(true) },
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .widthIn(max = 600.dp)
                .fillMaxWidth()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .border(0.75.dp, nexaColors.hairline, RoundedCornerShape(12.dp))
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.ai_privacy_notice),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (streaming) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (turns.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_ai_orb_1797600460879),
                            contentDescription = "Nexa Assistant",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(104.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), CircleShape)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text("How can I help?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Translate, polish writing, summarize notes, draft replies, or pick an audio file to transcribe. Nothing from your private chats is sent unless you explicitly approve it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            enabled = !streaming,
                            modifier = Modifier.testTag("ai_empty_transcribe_button")
                        ) {
                            Icon(Icons.Outlined.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Transcribe audio file")
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(turns, key = { idx, _ -> idx }) { idx, turn ->
                            val isUser = turn.role == "user"
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Column(horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 320.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .then(
                                                if (isUser) Modifier.background(Brush.linearGradient(listOf(nexaColors.bubbleOutgoingStart, nexaColors.bubbleOutgoingEnd)))
                                                else Modifier.background(nexaColors.bubbleIncoming).border(0.5.dp, nexaColors.hairline, RoundedCornerShape(18.dp))
                                            )
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = turn.text.ifBlank { "Thinking…" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isUser) nexaColors.bubbleOutgoingText else nexaColors.bubbleIncomingText
                                        )
                                    }
                                    if (!isUser && turn.text.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(turn.text))
                                                Toast.makeText(context, "Copied response", Toast.LENGTH_SHORT).show()
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.testTag("ai_copy_turn_$idx")
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val shownError = error ?: audioStageError
            if (shownError != null) {
                Surface(
                    color = nexaColors.danger.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = "Error", tint = nexaColors.danger, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(shownError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (error != null) {
                            TextButton(onClick = { viewModel.retryLast(aiEnabled = aiEnabled) }, modifier = Modifier.testTag("ai_assistant_retry_button")) {
                                Text("Retry")
                            }
                        }
                        IconButton(
                            onClick = {
                                viewModel.clearError()
                                audioStageError = null
                            },
                            modifier = Modifier.testTag("ai_assistant_dismiss_error_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss error", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistantToolMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("ai_mode_${mode.name.lowercase()}")
                    )
                }
            }

            if (selectedMode == AssistantToolMode.TRANSLATE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "To:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 2.dp)
                    )
                    AI_TRANSLATION_LANGUAGES.forEach { lang ->
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = { targetLanguage = lang },
                            label = { Text(lang, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("ai_lang_${lang.lowercase()}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(4000) },
                    placeholder = { Text(selectedMode.placeholder) },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedBorderColor = nexaColors.hairline
                    ),
                    modifier = Modifier.weight(1f).testTag("ai_prompt_input")
                )
                Spacer(Modifier.width(8.dp))
                if (streaming) {
                    FilledIconButton(
                        onClick = viewModel::cancelStreaming,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = nexaColors.danger,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.size(48.dp).testTag("ai_stop_button")
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop generating")
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            val toSend = input
                            input = ""
                            viewModel.send(
                                prompt = toSend,
                                mode = selectedMode,
                                targetLanguage = targetLanguage,
                                aiEnabled = aiEnabled
                            )
                        },
                        enabled = input.isNotBlank(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.size(48.dp).testTag("ai_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send prompt to Gemini")
                    }
                }
            }
        }
    }

    pendingAudio?.let { audio ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingAudio,
            title = { Text("Transcribe audio file?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.ai_privacy_notice), style = MaterialTheme.typography.bodySmall)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().border(0.75.dp, nexaColors.hairline, RoundedCornerShape(12.dp))
                    ) {
                        Text(
                            text = "File: ${audio.displayName}\nFormat: ${audio.mimeType}\nSize: ${DateFormatters.formatFileSize(audio.sizeBytes)}\n\nThe temporary local copy is deleted after transcription.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.approveAudioTranscription(aiEnabled = aiEnabled) },
                    modifier = Modifier.testTag("ai_audio_consent_approve_button")
                ) {
                    Text("Approve & transcribe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissPendingAudio,
                    modifier = Modifier.testTag("ai_audio_consent_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
