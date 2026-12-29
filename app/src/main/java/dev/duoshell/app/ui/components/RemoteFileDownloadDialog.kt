/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.ssh.formatDownloadByteSize
import dev.duoshell.app.ui.RemoteFileDownloadPhase
import dev.duoshell.app.ui.RemoteFileDownloadState
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.isRetryableDownloadFailure
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
internal fun RemoteFileDownloadDialog(
    state: RemoteFileDownloadState,
    onConfirmSave: () -> Unit,
    onRetryInspect: () -> Unit,
    onOpenNow: () -> Unit,
    onCancelOrDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isDownloading = state.phase is RemoteFileDownloadPhase.Downloading

    Dialog(
        onDismissRequest = {
            if (!isDownloading) onCancelOrDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isDownloading,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 460.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .liquidGlassPanel(
                            visualTheme = visualTheme,
                            intensity = intensity,
                            cornerRadius = 14.dp,
                            classicFill = tokens.panelBg,
                            classicBorder = tokens.border,
                            glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.94f),
                            topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.30f),
                            topSheenAlpha = 0.14f,
                            ambientAuroraOverlay = true,
                            strokeWidthDp = 1.2.dp
                        )
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DownloadDialogHeader(state.phase, strings, tokens, onCancelOrDismiss)
                    DownloadTargetSummaryCard(state, strings, tokens)
                    DownloadPhaseBody(state, strings, tokens)
                    DownloadDialogActions(
                        state = state,
                        strings = strings,
                        tokens = tokens,
                        onConfirmSave = onConfirmSave,
                        onRetryInspect = onRetryInspect,
                        onOpenNow = onOpenNow,
                        onCancelOrDismiss = onCancelOrDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadDialogHeader(
    phase: RemoteFileDownloadPhase,
    strings: AppStrings,
    tokens: DeckSurfaceTokens,
    onCancelOrDismiss: () -> Unit
) {
    val ssh = strings.ssh
    val title = when (phase) {
        is RemoteFileDownloadPhase.AwaitingConfirmation -> ssh.downloadConfirmTitle
        is RemoteFileDownloadPhase.Downloading -> ssh.downloadProgressTitle
        is RemoteFileDownloadPhase.Completed -> ssh.downloadDoneTitle
        is RemoteFileDownloadPhase.Failed -> ssh.downloadFailedTitle
    }
    val titleColor = when (phase) {
        is RemoteFileDownloadPhase.Completed -> tokens.successAccent
        is RemoteFileDownloadPhase.Failed -> tokens.dangerAccent
        else -> tokens.infoAccent
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = titleColor,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onCancelOrDismiss) {
            Text("✕", color = tokens.textSecondary)
        }
    }
}

@Composable
private fun DownloadTargetSummaryCard(state: RemoteFileDownloadState, strings: AppStrings, tokens: DeckSurfaceTokens) {
    val ssh = strings.ssh
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = state.fileName,
                color = tokens.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${ssh.downloadHostLabel}: ${state.hostLabel}",
                color = tokens.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = ssh.downloadRemotePathLabel,
                color = tokens.textMuted,
                fontSize = 10.sp
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 88.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = state.remotePath,
                    color = tokens.textPrimary,
                    fontFamily = LocalCyberMonoFont.current,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun DownloadPhaseBody(state: RemoteFileDownloadState, strings: AppStrings, tokens: DeckSurfaceTokens) {
    val ssh = strings.ssh
    when (val phase = state.phase) {
        is RemoteFileDownloadPhase.AwaitingConfirmation -> {
            AwaitingConfirmationBody(
                phase = phase,
                suppressedBurstCount = state.suppressedBurstCount,
                strings = strings,
                tokens = tokens
            )
        }
        is RemoteFileDownloadPhase.Downloading -> {
            val total = phase.totalBytes?.takeIf { it > 0L }
            val progressText = if (total != null) {
                "${formatDownloadByteSize(phase.bytesTransferred)} / ${formatDownloadByteSize(total)}"
            } else {
                formatDownloadByteSize(phase.bytesTransferred)
            }
            if (total != null) {
                val fraction = (phase.bytesTransferred.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = tokens.primaryAccent,
                    trackColor = tokens.border
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = tokens.primaryAccent,
                    trackColor = tokens.border
                )
            }
            Text(
                text = progressText,
                color = tokens.textSecondary,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 11.sp
            )
        }
        is RemoteFileDownloadPhase.Completed -> {
            Text(
                text = "${ssh.downloadSavedPrefix}${formatDownloadByteSize(phase.bytesTransferred)}",
                color = tokens.successAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (phase.openFailed) {
                Text(
                    text = ssh.downloadOpenFailedNotice,
                    color = tokens.warningAccent,
                    fontSize = 11.sp
                )
            }
        }
        is RemoteFileDownloadPhase.Failed -> {
            Text(
                text = strings.downloadErrorMessage(phase.reason),
                color = tokens.dangerAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            phase.detailMessage?.let { detail ->
                Text(
                    text = detail,
                    color = tokens.textSecondary,
                    fontFamily = LocalCyberMonoFont.current,
                    fontSize = 10.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AwaitingConfirmationBody(
    phase: RemoteFileDownloadPhase.AwaitingConfirmation,
    suppressedBurstCount: Int,
    strings: AppStrings,
    tokens: DeckSurfaceTokens
) {
    val ssh = strings.ssh
    Text(
        text = ssh.downloadConfirmNotice,
        color = tokens.textSecondary,
        fontSize = 11.sp
    )
    when {
        phase.inspectingMetadata -> {
            Text(
                text = ssh.downloadCheckingInfo,
                color = tokens.infoAccent,
                fontSize = 11.sp
            )
        }
        phase.metadataError != null -> {
            Text(
                text = strings.downloadErrorMessage(phase.metadataError),
                color = tokens.dangerAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            phase.metadataErrorDetail?.let { detail ->
                Text(
                    text = detail,
                    color = tokens.textSecondary,
                    fontFamily = LocalCyberMonoFont.current,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        phase.fileSizeBytes != null -> {
            val sizeLabel = "${ssh.downloadSizeLabel}: ${formatDownloadByteSize(phase.fileSizeBytes)}"
            val suffix = if (phase.isSymlink) " · ${ssh.downloadSymlinkBadge}" else ""
            Text(
                text = "$sizeLabel$suffix",
                color = tokens.textPrimary,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 11.sp
            )
        }
    }
    if (suppressedBurstCount > 0) {
        Text(
            text = "${ssh.downloadSuppressedPrefix}$suppressedBurstCount${ssh.downloadSuppressedSuffix}",
            color = tokens.warningAccent,
            fontSize = 10.sp
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun DownloadDialogActions(
    state: RemoteFileDownloadState,
    strings: AppStrings,
    tokens: DeckSurfaceTokens,
    onConfirmSave: () -> Unit,
    onRetryInspect: () -> Unit,
    onOpenNow: () -> Unit,
    onCancelOrDismiss: () -> Unit
) {
    val ssh = strings.ssh
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val secondaryLabel = when (state.phase) {
            is RemoteFileDownloadPhase.Completed -> strings.common.done
            is RemoteFileDownloadPhase.Failed -> strings.common.close
            else -> strings.common.cancel
        }
        OutlinedButton(
            onClick = onCancelOrDismiss,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(text = secondaryLabel, color = tokens.textUtility, fontSize = 12.sp)
        }

        when (val phase = state.phase) {
            is RemoteFileDownloadPhase.AwaitingConfirmation -> {
                if (phase.metadataError != null) {
                    if (isRetryableDownloadFailure(phase.metadataError)) {
                        Button(
                            onClick = onRetryInspect,
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(ssh.downloadRetryCheckButton, color = tokens.onPrimaryAccent, fontSize = 12.sp)
                        }
                    }
                } else {
                    val enabled = !phase.inspectingMetadata && !phase.awaitingSavePicker
                    Button(
                        onClick = onConfirmSave,
                        enabled = enabled,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(ssh.downloadSaveButton, color = tokens.onPrimaryAccent, fontSize = 12.sp)
                    }
                }
            }
            is RemoteFileDownloadPhase.Downloading -> Unit
            is RemoteFileDownloadPhase.Completed -> {
                Button(
                    onClick = onOpenNow,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(ssh.downloadOpenNowButton, color = tokens.onPrimaryAccent, fontSize = 12.sp)
                }
            }
            is RemoteFileDownloadPhase.Failed -> {
                if (phase.retryable) {
                    Button(
                        onClick = onRetryInspect,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(strings.common.retry, color = tokens.onPrimaryAccent, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
