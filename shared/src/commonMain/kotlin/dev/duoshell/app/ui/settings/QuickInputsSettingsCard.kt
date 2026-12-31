/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens

/**
 * Editable frequent-inputs list for DuoIME's top shortcut bar (short-tap inserts text,
 * long-press submits text + Enter).
 */
@Composable
fun ShortcutBarQuickInputsCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val monoFont = LocalCyberMonoFont.current
    val currentItems = settings.imeQuickInputs
    var draft by remember { mutableStateOf("") }
    val cleanDraft = AppSettings.sanitizeImeQuickInputs(listOf(draft)).firstOrNull().orEmpty()
    val canAdd = cleanDraft.isNotEmpty() &&
        cleanDraft !in currentItems &&
        currentItems.size < AppSettings.MAX_IME_QUICK_INPUTS

    fun commitDraft() {
        if (!canAdd) return
        onUpdate { it.copy(imeQuickInputs = AppSettings.sanitizeImeQuickInputs(it.imeQuickInputs + cleanDraft)) }
        draft = ""
    }

    val summaryPreview = if (currentItems.isEmpty()) {
        strings.systemIme.quickInputsEmptyHint
    } else {
        currentItems.joinToString(" · ")
    }

    SettingsCollapsibleCard(
        title = strings.systemIme.quickInputsSectionTitle,
        subtitle = summaryPreview
    ) {
        if (currentItems != AppSettings.DEFAULT_IME_QUICK_INPUTS) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = { onUpdate { it.copy(imeQuickInputs = AppSettings.DEFAULT_IME_QUICK_INPUTS) } },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = strings.systemIme.quickInputsResetDefaults,
                        color = tokens.primaryAccent,
                        fontSize = 11.sp
                    )
                }
            }
        }
        Text(
            text = strings.systemIme.quickInputsSectionDesc,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        if (currentItems.isEmpty()) {
            Text(text = strings.systemIme.quickInputsEmptyHint, color = tokens.textSecondary, fontSize = 11.sp)
        } else {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                currentItems.forEachIndexed { index, item ->
                    QuickInputItemRow(
                        item = item,
                        canMoveUp = index > 0,
                        canMoveDown = index < currentItems.lastIndex,
                        visualTheme = settings.visualTheme,
                        onMoveUp = {
                            onUpdate { s ->
                                val list = s.imeQuickInputs.toMutableList()
                                if (index in 1 until list.size) {
                                    val prev = list[index - 1]
                                    list[index - 1] = list[index]
                                    list[index] = prev
                                }
                                s.copy(imeQuickInputs = list)
                            }
                        },
                        onMoveDown = {
                            onUpdate { s ->
                                val list = s.imeQuickInputs.toMutableList()
                                if (index in 0 until list.lastIndex) {
                                    val next = list[index + 1]
                                    list[index + 1] = list[index]
                                    list[index] = next
                                }
                                s.copy(imeQuickInputs = list)
                            }
                        },
                        onDelete = {
                            onUpdate { s -> s.copy(imeQuickInputs = s.imeQuickInputs.filterNot { it == item }) }
                        }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                placeholder = {
                    Text(text = strings.systemIme.quickInputsPlaceholder, fontSize = 12.sp, fontFamily = monoFont)
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitDraft() }),
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = ::commitDraft,
                enabled = canAdd,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = tokens.primaryAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(strings.systemIme.quickInputsAddAction, fontSize = 12.sp)
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun QuickInputItemRow(
    item: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    visualTheme: DeckVisualTheme,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(visualTheme)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = tokens.keyBase,
        border = BorderStroke(1.dp, tokens.border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = item,
                color = tokens.textPrimary,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.semantics { contentDescription = strings.systemIme.quickInputsMoveUpDesc }
            ) {
                Text("↑", fontSize = 12.sp)
            }
            TextButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.semantics { contentDescription = strings.systemIme.quickInputsMoveDownDesc }
            ) {
                Text("↓", fontSize = 12.sp)
            }
            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.semantics { contentDescription = strings.systemIme.quickInputsDeleteDesc }
            ) {
                Text("✕", color = tokens.dangerAccent, fontSize = 12.sp)
            }
        }
    }
}
