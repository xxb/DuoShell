/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.ssh.EndpointParseResult
import dev.duoshell.app.ssh.isDuplicateFallbackEntry
import dev.duoshell.app.ssh.moveFallbackHost
import dev.duoshell.app.ssh.parseEndpointSpec
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private data class FallbackRowUiState(
    val index: Int,
    val totalCount: Int,
    val value: String,
    val primaryPort: Int,
    val isDuplicate: Boolean
)

@Composable
internal fun FallbackCountBadge(count: Int, accentColor: Color, strings: AppStrings) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accentColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
    ) {
        Text(
            text = "+$count${strings.ssh.fallbackCountSuffix}",
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun FallbackHostsEditorSection(
    fallbackHosts: List<String>,
    primaryHost: String,
    primaryPort: Int,
    accentColor: Color,
    onFallbackHostsChange: (List<String>) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.ssh.fallbackSectionTitle,
                color = tokens.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { onFallbackHostsChange(fallbackHosts + "") },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    strings.ssh.fallbackAddButton,
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (fallbackHosts.isEmpty()) {
            val suffix = if (strings.effectiveLanguage == AppLanguage.EN) ")" else "）"
            Text(
                text = "${strings.ssh.fallbackEmptyHintPrefix}$primaryPort$suffix",
                color = tokens.textMuted,
                fontSize = 11.sp
            )
        } else {
            fallbackHosts.forEachIndexed { idx, entry ->
                val isDup = isDuplicateFallbackEntry(
                    rawEntry = entry,
                    primaryHost = primaryHost,
                    primaryPort = primaryPort,
                    previousEntries = fallbackHosts.take(idx)
                )
                FallbackHostRow(
                    rowState = FallbackRowUiState(idx, fallbackHosts.size, entry, primaryPort, isDup),
                    onValueChange = { updated ->
                        onFallbackHostsChange(fallbackHosts.toMutableList().apply { set(idx, updated) })
                    },
                    onMove = { delta ->
                        onFallbackHostsChange(moveFallbackHost(fallbackHosts, idx, delta))
                    },
                    onDelete = {
                        onFallbackHostsChange(fallbackHosts.toMutableList().apply { removeAt(idx) })
                    }
                )
            }
        }
    }
}

@Composable
private fun FallbackHostRow(
    rowState: FallbackRowUiState,
    onValueChange: (String) -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val parsed = parseEndpointSpec(rowState.value)
    val invalid = parsed as? EndpointParseResult.Invalid
    val errorMsg = invalid?.let { strings.endpointErrorMessage(it.errorKind, it.errorMessage) }
    val supportingContent: (@Composable () -> Unit)? = when {
        errorMsg != null -> ({ Text(errorMsg, fontSize = 10.sp) })
        rowState.isDuplicate -> (
            {
                Text(strings.ssh.fallbackDuplicateHint, color = tokens.warningAccent, fontSize = 10.sp)
            }
            )
        parsed is EndpointParseResult.Valid && parsed.explicitPort == null -> (
            {
                Text(
                    "${strings.ssh.fallbackInheritPortPrefix}${rowState.primaryPort}",
                    color = tokens.textMuted,
                    fontSize = 10.sp
                )
            }
            )
        else -> null
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "#${rowState.index + 1}",
            color = tokens.textMuted,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(top = 18.dp, end = 2.dp)
        )
        OutlinedTextField(
            value = rowState.value,
            onValueChange = onValueChange,
            placeholder = { Text(strings.ssh.fallbackRowPlaceholder, fontSize = 11.sp) },
            isError = errorMsg != null,
            supportingText = supportingContent,
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            enabled = rowState.index > 0,
            onClick = { onMove(-1) },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier.padding(top = 8.dp).defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("↑", fontSize = 13.sp)
        }
        TextButton(
            enabled = rowState.index < rowState.totalCount - 1,
            onClick = { onMove(1) },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier.padding(top = 8.dp).defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("↓", fontSize = 13.sp)
        }
        TextButton(
            onClick = onDelete,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier.padding(top = 8.dp).defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("✕", color = tokens.dangerAccent, fontSize = 12.sp)
        }
    }
}
