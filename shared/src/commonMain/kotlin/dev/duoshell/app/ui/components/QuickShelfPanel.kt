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
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private data class ShelfChipColors(
    val bg: Color,
    val border: Color,
    val fg: Color
)

@Composable
fun QuickShelfPanel(entries: List<QuickShelfEntry>, callbacks: QuickShelfCallbacks, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val strings = LocalAppStrings.current
    var directSend by rememberSaveable { mutableStateOf(false) }

    val panelBg = if (isGlass) NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f) else tokens.deckBg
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
                    callbacks.onMarkInteraction()
                    directSend = !directSend
                }
            )
        }
        QuickShelfCapsulesFlow(directSend, isGlass, intensity, callbacks)
        QuickShelfHistorySection(entries, isGlass, intensity, callbacks)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickShelfCapsulesFlow(
    directSend: Boolean,
    isGlass: Boolean,
    intensity: Float,
    callbacks: QuickShelfCallbacks
) {
    val strings = LocalAppStrings.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (capsule in QuickShelfLogic.DEFAULT_CAPSULES) {
            val accent = capsule.action is QuickShelfCapsuleAction.TextCommand && directSend
            QuickShelfCapsulePill(
                label = strings.quickShelfCapsuleLabel(capsule.id, capsule.label),
                accent = accent,
                isGlass = isGlass,
                intensity = intensity,
                onClick = {
                    callbacks.onMarkInteraction()
                    when (val act = capsule.action) {
                        is QuickShelfCapsuleAction.TextCommand -> callbacks.onTriggerTextCommand(act.text, directSend)
                        is QuickShelfCapsuleAction.ControlBytes -> callbacks.onSendControlBytes(act.bytes)
                        QuickShelfCapsuleAction.ClearScreen -> callbacks.onClearScreen()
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
                    callbacks.onMarkInteraction()
                    modeSwitch.onSelectMode(modeSwitch.activeMode.nextCycle())
                }
            )
        }
    }
}

@Composable
private fun QuickShelfHistorySection(
    entries: List<QuickShelfEntry>,
    isGlass: Boolean,
    intensity: Float,
    callbacks: QuickShelfCallbacks
) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val strings = LocalAppStrings.current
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
            color = if (isGlass) NeonGlassColors.InkUtilitySub.copy(alpha = 0.72f) else tokens.textMuted,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    } else {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (entry in entries) {
                ShelfHistoryRow(entry, isGlass, intensity) {
                    callbacks.onMarkInteraction()
                    callbacks.onInsertShelfText(entry.text)
                }
            }
        }
    }
}

@Composable
private fun ShelfModeToggleChip(directSend: Boolean, isGlass: Boolean, onClick: () -> Unit) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val colors = resolveShelfModeColors(directSend, isGlass, tokens)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(colors.bg)
            .border(0.8.dp, colors.border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp)
    ) {
        val strings = LocalAppStrings.current
        Text(
            text = if (directSend) strings.overlays.shelfModeDirectSend else strings.overlays.shelfModeFill,
            color = colors.fg,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 10.5.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun resolveShelfModeColors(directSend: Boolean, isGlass: Boolean, tokens: DeckSurfaceTokens): ShelfChipColors =
    when {
        directSend && isGlass -> ShelfChipColors(
            bg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.85f),
            border = Color(0xFFE8FDFF),
            fg = NeonGlassColors.ActiveCyanInk
        )
        directSend -> ShelfChipColors(
            bg = if (tokens.isLight) tokens.warningBg else CyberColors.CyberAmber.copy(alpha = 0.24f),
            border = tokens.warningAccent,
            fg = tokens.warningAccent
        )
        isGlass -> ShelfChipColors(
            bg = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.65f),
            border = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.42f),
            fg = NeonGlassColors.NeonCyan
        )
        else -> ShelfChipColors(bg = tokens.cardBg, border = tokens.border, fg = tokens.textPrimary)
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
    val colors = resolveQuickShelfCapsuleColors(accent, isGlass, intensity, tokens)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bg)
            .border(0.8.dp, colors.border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = label,
            color = colors.fg,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun resolveQuickShelfCapsuleColors(
    accent: Boolean,
    isGlass: Boolean,
    intensity: Float,
    tokens: DeckSurfaceTokens
): ShelfChipColors = when {
    accent && isGlass -> ShelfChipColors(
        bg = NeonGlassColors.NeonCyan.copy(alpha = 0.22f),
        border = NeonGlassColors.NeonCyan.copy(alpha = 0.78f),
        fg = NeonGlassColors.NeonCyan
    )
    accent -> ShelfChipColors(
        bg = if (tokens.isLight) tokens.warningBg else CyberColors.CyberAmber.copy(alpha = 0.16f),
        border = tokens.warningAccent.copy(alpha = 0.82f),
        fg = tokens.warningAccent
    )
    isGlass -> ShelfChipColors(
        bg = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.66f),
        border = NeonGlassColors.NeonCyanSoft.copy(alpha = (0.30f + 0.18f * intensity).coerceIn(0f, 0.70f)),
        fg = NeonGlassColors.InkUtility
    )
    else -> ShelfChipColors(bg = tokens.keyBase, border = tokens.border, fg = tokens.textPrimary)
}

private fun resolveShelfHistoryRowColors(
    isPath: Boolean,
    isGlass: Boolean,
    intensity: Float,
    tokens: DeckSurfaceTokens
): ShelfChipColors = ShelfChipColors(
    bg = if (isGlass) NeonGlassColors.GlassUtilityBase.copy(alpha = 0.50f) else tokens.cardBg,
    border = if (isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = (0.24f + 0.14f * intensity).coerceIn(0f, 0.55f))
    } else {
        tokens.border
    },
    fg = when {
        isPath && isGlass -> NeonGlassColors.NeonCyan
        isPath -> tokens.infoAccent
        isGlass -> NeonGlassColors.InkUtilitySub
        else -> tokens.warningAccent
    }
)

@Composable
private fun ShelfHistoryRow(entry: QuickShelfEntry, isGlass: Boolean, intensity: Float, onClick: () -> Unit) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val isPath = entry.kind == QuickShelfEntryKind.PATH
    val colors = resolveShelfHistoryRowColors(isPath, isGlass, intensity, tokens)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(colors.bg)
            .border(0.7.dp, colors.border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isPath) {
                LocalAppStrings.current.overlays.shelfBadgePath
            } else {
                LocalAppStrings.current.overlays.shelfBadgeClip
            },
            color = colors.fg,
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
            color = colors.fg,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.Bold
        )
    }
}
