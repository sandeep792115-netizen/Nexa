package com.example.nexa.feature.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.nexa.core.crypto.PeerVerificationInfo
import com.example.nexa.core.design.LocalNexaColors

data class PeerVerificationUiState(
    val peerUid: String,
    val loading: Boolean = true,
    val info: PeerVerificationInfo? = null,
    val error: String? = null,
    val updating: Boolean = false
)

@Composable
fun SafetyNumberDialog(
    state: PeerVerificationUiState,
    peerDisplayName: String,
    onDismiss: () -> Unit,
    onUpdateTrust: (verified: Boolean, acknowledgeChange: Boolean) -> Unit,
    onRetry: () -> Unit
) {
    val nexaColors = LocalNexaColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            val icon = when {
                state.info?.keyChanged == true -> Icons.Outlined.WarningAmber
                state.info?.verified == true -> Icons.Outlined.VerifiedUser
                else -> Icons.Outlined.Lock
            }
            val tint = when {
                state.info?.keyChanged == true -> nexaColors.danger
                state.info?.verified == true -> nexaColors.online
                else -> MaterialTheme.colorScheme.primary
            }
            Icon(icon, contentDescription = null, tint = tint)
        },
        title = { Text("Verify safety number") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    state.loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                    state.error != null -> {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = nexaColors.danger
                        )
                        OutlinedButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("safety_number_retry")
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                    state.info != null -> {
                        val info = state.info
                        if (info.keyChanged) {
                            Surface(
                                color = nexaColors.danger.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = nexaColors.danger,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "$peerDisplayName's encryption key changed. This happens if they reinstalled Nexa or rotated keys, or if a server tried to substitute keys. Compare these digits out-of-band before sending.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = nexaColors.danger
                                    )
                                }
                            }
                        } else if (info.verified) {
                            Surface(
                                color = nexaColors.online.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        tint = nexaColors.online,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Verified with $peerDisplayName (key v${info.peerKeyVersion}).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = nexaColors.online,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Compare these 60 digits with $peerDisplayName in person or over another trusted channel. They must match exactly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val formattedDigits = formatSafetyNumberGrid(info.safetyNumber)
                        SelectionContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainer,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(vertical = 14.dp, horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = formattedDigits,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    lineHeight = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("safety_number_digits")
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Your key (v${info.myKeyVersion}): ${info.myFingerprint.take(24)}…",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "$peerDisplayName (v${info.peerKeyVersion}): ${info.peerFingerprint.take(24)}…",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = stringResource(R.string.e2ee_protocol_details),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(2.dp))
                        if (info.keyChanged) {
                            Button(
                                onClick = { onUpdateTrust(true, true) },
                                enabled = !state.updating,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("safety_number_accept_verified")
                            ) {
                                Text("Accept new key & mark verified")
                            }
                            OutlinedButton(
                                onClick = { onUpdateTrust(false, true) },
                                enabled = !state.updating,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("safety_number_accept_unverified")
                            ) {
                                Text("Accept without verifying")
                            }
                        } else if (info.verified) {
                            OutlinedButton(
                                onClick = { onUpdateTrust(false, true) },
                                enabled = !state.updating,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("safety_number_unverify")
                            ) {
                                Text("Remove verification")
                            }
                        } else {
                            Button(
                                onClick = { onUpdateTrust(true, true) },
                                enabled = !state.updating,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("safety_number_verify")
                            ) {
                                Text("Mark as verified")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("safety_number_close")) {
                Text("Close")
            }
        }
    )
}

private fun formatSafetyNumberGrid(raw: String): String {
    val digits = raw.filter(Char::isDigit)
    if (digits.isEmpty()) return raw
    return digits.chunked(5).chunked(4).joinToString("\n") { it.joinToString("  ") }
}
