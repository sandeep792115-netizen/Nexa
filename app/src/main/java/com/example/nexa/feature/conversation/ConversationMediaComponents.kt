package com.example.nexa.feature.conversation

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.nexa.core.common.DateFormatters
import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.MediaUploadEntity
import com.example.nexa.core.design.LocalNexaColors
import com.example.nexa.core.media.MediaFileStager
import com.example.nexa.core.media.VoicePlaybackState
import com.example.nexa.domain.model.MediaUploadStatus
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.MessageType
import java.io.File
import kotlin.math.roundToInt

@Composable
fun MediaUploadProgressBubble(
    upload: MediaUploadEntity,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val nexaColors = LocalNexaColors.current
    val isPermanent = upload.status == MediaUploadStatus.PERMANENT_FAILED
    val isFailed = upload.status == MediaUploadStatus.FAILED || isPermanent
    val isSendingMessage = upload.status == MediaUploadStatus.SENDING_MESSAGE
    val isQueued = upload.status == MediaUploadStatus.QUEUED
    val progress = upload.progressFraction()
    val percent = (progress * 100f).roundToInt().coerceIn(0, 100)
    val localFile = remember(upload.localFilePath) { File(upload.localFilePath) }
    val fileExists = localFile.exists()

    val containerColor = if (isFailed) nexaColors.danger.copy(alpha = 0.14f)
    else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f)
    val borderColor = if (isFailed) nexaColors.danger.copy(alpha = 0.5f)
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)

    val statusText = when {
        isFailed -> upload.errorMessage ?: "Upload failed."
        isSendingMessage -> stringResource(R.string.media_upload_sending)
        isQueued -> stringResource(R.string.media_upload_queued)
        else -> {
            val total = if (upload.totalBytes > 0L) upload.totalBytes else upload.sizeBytes
            "${DateFormatters.formatFileSize(upload.bytesTransferred)} / ${DateFormatters.formatFileSize(total)} · $percent%"
        }
    }

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            color = containerColor,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .widthIn(min = 220.dp, max = 300.dp)
                .border(0.75.dp, borderColor, RoundedCornerShape(16.dp))
                .testTag("media_upload_bubble_${upload.uploadId}")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (upload.messageType == "image" && fileExists) {
                    AsyncImage(
                        model = localFile,
                        contentDescription = upload.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    val icon = when (upload.messageType) {
                        "image" -> Icons.Outlined.Image
                        "video" -> Icons.Outlined.Videocam
                        "voice_note" -> Icons.Outlined.GraphicEq
                        "audio" -> Icons.Outlined.AudioFile
                        else -> Icons.Outlined.Description
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (upload.messageType == "voice_note") "Voice message" else upload.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dur = if (upload.durationSec > 0L) "${DateFormatters.formatDuration(upload.durationSec)} · " else ""
                            Text(
                                text = "$dur${DateFormatters.formatFileSize(upload.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (upload.caption.isNotBlank()) {
                    Text(upload.caption, style = MaterialTheme.typography.bodySmall)
                }

                if (!isFailed) {
                    if (isQueued || isSendingMessage) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isFailed) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = nexaColors.danger, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFailed) nexaColors.danger else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("cancel_upload_${upload.uploadId}")
                    ) {
                        Text(if (isFailed) "Discard" else stringResource(R.string.action_cancel))
                    }
                    if (isFailed && (fileExists || upload.downloadUrl != null)) {
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("retry_upload_${upload.uploadId}")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RemoteMediaBubbleContent(
    message: Message,
    textColor: Color,
    playbackState: VoicePlaybackState,
    downloadProgress: Float?,
    cachedFile: File?,
    aiEnabled: Boolean,
    onOpenImage: (model: Any, title: String) -> Unit,
    onOpenVideo: (url: String, title: String) -> Unit,
    onToggleAudioPlay: (mediaId: String, source: String) -> Unit,
    onSeekAudio: (mediaId: String, fraction: Float) -> Unit,
    onCycleAudioSpeed: () -> Unit,
    onTranscribeAudio: (Message) -> Unit,
    onDownloadAndOpenDocument: (Message) -> Unit,
    onDownloadEncryptedMedia: (Message, (File) -> Unit) -> Unit = { _, _ -> }
) {
    val safeUrl = message.mediaUrl?.takeIf { Validators.isSafeMediaUrl(it) }
    val title = message.mediaFileName?.takeIf { it.isNotBlank() }
    val readyFile = cachedFile?.takeIf { it.exists() && it.length() > 0L }
    val needsDecrypt = message.e2eeMediaEncrypted && readyFile == null

    when (message.parsedType) {
        MessageType.IMAGE -> {
            if (needsDecrypt) {
                Box(
                    modifier = Modifier
                        .widthIn(min = 200.dp, max = 276.dp)
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(textColor.copy(alpha = 0.12f))
                        .clickable(enabled = safeUrl != null && downloadProgress == null) {
                            onDownloadEncryptedMedia(message) {}
                        }
                        .testTag("remote_image_decrypt_${message.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (downloadProgress != null) {
                            CircularProgressIndicator(color = textColor, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                            Text(
                                "Decrypting ${(downloadProgress * 100f).roundToInt()}%…",
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor
                            )
                        } else {
                            Icon(Icons.Outlined.Lock, contentDescription = "Encrypted photo", tint = textColor, modifier = Modifier.size(28.dp))
                            Text("Encrypted photo", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = textColor)
                            Text("Tap to download & decrypt", style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                        }
                    }
                }
            } else {
                val model: Any? = readyFile ?: safeUrl
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = title ?: "Photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .widthIn(min = 200.dp, max = 276.dp)
                            .fillMaxWidth()
                            .height(196.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenImage(model, title ?: "Photo") }
                            .testTag("remote_image_${message.id}")
                    )
                } else {
                    Text("Image unavailable", style = MaterialTheme.typography.bodySmall, color = textColor.copy(alpha = 0.75f))
                }
            }
            if (message.body.isNotBlank()) {
                Text(message.body, style = MaterialTheme.typography.bodyMedium, color = textColor)
            }
        }

        MessageType.VIDEO -> {
            val durLabel = message.mediaDurationSec?.takeIf { it > 0L }?.let { DateFormatters.formatDuration(it) }
            val sizeLabel = message.mediaSizeBytes?.takeIf { it > 0L }?.let { DateFormatters.formatFileSize(it) }
            val meta = listOfNotNull(durLabel, sizeLabel).joinToString(" · ")
            Box(
                modifier = Modifier
                    .widthIn(min = 220.dp, max = 276.dp)
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(enabled = (safeUrl != null || readyFile != null) && downloadProgress == null) {
                        if (readyFile != null) {
                            onOpenVideo(readyFile.absolutePath, title ?: "Video")
                        } else if (message.e2eeMediaEncrypted) {
                            onDownloadEncryptedMedia(message) { file ->
                                onOpenVideo(file.absolutePath, title ?: "Video")
                            }
                        } else if (safeUrl != null) {
                            onOpenVideo(safeUrl, title ?: "Video")
                        }
                    }
                    .testTag("remote_video_${message.id}"),
                contentAlignment = Alignment.Center
            ) {
                if (downloadProgress != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
                        Text("Decrypting ${(downloadProgress * 100f).roundToInt()}%…", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.media_play_video),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        text = meta.ifBlank { title ?: "Video" },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (message.body.isNotBlank()) {
                Text(message.body, style = MaterialTheme.typography.bodyMedium, color = textColor)
            }
        }

        MessageType.VOICE_NOTE, MessageType.AUDIO -> {
            val active = playbackState.activeMediaId == message.id
            val source = readyFile?.absolutePath ?: if (message.e2eeMediaEncrypted) null else safeUrl
            val canTriggerAudio = source != null || (message.e2eeMediaEncrypted && safeUrl != null)
            val isVoice = message.parsedType == MessageType.VOICE_NOTE
            val totalSec = if (active && playbackState.durationMs > 0) {
                (playbackState.durationMs / 1000L).coerceAtLeast(1L)
            } else {
                (message.mediaDurationSec ?: 0L).coerceAtLeast(0L)
            }
            val posSec = if (active) (playbackState.positionMs / 1000L) else 0L
            val fraction = if (active && playbackState.durationMs > 0) {
                (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            Column(modifier = Modifier.widthIn(min = 232.dp, max = 276.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (source != null) {
                                onToggleAudioPlay(message.id, source)
                            } else if (message.e2eeMediaEncrypted && safeUrl != null && downloadProgress == null) {
                                onDownloadEncryptedMedia(message) { file ->
                                    onToggleAudioPlay(message.id, file.absolutePath)
                                }
                            }
                        },
                        enabled = canTriggerAudio && downloadProgress == null,
                        modifier = Modifier.testTag("audio_play_${message.id}")
                    ) {
                        if ((active && playbackState.buffering) || downloadProgress != null) {
                            CircularProgressIndicator(
                                color = textColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (active && playbackState.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (active && playbackState.playing) "Pause audio" else "Play audio",
                                tint = textColor
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isVoice) Icons.Outlined.GraphicEq else Icons.Outlined.AudioFile,
                                contentDescription = null,
                                tint = textColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isVoice) "Voice message" else (title ?: "Audio"),
                                style = MaterialTheme.typography.labelMedium,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Slider(
                            value = fraction,
                            onValueChange = { onSeekAudio(message.id, it) },
                            enabled = active && playbackState.durationMs > 0,
                            colors = SliderDefaults.colors(
                                thumbColor = textColor,
                                activeTrackColor = textColor,
                                inactiveTrackColor = textColor.copy(alpha = 0.25f),
                                disabledThumbColor = textColor.copy(alpha = 0.5f),
                                disabledActiveTrackColor = textColor.copy(alpha = 0.5f),
                                disabledInactiveTrackColor = textColor.copy(alpha = 0.2f)
                            ),
                            modifier = Modifier.fillMaxWidth().height(28.dp)
                        )
                        val durText = if (active && (playbackState.playing || playbackState.positionMs > 0)) {
                            "${DateFormatters.formatDuration(posSec)} / ${DateFormatters.formatDuration(totalSec)}"
                        } else {
                            DateFormatters.formatDuration(totalSec)
                        }
                        Text(durText, style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    }
                    TextButton(
                        onClick = onCycleAudioSpeed,
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("audio_speed_${message.id}")
                    ) {
                        Text("${playbackState.speed}x", color = textColor, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (active && !playbackState.error.isNullOrBlank()) {
                    Text(playbackState.error, style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.85f))
                }
                if (downloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        color = textColor,
                        trackColor = textColor.copy(alpha = 0.25f),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
                if (aiEnabled && canTriggerAudio) {
                    TextButton(
                        onClick = { onTranscribeAudio(message) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("audio_transcribe_${message.id}")
                    ) {
                        Text("Transcribe with AI", color = textColor.copy(alpha = 0.9f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        MessageType.DOCUMENT -> {
            val isCached = readyFile != null
            val sizeText = message.mediaSizeBytes?.takeIf { it > 0L }?.let { DateFormatters.formatFileSize(it) }.orEmpty()
            val subText = when {
                downloadProgress != null -> if (message.e2eeMediaEncrypted) "Decrypting ${(downloadProgress * 100f).roundToInt()}%…" else "Downloading ${(downloadProgress * 100f).roundToInt()}%…"
                isCached -> listOfNotNull(sizeText.ifBlank { null }, "Tap to open").joinToString(" · ")
                message.e2eeMediaEncrypted -> listOfNotNull(sizeText.ifBlank { null }, "Tap to decrypt & open").joinToString(" · ")
                else -> listOfNotNull(sizeText.ifBlank { null }, "Tap to download").joinToString(" · ")
            }
            Column(
                modifier = Modifier
                    .widthIn(min = 210.dp, max = 276.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = (safeUrl != null || isCached) && downloadProgress == null) {
                        onDownloadAndOpenDocument(message)
                    }
                    .padding(vertical = 4.dp)
                    .testTag("remote_document_${message.id}"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Description, contentDescription = null, tint = textColor, modifier = Modifier.size(26.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title ?: "Document",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = textColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(subText, style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    }
                    Icon(
                        imageVector = if (isCached) Icons.Outlined.OpenInNew else Icons.Outlined.Download,
                        contentDescription = stringResource(R.string.media_open_document),
                        tint = textColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (downloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        color = textColor,
                        trackColor = textColor.copy(alpha = 0.25f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (message.body.isNotBlank()) {
                    Text(message.body, style = MaterialTheme.typography.bodyMedium, color = textColor)
                }
            }
        }

        else -> {
            if (message.body.isNotBlank()) {
                Text(message.body, style = MaterialTheme.typography.bodyMedium, color = textColor)
            }
        }
    }
}

@Composable
fun RemoteImageViewerDialog(
    imageModel: Any,
    title: String,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        scale = nextScale
        offset = if (nextScale <= 1.01f) Offset.Zero else offset + panChange
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
                    .transformable(state = transformState)
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("remote_image_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close viewer", tint = Color.White)
                }
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun VideoPlayerDialog(
    videoUrl: String,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val mediaUri = remember(videoUrl, context) {
        if (Validators.isSafeMediaUrl(videoUrl)) {
            Uri.parse(videoUrl)
        } else {
            runCatching {
                val root = MediaFileStager.sharedCacheDir(context).canonicalPath + File.separator
                val candidate = File(videoUrl)
                if (candidate.canonicalPath.startsWith(root) && candidate.exists() && candidate.isFile) {
                    Uri.fromFile(candidate)
                } else null
            }.getOrNull()
        }
    }
    val exoPlayer = remember(mediaUri) {
        if (mediaUri == null) null
        else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (exoPlayer != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "Blocked video from untrusted source.",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("video_player_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close video", tint = Color.White)
                }
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
