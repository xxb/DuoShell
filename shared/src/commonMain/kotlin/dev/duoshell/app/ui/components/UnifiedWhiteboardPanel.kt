/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoime.core.sketch.SketchMode
import dev.duoime.core.sketch.SketchShapeKind
import dev.duoime.ui.sketch.DuoSketchCallbacks
import dev.duoime.ui.sketch.DuoSketchPanel
import dev.duoime.ui.sketch.DuoSketchPanelState
import dev.duoime.ui.sketch.SketchBoardState as DuoSketchBoardState
import dev.duoime.ui.sketch.SketchChrome
import dev.duoime.ui.sketch.SketchHostAction
import dev.duoime.ui.theme.DuoTheme
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalDeckKeyFeedbackPort
import dev.duoshell.app.ime.duo.DuoShellDuoThemeMapper
import dev.duoshell.app.ime.duo.DuoShellDuoThemeSpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Stable
data class WhiteboardSurfaceBindings(
    val boardState: DuoSketchBoardState,
    val hostStatus: SketchHostStatus?,
    val isBusy: Boolean,
    val onPasteImage: (() -> Unit)? = null,
    val onPickBackgroundPhoto: (() -> Unit)? = null,
    val onClearBackground: () -> Unit,
    val onPickFile: (() -> Unit)? = null,
    val onExpandModal: () -> Unit,
    val onExportPngBytes: (ByteArray) -> Unit,
    val onMarkInteraction: () -> Unit
)

