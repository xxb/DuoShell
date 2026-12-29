/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink

internal enum class GamepadHudKind {
    DANGER_ARM,
    INFO
}

@Immutable
internal data class GamepadHudPayload(
    val message: String,
    val badge: String? = null,
    val kind: GamepadHudKind = GamepadHudKind.INFO
)

internal data class GamepadHudStyle(
    val scrimColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float,
    val badgeBg: Color,
    val badgeBorder: Color,
    val badgeText: Color,
    val messageColor: Color,
    val accentBarColor: Color,
    val strokeWidthDp: Float
)

internal fun resolveGamepadHudStyle(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    kind: GamepadHudKind
): GamepadHudStyle = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> resolveNeonGlassHudStyle(intensity, kind)
    DeckVisualTheme.CLASSIC_CHARCOAL -> resolveClassicCharcoalHudStyle(kind)
    DeckVisualTheme.PAPER_PARCHMENT -> resolvePaperParchmentHudStyle(kind)
    DeckVisualTheme.EINK_MONOCHROME -> resolveEinkHudStyle()
}

private fun resolveNeonGlassHudStyle(intensity: Float, kind: GamepadHudKind): GamepadHudStyle {
    val safeIntensity = AppSettings.sanitizeNeonGlassIntensity(intensity)
    val isDanger = kind == GamepadHudKind.DANGER_ARM
    val scrim = if (isDanger) NeonGlassColors.NightVoid.copy(alpha = 0.24f) else Color.Transparent
    val glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.78f)
    val classicFill = CyberColors.CardBg.copy(alpha = 0.84f)
    return if (isDanger) {
        GamepadHudStyle(
            scrimColor = scrim,
            classicFill = classicFill,
            classicBorder = CyberColors.CyberAmber,
            glassFill = glassFill,
            topLeftRim = CyberColors.CyberAmber.copy(alpha = 0.92f),
            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.74f),
            topSheenAlpha = 0.22f,
            badgeBg = CyberColors.CyberAmber.copy(alpha = 0.20f),
            badgeBorder = CyberColors.CyberAmber.copy(alpha = 0.75f),
            badgeText = CyberColors.CyberAmber,
            messageColor = NeonGlassColors.InkChar,
            accentBarColor = CyberColors.CyberAmber,
            strokeWidthDp = 1.4f
        )
    } else {
        GamepadHudStyle(
            scrimColor = scrim,
            classicFill = classicFill,
            classicBorder = NeonGlassColors.NeonCyan,
            glassFill = glassFill,
            topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = (0.72f + 0.18f * safeIntensity).coerceIn(0f, 0.92f)),
            bottomRightRim = NeonGlassColors.NeonViolet.copy(alpha = 0.66f),
            topSheenAlpha = 0.20f,
            badgeBg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.18f),
            badgeBorder = NeonGlassColors.NeonCyan.copy(alpha = 0.70f),
            badgeText = NeonGlassColors.NeonCyanSoft,
            messageColor = NeonGlassColors.InkUtility,
            accentBarColor = NeonGlassColors.NeonCyan,
            strokeWidthDp = 1.4f
        )
    }
}

private fun resolveClassicCharcoalHudStyle(kind: GamepadHudKind): GamepadHudStyle {
    val isDanger = kind == GamepadHudKind.DANGER_ARM
    val scrim = if (isDanger) Color.Black.copy(alpha = 0.24f) else Color.Transparent
    val fill = CyberColors.CardBg.copy(alpha = 0.86f)
    val accent = if (isDanger) CyberColors.CyberAmber else CyberColors.NeonGreen
    val badgeBg = if (isDanger) {
        CyberColors.CyberAmberDim.copy(alpha = 0.88f)
    } else {
        CyberColors.NeonGreenDim.copy(alpha = 0.85f)
    }
    return GamepadHudStyle(
        scrimColor = scrim,
        classicFill = fill,
        classicBorder = accent,
        glassFill = fill,
        topLeftRim = accent,
        bottomRightRim = accent,
        topSheenAlpha = 0.14f,
        badgeBg = badgeBg,
        badgeBorder = accent,
        badgeText = accent,
        messageColor = CyberColors.TextPrimary,
        accentBarColor = accent,
        strokeWidthDp = 1.4f
    )
}

