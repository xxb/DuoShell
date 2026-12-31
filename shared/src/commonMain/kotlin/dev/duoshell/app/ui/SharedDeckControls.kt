/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.MultiTouchDeckGrid
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
fun BoundMultiTouchDeckGrid(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    bindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier,
    layoutOptions: DeckGridLayoutOptions = DeckGridLayoutOptions()
) {
    CompositionLocalProvider(
        LocalKeySoundStyle provides bindings.soundStyle,
        LocalBandInstrumentConfig provides bindings.bandConfig
    ) {
        MultiTouchDeckGrid(
            rows = rows,
            modifiers = modifiers,
            hapticEnabled = bindings.hapticEnabled,
            swipeUpEnabled = bindings.swipeUpEnabled,
            onKeyDown = bindings.onKeyDown,
            onKeyUp = bindings.onKeyUp,
            onKeyRepeat = bindings.onKeyRepeat,
            onKeySwipeUpAdjust = bindings.onKeySwipeUpAdjust,
            typeface = bindings.typeface,
            hapticStrength = bindings.hapticStrength,
            soundEnabled = bindings.soundEnabled,
            soundVolume = bindings.soundVolume,
            feedbackController = bindings.feedbackController,
            onStrikeContact = bindings.onStrikeContact,
            onKeyStrikeAnchor = bindings.onKeyStrikeAnchor,
            spacebarScrubEnabled = bindings.spacebarScrubEnabled,
            onCancelDeferredKey = bindings.onCancelDeferredKey,
            onHorizontalStep = bindings.onHorizontalStep,
            modifier = modifier,
            keySessionListener = bindings.keySessionListener,
            invertFlickDirection = bindings.invertFlickDirection,
            chineseQwertySwipeDownEnglish = bindings.chineseQwertySwipeDownEnglish,
            onKeyFlickPreviewChanged = bindings.onKeyFlickPreviewChanged,
            onKeyFlick = bindings.onKeyFlick,
            rowHeightWeights = layoutOptions.rowHeightWeights,
            hiddenLeftColumnRowCount = layoutOptions.hiddenLeftColumnRowCount,
            occludedActions = layoutOptions.occludedActions,
            occluded = layoutOptions.occluded
        )
    }
}

@Composable
fun DeckKeypadZone(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    heightDp: Float,
    gridBindings: DeckKeyGridBindings,
    hiddenLeftColumnRowCount: Int = 0
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .padding(horizontal = 2.dp, vertical = 2.dp)
    ) {
        BoundMultiTouchDeckGrid(
            rows = rows,
            modifiers = modifiers,
            bindings = gridBindings,
            layoutOptions = DeckGridLayoutOptions(hiddenLeftColumnRowCount = hiddenLeftColumnRowCount)
        )
    }
}

@Composable
fun BottomOffsetStepperPill(
    bottomPaddingDp: Float,
    onAdjustBottomPadding: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 7.dp,
                classicFill = tokens.warningBg,
                classicBorder = if (tokens.isLight) tokens.warningAccent.copy(alpha = 0.45f) else Color.Transparent,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.56f),
                topLeftRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.55f),
                bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                topSheenAlpha = 0.14f
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${strings.deck.bottomLiftPrefix}${bottomPaddingDp.toInt()}dp",
            color = if (isGlass) NeonGlassColors.NeonPinkSoft else tokens.warningAccent,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontFamily = LocalCyberMonoFont.current
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "[-8]",
                color = tokens.textPrimary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = LocalCyberMonoFont.current,
                modifier = Modifier.clickable { onAdjustBottomPadding(-8f) }
            )
            Text(
                text = "[+8]",
                color = tokens.textPrimary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = LocalCyberMonoFont.current,
                modifier = Modifier.clickable { onAdjustBottomPadding(8f) }
            )
        }
    }
}

@Composable
fun AuxStripToggleBar(collapsed: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val label = if (collapsed) strings.deck.auxStripRestore else strings.deck.auxStripCollapse
    val textColor = if (collapsed) tokens.selectedText else tokens.textSecondary
    val classicFill = if (collapsed) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.72f)
    val classicBorder = if (tokens.isLight) tokens.border else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 6.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.44f),
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.25f),
                topSheenAlpha = 0.10f
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
