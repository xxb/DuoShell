/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ime.duo.LocalKeyboardModeQuickSwitch
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

enum class QuickShelfEntryKind {
    PATH,
    CLIPBOARD
}

data class QuickShelfEntry(
    val text: String,
    val kind: QuickShelfEntryKind
)

internal sealed interface QuickShelfCapsuleAction {
    data class TextCommand(val text: String) : QuickShelfCapsuleAction
    data class ControlBytes(val bytes: ByteArray) : QuickShelfCapsuleAction
    data object ClearScreen : QuickShelfCapsuleAction
}

internal data class QuickShelfCapsule(
    val id: String,
    val label: String,
    val action: QuickShelfCapsuleAction
)

internal object QuickShelfLogic {
    const val MAX_SHELF_ENTRIES = 5

    val DEFAULT_CAPSULES: List<QuickShelfCapsule> = listOf(
        QuickShelfCapsule(
            id = "cmd_compact",
            label = "/compact",
            action = QuickShelfCapsuleAction.TextCommand("/compact")
        ),
        QuickShelfCapsule(
            id = "cmd_clear",
            label = "/clear",
            action = QuickShelfCapsuleAction.TextCommand("/clear")
        ),
        QuickShelfCapsule(
            id = "cmd_git_status",
            label = "git status",
            action = QuickShelfCapsuleAction.TextCommand("git status")
        ),
        QuickShelfCapsule(
            id = "ctrl_shift_tab",
            label = "⇧Tab",
            action = QuickShelfCapsuleAction.ControlBytes("\u001B[Z".toByteArray(Charsets.US_ASCII))
        ),
        QuickShelfCapsule(
            id = "ctrl_esc_twice",
            label = "Esc×2",
            action = QuickShelfCapsuleAction.ControlBytes("\u001B\u001B".toByteArray(Charsets.US_ASCII))
        ),
        QuickShelfCapsule(
            id = "ctrl_r_history",
            label = "^R 历史",
            action = QuickShelfCapsuleAction.ControlBytes("\u0012".toByteArray(Charsets.US_ASCII))
        ),
        QuickShelfCapsule(
            id = "ctrl_clear_screen",
            label = "清屏",
            action = QuickShelfCapsuleAction.ClearScreen
        )
    )

    fun shouldRecordClipboardText(text: String, isPasswordPromptActive: Boolean): Boolean {
        if (isPasswordPromptActive) return false
        if (text.isBlank()) return false
        if (text.any { it == '\u0000' }) return false
        return true
    }

    fun recordClipboardText(
        existing: List<String>,
        text: String,
        isPasswordPromptActive: Boolean = false,
        maxCount: Int = MAX_SHELF_ENTRIES
    ): List<String> {
        if (!shouldRecordClipboardText(text, isPasswordPromptActive)) return existing
        val cap = maxCount.coerceAtLeast(1)
        return buildList(cap) {
            add(text)
            for (item in existing) {
                if (item != text && size < cap) {
                    add(item)
                }
            }
        }
    }

    fun recordShelfEntry(
        existing: List<QuickShelfEntry>,
        text: String,
        kind: QuickShelfEntryKind,
        isPasswordPromptActive: Boolean = false,
        maxCount: Int = MAX_SHELF_ENTRIES
    ): List<QuickShelfEntry> {
        val candidate = if (kind == QuickShelfEntryKind.PATH) text.trim() else text
        val blocked = if (kind == QuickShelfEntryKind.CLIPBOARD) {
            !shouldRecordClipboardText(candidate, isPasswordPromptActive)
        } else {
            candidate.isBlank() || candidate.any { it == '\u0000' }
        }
        if (blocked) return existing
        val cap = maxCount.coerceAtLeast(1)
        return buildList(cap) {
            add(QuickShelfEntry(text = candidate, kind = kind))
            for (entry in existing) {
                if (entry.text != candidate && size < cap) {
                    add(entry)
                }
            }
        }
    }