private fun resolvePaperParchmentHudStyle(kind: GamepadHudKind): GamepadHudStyle {
    val isDanger = kind == GamepadHudKind.DANGER_ARM
    val scrim = if (isDanger) ParchmentColors.TextPrimary.copy(alpha = 0.12f) else Color.Transparent
    val fill = ParchmentColors.CardBg.copy(alpha = 0.92f)
    val accent = if (isDanger) ParchmentColors.AmberAccent else ParchmentColors.ActiveAccent
    val badgeBg = if (isDanger) ParchmentColors.AmberAccentBg else ParchmentColors.SuccessGreenBg
    return GamepadHudStyle(
        scrimColor = scrim,
        classicFill = fill,
        classicBorder = accent,
        glassFill = fill,
        topLeftRim = accent,
        bottomRightRim = accent,
        topSheenAlpha = 0f,
        badgeBg = badgeBg,
        badgeBorder = accent,
        badgeText = accent,
        messageColor = ParchmentColors.TextPrimary,
        accentBarColor = accent,
        strokeWidthDp = 1.4f
    )
}

private fun resolveEinkHudStyle(): GamepadHudStyle = GamepadHudStyle(
    scrimColor = Color.Transparent,
    classicFill = EinkMonochromeColors.PureWhite,
    classicBorder = EinkMonochromeColors.PureBlack,
    glassFill = EinkMonochromeColors.PureWhite,
    topLeftRim = EinkMonochromeColors.PureBlack,
    bottomRightRim = EinkMonochromeColors.PureBlack,
    topSheenAlpha = 0f,
    badgeBg = EinkMonochromeColors.PureBlack,
    badgeBorder = EinkMonochromeColors.PureBlack,
    badgeText = EinkMonochromeColors.PureWhite,
    messageColor = EinkMonochromeColors.PureBlack,
    accentBarColor = EinkMonochromeColors.PureBlack,
    strokeWidthDp = 2.0f
)

/**
 * Centered, strictly non-interactive translucent HUD overlay for gamepad danger-action confirmation
 * and right-stick terminal font-size adjustments across all 4 visual themes.
 */
@Composable
internal fun GamepadHudOverlay(payload: GamepadHudPayload?, showBackdropScrim: Boolean, modifier: Modifier = Modifier) {
    var displayed by remember { mutableStateOf(payload) }
    if (payload != null) {
        displayed = payload
    }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val enter = if (visualTheme.isEink) {
        EnterTransition.None
    } else {
        fadeIn(tween(110)) + scaleIn(initialScale = 0.94f, animationSpec = tween(110))
    }
    val exit = if (visualTheme.isEink) {
        ExitTransition.None
    } else {
        fadeOut(tween(140)) + scaleOut(targetScale = 0.96f, animationSpec = tween(140))
    }
    AnimatedVisibility(
        visible = payload != null,
        enter = enter,
        exit = exit,
        modifier = modifier
    ) {
        val active = displayed ?: return@AnimatedVisibility
        val style = resolveGamepadHudStyle(visualTheme, intensity, active.kind)
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            if (showBackdropScrim && style.scrimColor.alpha > 0f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(style.scrimColor)
                )
            }
            GamepadHudCard(
                payload = active,
                visualTheme = visualTheme,
                intensity = intensity,
                style = style
            )
        }
    }
}

@Composable
private fun GamepadHudCard(
    payload: GamepadHudPayload,
    visualTheme: DeckVisualTheme,
    intensity: Float,
    style: GamepadHudStyle
) {
    val badgeShape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(min = 216.dp, max = 360.dp)
            .clip(RoundedCornerShape(18.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 18.dp,
                classicFill = style.classicFill,
                classicBorder = style.classicBorder,
                glassFill = style.glassFill,
                topLeftRim = style.topLeftRim,
                bottomRightRim = style.bottomRightRim,
                topSheenAlpha = style.topSheenAlpha,
                ambientAuroraOverlay = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS,
                strokeWidthDp = style.strokeWidthDp.dp
            )
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            payload.badge?.takeIf { it.isNotBlank() }?.let { badgeText ->
                Box(
                    modifier = Modifier
                        .clip(badgeShape)
                        .background(style.badgeBg)
                        .border(1.dp, style.badgeBorder, badgeShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = style.badgeText,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = LocalCyberMonoFont.current,
                        letterSpacing = 0.6.sp
                    )
                }
            }
            Text(
                text = payload.message,
                color = style.messageColor,
                fontSize = 17.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(style.accentBarColor.copy(alpha = if (visualTheme.isEink) 1f else 0.78f))
            )
        }
    }
}