@Composable
fun rememberUnifiedShapeSnappedHandler(
    onMarkInteraction: () -> Unit,
    feedbackController: DeckKeyFeedbackPort? = LocalDeckKeyFeedbackPort.current,
    hapticSettings: SketchHapticSettings = LocalSketchHapticSettings.current
): (SketchShapeKind) -> Unit {
    val currentOnMarkInteraction by rememberUpdatedState(onMarkInteraction)
    val currentFeedback by rememberUpdatedState(feedbackController)
    val currentHapticSettings by rememberUpdatedState(hapticSettings)
    val currentHapticFeedback by rememberUpdatedState(LocalHapticFeedback.current)
    return remember {
        {
            currentOnMarkInteraction()
            val controller = currentFeedback
            if (controller != null) {
                controller.onTrackpadTick(currentHapticSettings.enabled, currentHapticSettings.strength)
            } else if (currentHapticSettings.enabled) {
                currentHapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
}

@Composable
fun UnifiedBayWhiteboardPanel(bindings: WhiteboardSurfaceBindings, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val einkKaleidoAccent = LocalEinkKaleidoAccent.current
    val neonGlassIntensity = LocalNeonGlassIntensity.current
    val inputOwner = LocalWhiteboardInputOwner.current
    val sendToTheater = LocalSketchToTheaterAction.current
    val appStrings = LocalAppStrings.current
    val onShapeSnapped = rememberUnifiedShapeSnappedHandler(onMarkInteraction = bindings.onMarkInteraction)

    val ownsInput = inputOwner == WhiteboardInputOwner.BAY_STRIP
    val canEdit = ownsInput && !bindings.isBusy
    val themeSpec = remember(visualTheme, einkKaleidoAccent, neonGlassIntensity) {
        DuoShellDuoThemeMapper.resolve(
            visualTheme = visualTheme,
            einkKaleidoAccent = einkKaleidoAccent,
            neonGlassIntensity = neonGlassIntensity
        )
    }
    val hostActions = buildBayWhiteboardHostActions(
        bindings = bindings,
        canEdit = canEdit,
        sendToTheater = sendToTheater
    )
    val callbacks = remember(bindings, canEdit, hostActions, onShapeSnapped) {
        DuoSketchCallbacks(
            hostActions = hostActions,
            onShapeSnapped = onShapeSnapped,
            onExportPngBytes = { pngBytes ->
                bindings.onMarkInteraction()
                if (!bindings.isBusy) {
                    bindings.onExportPngBytes(pngBytes)
                }
            }
        )
    }

    ProvideSharedDuoLocale(appLanguage = appStrings.effectiveLanguage) {
        DuoTheme(
            preset = themeSpec.preset,
            colors = themeSpec.colors,
            dimensions = themeSpec.dimensions,
            sketchPalette = themeSpec.sketchPalette
        ) {
            Box(modifier = modifier.fillMaxSize()) {
                DuoSketchPanel(
                    state = DuoSketchPanelState(mode = SketchMode.WHITEBOARD),
                    boardState = bindings.boardState,
                    callbacks = callbacks,
                    chrome = SketchChrome.STRIP,
                    inputEnabled = canEdit,
                    modifier = Modifier.fillMaxSize()
                )
                bindings.hostStatus?.let { status ->
                    SketchHostStatusPill(
                        status = status,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun buildBayWhiteboardHostActions(
    bindings: WhiteboardSurfaceBindings,
    canEdit: Boolean,
    sendToTheater: (() -> Unit)?
): List<SketchHostAction> {
    val strings = LocalAppStrings.current
    val canTriggerNonMutating = !bindings.isBusy
    return buildList {
        bindings.onPasteImage?.let { onPaste ->
            add(
                SketchHostAction(
                    id = "wb_paste",
                    label = strings.overlays.whiteboardPaste,
                    enabled = canEdit,
                    onClick = {
                        bindings.onMarkInteraction()
                        if (canEdit) onPaste()
                    }
                )
            )
        }
        bindings.onPickBackgroundPhoto?.let { onPickPhoto ->
            add(
                SketchHostAction(
                    id = "wb_photo",
                    label = strings.overlays.whiteboardPickPhoto,
                    enabled = canEdit,
                    onClick = {
                        bindings.onMarkInteraction()
                        if (canEdit) onPickPhoto()
                    }
                )
            )
        }
        bindings.onPickFile?.let { onPickFile ->
            add(
                SketchHostAction(
                    id = "wb_file",
                    label = strings.overlays.whiteboardPick,
                    enabled = canTriggerNonMutating,
                    onClick = {
                        bindings.onMarkInteraction()
                        onPickFile()
                    }
                )
            )
        }
        if (sendToTheater != null) {
            add(
                SketchHostAction(
                    id = "wb_theater",
                    label = strings.overlays.whiteboardSendToTheater,
                    enabled = canTriggerNonMutating,
                    onClick = {
                        bindings.onMarkInteraction()
                        sendToTheater()
                    }
                )
            )
        }
        add(
            SketchHostAction(
                id = "wb_expand",
                label = "⛶",
                enabled = true,
                contentDescription = strings.overlays.whiteboardExpandOpen,
                onClick = {
                    bindings.onMarkInteraction()
                    bindings.onExpandModal()
                }
            )
        )
    }
}

@Composable
fun ExpandedWhiteboardModal(bindings: WhiteboardSurfaceBindings, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val einkKaleidoAccent = LocalEinkKaleidoAccent.current
    val intensity = LocalNeonGlassIntensity.current
    val sendToTheater = LocalSketchToTheaterAction.current
    val onShapeSnapped = rememberUnifiedShapeSnappedHandler(onMarkInteraction = bindings.onMarkInteraction)
    val themeSpec = remember(visualTheme, einkKaleidoAccent, intensity) {
        DuoShellDuoThemeMapper.resolve(
            visualTheme = visualTheme,
            einkKaleidoAccent = einkKaleidoAccent,
            neonGlassIntensity = intensity
        )
    }
    val canEdit = !bindings.isBusy
    val theaterActions = if (sendToTheater != null) {
        listOf(
            SketchHostAction(
                id = "wb_modal_theater",
                label = strings.overlays.whiteboardSendToTheater,
                enabled = canEdit,
                onClick = {
                    bindings.onMarkInteraction()
                    sendToTheater()
                }
            )
        )
    } else {
        emptyList()
    }
    val callbacks = remember(bindings, canEdit, theaterActions, onShapeSnapped) {
        val pasteAction = bindings.onPasteImage?.let { onPaste ->
            {
                bindings.onMarkInteraction()
                if (canEdit) onPaste()
            }
        }
        val photoAction = bindings.onPickBackgroundPhoto?.let { onPickPhoto ->
            {
                bindings.onMarkInteraction()
                if (canEdit) onPickPhoto()
            }
        }
        DuoSketchCallbacks(
            onPasteBackground = pasteAction,
            onPickBackground = photoAction,
            hostActions = theaterActions,
            onShapeSnapped = onShapeSnapped,
            onExportPngBytes = { pngBytes ->
                bindings.onMarkInteraction()
                if (!bindings.isBusy) {
                    bindings.onExportPngBytes(pngBytes)
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        ConfigureFullscreenWhiteboardWindow()
        ExpandedWhiteboardModalSurface(
            bindings = bindings,
            themeSpec = themeSpec,
            callbacks = callbacks,
            canEdit = canEdit,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun ExpandedWhiteboardModalSurface(
    bindings: WhiteboardSurfaceBindings,
    themeSpec: DuoShellDuoThemeSpec,
    callbacks: DuoSketchCallbacks,
    canEdit: Boolean,
    onDismiss: () -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val appStrings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(visualTheme)
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassPanel(
                    visualTheme = visualTheme,
                    intensity = intensity,
                    cornerRadius = 0.dp,
                    classicFill = if (visualTheme.isEink) EinkMonochromeColors.PureWhite else tokens.panelBg,
                    classicBorder = Color.Transparent,
                    glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.96f),
                    topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.36f + 0.18f * intensity),
                    bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.24f + 0.18f * intensity),
                    topSheenAlpha = 0.10f,
                    ambientAuroraOverlay = !visualTheme.isEink,
                    strokeWidthDp = 1.dp
                )
                .safeDrawingPadding()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ExpandedWhiteboardHeaderBar(
                bindings = bindings,
                onDismiss = onDismiss
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ProvideSharedDuoLocale(appLanguage = appStrings.effectiveLanguage) {
                    DuoTheme(
                        preset = themeSpec.preset,
                        colors = themeSpec.colors,
                        dimensions = themeSpec.dimensions,
                        sketchPalette = themeSpec.sketchPalette
                    ) {
                        DuoSketchPanel(
                            state = DuoSketchPanelState(mode = SketchMode.WHITEBOARD),
                            boardState = bindings.boardState,
                            callbacks = callbacks,
                            chrome = SketchChrome.FULLSCREEN,
                            inputEnabled = canEdit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                bindings.hostStatus?.let { status ->
                    SketchHostStatusPill(
                        status = status,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 52.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedWhiteboardHeaderBar(bindings: WhiteboardSurfaceBindings, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val titleColor = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        NeonGlassColors.InkChar
    } else {
        tokens.textPrimary
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val minRowWidth = maxWidth
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .widthIn(min = minRowWidth),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.overlays.whiteboardModalTitle,
                color = titleColor,
                fontSize = with(density) { 12.dp.toSp() },
                lineHeight = with(density) { 14.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(end = 10.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (bindings.boardState.hasBackgroundImage) {
                    WhiteboardHeaderPillButton(
                        label = strings.overlays.whiteboardRemoveBg,
                        enabled = !bindings.isBusy,
                        onClick = {
                            bindings.onMarkInteraction()
                            bindings.onClearBackground()
                        }
                    )
                }
                bindings.onPickFile?.let { onPickFile ->
                    WhiteboardHeaderPillButton(
                        label = strings.overlays.whiteboardPick,
                        enabled = !bindings.isBusy,
                        onClick = {
                            bindings.onMarkInteraction()
                            onPickFile()
                        }
                    )
                }
                WhiteboardHeaderPillButton(
                    label = strings.overlays.whiteboardCollapse,
                    enabled = true,
                    onClick = {
                        bindings.onMarkInteraction()
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun WhiteboardHeaderPillButton(label: String, enabled: Boolean, onClick: () -> Unit, buttonHeight: Dp = 26.dp) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val alphaMult = if (enabled) 1f else 0.45f

    val bg = if (isGlass) {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f * alphaMult)
    } else {
        tokens.keyFn.copy(alpha = alphaMult)
    }
    val fg = if (isGlass) {
        NeonGlassColors.InkUtility.copy(alpha = alphaMult)
    } else {
        tokens.textPrimary.copy(alpha = alphaMult)
    }
    val border = if (isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = (0.30f + 0.18f * intensity) * alphaMult)
    } else {
        tokens.border.copy(alpha = alphaMult)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(buttonHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = with(density) { (buttonHeight * 0.38f).toSp() },
            lineHeight = with(density) { (buttonHeight * 0.44f).toSp() },
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun SketchHostStatusPill(status: SketchHostStatus, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val message = strings.sketchStatusMessage(status.code).ifBlank { status.fallbackMessage }
    val bg = when {
        status.isError -> tokens.dangerBg.copy(alpha = 0.95f)
        tokens.isLight -> tokens.successBg.copy(alpha = 0.95f)
        else -> Color(0xFF0A2A24).copy(alpha = 0.92f)
    }
    val border = if (status.isError) tokens.dangerAccent else tokens.successAccent
    val fg = if (status.isError) tokens.dangerAccent else tokens.successAccent

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = message,
            color = fg,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.5.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