    fun formatEntryPreview(text: String, kind: QuickShelfEntryKind, maxChars: Int = 34): String {
        val compact = text.replace('\r', ' ').replace('\n', ' ').trim()
        if (compact.length <= maxChars) return compact
        if (kind == QuickShelfEntryKind.PATH && compact.contains('/')) {
            val fileName = compact.substringAfterLast('/')
            if (fileName.isNotEmpty() && fileName.length + 2 < maxChars) {
                return "…/$fileName"
            }
        }
        return compact.take((maxChars - 1).coerceAtLeast(1)) + "…"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickShelfPanel(
    entries: List<QuickShelfEntry>,
    onTriggerTextCommand: (text: String, pressEnter: Boolean) -> Unit,
    onSendControlBytes: (bytes: ByteArray) -> Unit,
    onClearScreen: () -> Unit,
    onInsertShelfText: (text: String) -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    var directSend by rememberSaveable { mutableStateOf(false) }

    val panelBg = if (isGlass) {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f)
    } else {
        tokens.deckBg
    }
    val panelBorder = if (isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = (0.30f + 0.22f * intensity).coerceIn(0f, 0.72f))
    } else {
        tokens.border
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(panelBg)
            .border(0.9.dp, panelBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        val strings = LocalAppStrings.current
        // Header + safe fill vs direct submit toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.overlays.shelfTitle,
                color = if (isGlass) NeonGlassColors.NeonCyan else tokens.infoAccent,
                fontSize = with(density) { 10.dp.toSp() },
                lineHeight = with(density) { 12.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )

            ShelfModeToggleChip(
                directSend = directSend,
                isGlass = isGlass,
                onClick = {
                    onMarkInteraction()
                    directSend = !directSend
                }
            )
        }

        // Quick action capsules (CLI slash commands + control sequences)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (capsule in QuickShelfLogic.DEFAULT_CAPSULES) {
                val isTextCmd = capsule.action is QuickShelfCapsuleAction.TextCommand
                val accent = isTextCmd && directSend
                QuickShelfCapsulePill(
                    label = strings.quickShelfCapsuleLabel(capsule.id, capsule.label),
                    accent = accent,
                    isGlass = isGlass,
                    intensity = intensity,
                    onClick = {
                        onMarkInteraction()
                        when (val act = capsule.action) {
                            is QuickShelfCapsuleAction.TextCommand -> {
                                onTriggerTextCommand(act.text, directSend)
                            }
                            is QuickShelfCapsuleAction.ControlBytes -> {
                                onSendControlBytes(act.bytes)
                            }
                            QuickShelfCapsuleAction.ClearScreen -> {
                                onClearScreen()
                            }
                        }
                    }
                )
            }
            val modeSwitch = LocalKeyboardModeQuickSwitch.current
            if (modeSwitch != null) {
                QuickShelfCapsulePill(
                    label = "⌨ ${strings.keyboardModeLabel(modeSwitch.activeMode)}",
                    accent = modeSwitch.activeMode != KeyboardMode.INTEGRATED_DUOIME,
                    isGlass = isGlass,
                    intensity = intensity,
                    onClick = {
                        onMarkInteraction()
                        modeSwitch.onSelectMode(modeSwitch.activeMode.nextCycle())
                    }
                )
            }
        }

        // Unified recent uploaded paths & in-app clipboard copies
        Text(
            text = "${strings.overlays.shelfStagingHeaderPrefix} (${entries.size}/${QuickShelfLogic.MAX_SHELF_ENTRIES})",
            color = if (tokens.isLight) tokens.textSecondary else tokens.textMuted,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )

        if (entries.isEmpty()) {
            Text(
                text = strings.overlays.shelfEmptyHint,
                color = if (isGlass) {
                    NeonGlassColors.InkUtilitySub.copy(alpha = 0.72f)
                } else {
                    tokens.textMuted
                },
                fontSize = with(density) { 9.dp.toSp() },
                lineHeight = with(density) { 11.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                for (entry in entries) {
                    ShelfHistoryRow(
                        entry = entry,
                        isGlass = isGlass,
                        intensity = intensity,
                        onClick = {
                            onMarkInteraction()
                            onInsertShelfText(entry.text)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfModeToggleChip(directSend: Boolean, isGlass: Boolean, onClick: () -> Unit) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = when {
        directSend && isGlass -> NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.85f)
        directSend && tokens.isLight -> tokens.warningBg
        directSend -> CyberColors.CyberAmber.copy(alpha = 0.24f)
        isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.65f)
        else -> tokens.cardBg
    }
    val border = when {
        directSend && isGlass -> Color(0xFFE8FDFF)
        directSend -> tokens.warningAccent
        isGlass -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.42f)
        else -> tokens.border
    }
    val fg = when {
        directSend && isGlass -> NeonGlassColors.ActiveCyanInk
        directSend -> tokens.warningAccent
        isGlass -> NeonGlassColors.NeonCyan
        else -> tokens.textPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp)
    ) {
        val strings = LocalAppStrings.current
        Text(
            text = if (directSend) strings.overlays.shelfModeDirectSend else strings.overlays.shelfModeFill,
            color = fg,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 10.5.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun QuickShelfCapsulePill(
    label: String,
    accent: Boolean,
    isGlass: Boolean,
    intensity: Float,
    onClick: () -> Unit
) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = when {
        accent && isGlass -> NeonGlassColors.NeonCyan.copy(alpha = 0.22f)
        accent && tokens.isLight -> tokens.warningBg
        accent -> CyberColors.CyberAmber.copy(alpha = 0.16f)
        isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.66f)
        else -> tokens.keyBase
    }
    val border = when {
        accent && isGlass -> NeonGlassColors.NeonCyan.copy(alpha = 0.78f)
        accent -> tokens.warningAccent.copy(alpha = 0.82f)
        isGlass -> NeonGlassColors.NeonCyanSoft.copy(alpha = (0.30f + 0.18f * intensity).coerceIn(0f, 0.70f))
        else -> tokens.border
    }
    val fg = when {
        accent && isGlass -> NeonGlassColors.NeonCyan
        accent -> tokens.warningAccent
        isGlass -> NeonGlassColors.InkUtility
        else -> tokens.textPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ShelfHistoryRow(entry: QuickShelfEntry, isGlass: Boolean, intensity: Float, onClick: () -> Unit) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = if (isGlass) {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.50f)
    } else {
        tokens.cardBg
    }
    val border = if (isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = (0.24f + 0.14f * intensity).coerceIn(0f, 0.55f))
    } else {
        tokens.border
    }
    val badgeColor = when {
        entry.kind == QuickShelfEntryKind.PATH && isGlass -> NeonGlassColors.NeonCyan
        entry.kind == QuickShelfEntryKind.PATH -> tokens.infoAccent
        isGlass -> NeonGlassColors.InkUtilitySub
        else -> tokens.warningAccent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.7.dp, border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (entry.kind == QuickShelfEntryKind.PATH) {
                LocalAppStrings.current.overlays.shelfBadgePath
            } else {
                LocalAppStrings.current.overlays.shelfBadgeClip
            },
            color = badgeColor,
            fontSize = with(density) { 8.5.dp.toSp() },
            lineHeight = with(density) { 10.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = QuickShelfLogic.formatEntryPreview(entry.text, entry.kind),
            color = tokens.textPrimary,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "↳",
            color = badgeColor,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.Bold
        )
    }
}
