/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

internal data class T9SyllableRailVisuals(
    val containerFill: Color,
    val containerBorder: Color,
    val glassContainerFill: Color,
    val glassContainerRim: Color,
    val dividerColor: Color,
    val pressedFill: Color,
    val pressedInk: Color,
    val optionInk: Color,
    val lockedInk: Color,
    val underlineLocked: Boolean
)

internal fun resolveT9SyllableRailVisuals(themeStyle: CandidateBarThemeStyle): T9SyllableRailVisuals {
    val k = themeStyle.intensity
    return when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> T9SyllableRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = NeonGlassColors.GlassCard.copy(alpha = 0.72f),
            glassContainerRim = NeonGlassColors.NeonCyanSoft.copy(alpha = (0.34f + 0.18f * k).coerceIn(0f, 0.70f)),
            dividerColor = Color(0xFF66F2FF).copy(alpha = 0.18f),
            pressedFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.24f),
            pressedInk = NeonGlassColors.InkUtility,
            optionInk = NeonGlassColors.NeonCyan,
            lockedInk = NeonGlassColors.NeonPinkSoft,
            underlineLocked = false
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> T9SyllableRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = CyberColors.KeyFunction,
            glassContainerRim = CyberColors.KeyBorder,
            dividerColor = CyberColors.KeyBorder.copy(alpha = 0.65f),
            pressedFill = CyberColors.KeyPressed,
            pressedInk = CyberColors.TextPrimary,
            optionInk = CyberColors.CyberCyan,
            lockedInk = CyberColors.NeonGreen,
            underlineLocked = false
        )
        DeckVisualTheme.PAPER_PARCHMENT -> T9SyllableRailVisuals(
            containerFill = ParchmentColors.KeyFn,
            containerBorder = ParchmentColors.Border,
            glassContainerFill = ParchmentColors.KeyFn,
            glassContainerRim = ParchmentColors.Border,
            dividerColor = ParchmentColors.Border.copy(alpha = 0.55f),
            pressedFill = ParchmentColors.KeyPressed,
            pressedInk = ParchmentColors.TextPrimary,
            optionInk = ParchmentColors.ImeAccent,
            lockedInk = ParchmentColors.ActiveAccent,
            underlineLocked = false
        )
        DeckVisualTheme.EINK_MONOCHROME -> T9SyllableRailVisuals(
            containerFill = EinkMonochromeColors.KeyFn,
            containerBorder = EinkMonochromeColors.PureBlack,
            glassContainerFill = EinkMonochromeColors.KeyFn,
            glassContainerRim = EinkMonochromeColors.PureBlack,
            dividerColor = EinkMonochromeColors.PureBlack.copy(alpha = 0.28f),
            pressedFill = EinkMonochromeColors.KeyPressed,
            pressedInk = EinkMonochromeColors.PureWhite,
            optionInk = EinkMonochromeColors.PureBlack,
            lockedInk = EinkMonochromeColors.PureBlack,
            underlineLocked = true
        )
    }
}

private data class T9SyllableRowEntry(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit
)

/**
 * Quiet scrollable T9 Pinyin syllable selector matching the idle symbol rail container while
 * highlighting syllables cleanly through typography color (and underline on E-Ink).
 */
@Composable
internal fun T9SyllableVerticalColumn(
    imeSnapshot: LiteEngineSnapshot,
    onSelectSyllable: (String?) -> Unit,
    onUnlockSyllablesFrom: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val locked = imeSnapshot.lockedT9Syllables
    val options = imeSnapshot.t9SyllableOptions
    if (locked.isEmpty() && options.isEmpty()) return

    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val themeStyle = CandidateBarThemeStyle(visualTheme = visualTheme, intensity = intensity)
    val visuals = resolveT9SyllableRailVisuals(themeStyle)
    val touchSwallow = remember { MutableInteractionSource() }
    val cornerDp = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 9.2.dp else 7.dp
    val isEink = visualTheme == DeckVisualTheme.EINK_MONOCHROME
    val entries = buildList(locked.size + options.size) {
        locked.forEachIndexed { index, syl ->
            add(T9SyllableRowEntry(label = "$syl ×", selected = true) { onUnlockSyllablesFrom(index) })
        }
        options.forEach { syl ->
            add(T9SyllableRowEntry(label = syl, selected = false) { onSelectSyllable(syl) })
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(cornerDp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = cornerDp,
                classicFill = visuals.containerFill,
                classicBorder = visuals.containerBorder,
                glassFill = visuals.glassContainerFill,
                topLeftRim = visuals.glassContainerRim,
                bottomRightRim = visuals.glassContainerRim,
                topSheenAlpha = 0.10f,
                strokeWidthDp = 1.dp
            )
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
            .verticalScroll(rememberScrollState())
    ) {
        entries.forEachIndexed { index, entry ->
            T9VerticalSyllableButton(
                label = entry.label,
                selected = entry.selected,
                isEink = isEink,
                visuals = visuals,
                onClick = entry.onClick
            )
            if (index < entries.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(0.6.dp)
                        .background(visuals.dividerColor)
                )
            }
        }
    }
}

@Composable
private fun T9VerticalSyllableButton(
    label: String,
    selected: Boolean,
    isEink: Boolean,
    visuals: T9SyllableRailVisuals,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = isEink
    )
    val ink = when {
        isPressed -> visuals.pressedInk
        selected -> visuals.lockedInk
        else -> visuals.optionInk
    }
    val fontWeight = when {
        selected -> FontWeight.ExtraBold
        isEink -> FontWeight.Bold
        else -> FontWeight.SemiBold
    }
    val textDecoration = if (selected && visuals.underlineLocked) {
        TextDecoration.Underline
    } else {
        TextDecoration.None
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(if (isPressed) Modifier.background(visuals.pressedFill) else Modifier)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 4.dp)
    ) {
        Text(
            text = label,
            color = ink,
            fontSize = 15.5.sp,
            lineHeight = 19.sp,
            fontWeight = fontWeight,
            textDecoration = textDecoration,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
