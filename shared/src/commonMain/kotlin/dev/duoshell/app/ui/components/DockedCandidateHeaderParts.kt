/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity

/**
 * Compact header bar shown in place of [DockedCandidateSingleRowStrip] while the temporary 4-row
 * candidate grid covers the keypad area, exposing page controls, scheme/variant, backspace, collapse, and clear.
 */
@Composable
fun DockedCandidateExpandedHeader(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val touchSwallow = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 3.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = 10.dp,
                classicFill = palette.classicFill,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassFill,
                topLeftRim = palette.topLeftRim,
                bottomRightRim = palette.bottomRightRim,
                topSheenAlpha = 0.14f,
                ambientAuroraOverlay = themeStyle.isGlass,
                strokeWidthDp = 1.1.dp
            )
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        val compactWidth = maxWidth < 460.dp
        val pillHeightDp = (maxHeight - 4.dp).coerceIn(24.dp, 34.dp)
        val expandedPreEditScroll = rememberScrollState()
        LaunchedEffect(imeSnapshot.formattedPreEdit) {
            expandedPreEditScroll.scrollTo(expandedPreEditScroll.maxValue)
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
                    .horizontalScroll(expandedPreEditScroll)
            ) {
                Text(
                    text = imeSnapshot.formattedPreEdit,
                    color = palette.preEditColor,
                    fontSize = if (compactWidth) 12.sp else 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
            ExpandedHeaderActionPills(
                imeSnapshot = imeSnapshot,
                modifiers = modifiers,
                compactWidth = compactWidth,
                pillHeightDp = pillHeightDp,
                callbacks = callbacks
            )
        }
    }
}

@Composable
private fun ExpandedHeaderActionPills(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    compactWidth: Boolean,
    pillHeightDp: Dp,
    callbacks: DeckCandidateActions
) {
    val strings = LocalAppStrings.current
    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val pageLabel = "${imeSnapshot.candidatePage + 1}/${imeSnapshot.totalPages.coerceAtLeast(1)}"
    val schemeLabel = strings.localizeChineseBadge(modifiers.chineseBadge)
    val variantLabel = strings.variantChipLabel(imeSnapshot.variant)
    val collapseDesc = strings.deck.candidateCollapseContentDesc
    val backspaceDesc = strings.deck.candidateBackspaceContentDesc
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (compactWidth) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = pageLabel,
            color = palette.pageLabelColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        if (!compactWidth) {
            HeaderControlPill(
                label = schemeLabel,
                themeStyle = themeStyle,
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleScheme
            )
            HeaderControlPill(
                label = variantLabel,
                themeStyle = themeStyle,
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleVariant
            )
        }
        Box(modifier = Modifier.semantics { contentDescription = backspaceDesc }) {
            HeaderControlPill(
                label = "⌫",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(
                    minWidthDp = 38.dp,
                    fontSizeSp = 14.sp,
                    horizontalPaddingDp = 8.dp,
                    onLongClick = callbacks.onClearPreEdit
                ),
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onBackspacePreEdit
            )
        }
        Box(modifier = Modifier.semantics { contentDescription = collapseDesc }) {
            HeaderControlPill(
                label = "▴",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(
                    highlighted = true,
                    minWidthDp = if (compactWidth) 46.dp else 54.dp,
                    fontSizeSp = 18.sp,
                    horizontalPaddingDp = 12.dp
                ),
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleExpanded
            )
        }
    }
}

@Composable
fun DockedAsciiBypassIndicatorChip(
    chineseBadge: String,
    compactHeight: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val themeStyle = CandidateBarThemeStyle(visualTheme = visualTheme, intensity = intensity)
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val localizedBadge = strings.localizeChineseBadge(chineseBadge)
    val label = if (localizedBadge.isNotBlank()) "ASCII · $localizedBadge ✕" else "ASCII ✕"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .padding(top = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = 10.dp,
                classicFill = palette.classicFill,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassFill,
                topLeftRim = palette.topLeftRim,
                bottomRightRim = palette.bottomRightRim,
                topSheenAlpha = 0.14f,
                ambientAuroraOverlay = themeStyle.isGlass,
                strokeWidthDp = 1.dp
            )
            .clickable(onClick = onCancel)
            .padding(horizontal = 10.dp, vertical = if (compactHeight) 3.dp else 4.dp)
    ) {
        Text(
            text = label,
            color = palette.preEditColor,
            fontSize = if (compactHeight) 11.sp else 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}
