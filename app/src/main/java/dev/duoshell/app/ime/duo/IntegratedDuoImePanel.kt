/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.core.model.KeyboardPanel
import dev.duoime.core.sketch.SketchExportTarget
import dev.duoime.core.sketch.SketchMode
import dev.duoime.core.sketch.SketchShapeKind
import dev.duoime.embed.DuoImeKeyboard
import dev.duoime.embed.HostChrome
import dev.duoime.runtime.host.DuoImeSafPickKind
import dev.duoime.ui.sketch.SketchHostAction
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.components.SketchHostStatus
import dev.duoshell.app.ui.components.SketchHostStatusPill
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.resolveEffectiveLocale
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.isGlass
import dev.duoshell.app.ui.theme.themeSurfaceTokens

val LocalDuoShellDuoImeHost = staticCompositionLocalOf<DuoShellDuoImeHost?> { null }

@Immutable
data class KeyboardModeQuickSwitch(
    val activeMode: KeyboardMode,
    val onSelectMode: (KeyboardMode) -> Unit
)

val LocalKeyboardModeQuickSwitch = staticCompositionLocalOf<KeyboardModeQuickSwitch?> { null }

/**
 * Optional PR-3 whiteboard hook allowing DuoShell's unified whiteboard bay to plug host actions,
 * PNG export, shape snap feedback, and single-active-editor gating into [IntegratedDuoImePanel]
 * without modifying DuoIME runtime plumbing.
 */
@Immutable
data class SketchHostChromeHook(
    val onRequestSketchExport: ((SketchExportTarget) -> Unit)? = null,
    val onPasteSketchBackground: (() -> Unit)? = null,
    val onPickSketchBackground: (() -> Unit)? = null,
    val canCommitSketchImage: Boolean = false,
    val allowSketchSendFallback: Boolean = false,
    val sketchHostActions: List<SketchHostAction> = emptyList(),
    val onSketchShapeSnapped: ((SketchShapeKind) -> Unit)? = null,
    val onExportSketchPngBytes: ((ByteArray) -> Unit)? = null,
    val sketchInputEnabled: Boolean = true
)

val LocalIntegratedSketchHostChrome = compositionLocalOf<SketchHostChromeHook?> { null }
internal val LocalIntegratedSketchHostStatus = compositionLocalOf<SketchHostStatus?> { null }

/**
 * One-time rollout notice shown after migrating legacy [KeyboardMode.CLASSIC] defaults to
 * [KeyboardMode.INTEGRATED_DUOIME], offering an immediate fallback to Classic.
 */
@Immutable
data class IntegratedDuoImeRolloutNotice(
    val visible: Boolean,
    val onSwitchToClassic: () -> Unit,
    val onDismiss: () -> Unit
)

val LocalIntegratedDuoImeRolloutNotice = compositionLocalOf<IntegratedDuoImeRolloutNotice?> { null }

/**
 * Host-owned haptic vibration and key sound quick toggles exposed inside DuoIME's Quick Drawer.
 */
@Immutable
data class IntegratedFeedbackQuickSwitch(
    val hapticEnabled: Boolean,
    val onToggleHaptic: () -> Unit,
    val soundEnabled: Boolean,
    val onToggleSound: () -> Unit
)

val LocalIntegratedFeedbackQuickSwitch = compositionLocalOf<IntegratedFeedbackQuickSwitch?> { null }
val LocalIntegratedSwapScreenAction = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Shared Compose host panel mounting [DuoImeKeyboard] across DuoShell's 4 integrated scenarios
 * (Dual-Screen bottom pane, Portrait, One-Handed, Single-Screen Floating Overlay).
 *
 * Host authority invariants:
 * - Theme tokens track [LocalDeckVisualTheme], [LocalEinkKaleidoAccent], and [LocalNeonGlassIntensity],
 *   so S5 Pro secondary E-Ink displays render pure E-Ink independently of primary OLED displays.
 * - `ChromePolicy.hostOwnsHeight = true` delegates sizing strictly to the caller's bounded [modifier].
 * - `ChromePolicy.uiLocale` forwards DuoShell's resolved [LocalAppStrings] language into
 *   [DuoImeKeyboard] so embedded labels, drawers, and accessibility strings switch live.
 * - `HostChrome.onExtensionButton` intercepts `"ctrl"` locally and forwards all other buttons to
 *   [dev.duoime.embed.KeyboardController.dispatchExtensionButton].
 */
@Composable
fun IntegratedDuoImePanel(
    host: DuoShellDuoImeHost,
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    sketchHostChrome: SketchHostChromeHook? = null
) {
    val visualTheme = LocalDeckVisualTheme.current
    val einkKaleidoAccent = LocalEinkKaleidoAccent.current
    val neonGlassIntensity = LocalNeonGlassIntensity.current
    val appStrings = LocalAppStrings.current
    val uiLocale = remember(appStrings.effectiveLanguage) {
        resolveEffectiveLocale(appStrings.effectiveLanguage)
    }
    val voiceState by host.voiceState.collectAsState()
    val controllerUiState by host.controller.uiState.collectAsState()
    val effectiveSketchChrome = sketchHostChrome ?: LocalIntegratedSketchHostChrome.current
    val sketchHostStatus = LocalIntegratedSketchHostStatus.current
    val feedbackQuickSwitch = LocalIntegratedFeedbackQuickSwitch.current
    val effectiveOnSwapScreen = LocalIntegratedSwapScreenAction.current

    val chromePolicy = remember(visualTheme, einkKaleidoAccent, neonGlassIntensity, uiLocale) {
        DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = visualTheme,
            einkKaleidoAccent = einkKaleidoAccent,
            neonGlassIntensity = neonGlassIntensity,
            uiLocale = uiLocale
        )
    }

    val hostChrome = remember(
        host,
        voiceState,
        onOpenSettings,
        onDismiss,
        effectiveOnSwapScreen,
        effectiveSketchChrome,
        feedbackQuickSwitch
    ) {
        HostChrome(
            onSwapScreen = effectiveOnSwapScreen,
            onSwitchIme = null,
            onDismiss = onDismiss,
            onExtensionButton = host::handleExtensionButton,
            onExtensionButtonLongPress = host::handleExtensionButtonLongPress,
            canUseClipboard = true,
            onOpenSettings = onOpenSettings,
            hapticEnabled = feedbackQuickSwitch?.hapticEnabled ?: true,
            onToggleHaptic = feedbackQuickSwitch?.onToggleHaptic,
            soundEnabled = feedbackQuickSwitch?.soundEnabled ?: true,
            onToggleSound = feedbackQuickSwitch?.onToggleSound,
            onRequestSketchExport = effectiveSketchChrome?.onRequestSketchExport,
            onPasteSketchBackground = effectiveSketchChrome?.onPasteSketchBackground,
            onPickSketchBackground = effectiveSketchChrome?.onPickSketchBackground ?: {
                host.runtime.requestSafPick(DuoImeSafPickKind.SKETCH_BACKGROUND_PHOTO)
                Unit
            },
            canCommitSketchImage = effectiveSketchChrome?.canCommitSketchImage ?: false,
            allowSketchSendFallback = effectiveSketchChrome?.allowSketchSendFallback ?: false,
            voiceState = voiceState,
            onVoiceEvent = host::onVoiceUiAction,
            sketchHostActions = effectiveSketchChrome?.sketchHostActions.orEmpty(),
            onSketchShapeSnapped = effectiveSketchChrome?.onSketchShapeSnapped,
            onExportSketchPngBytes = effectiveSketchChrome?.onExportSketchPngBytes,
            sketchInputEnabled = effectiveSketchChrome?.sketchInputEnabled ?: true
        )
    }

    val showingKeyboardWhiteboard = controllerUiState.derived.panel == KeyboardPanel.SKETCH &&
        controllerUiState.derived.sketchMode == SketchMode.WHITEBOARD
    val rolloutNotice = LocalIntegratedDuoImeRolloutNotice.current

    Box(modifier = modifier) {
        DuoImeKeyboard(
            controller = host.controller,
            sink = host.sink,
            modifier = Modifier.fillMaxSize(),
            chromePolicy = chromePolicy,
            hostChrome = hostChrome
        )
        if (rolloutNotice?.visible == true) {
            IntegratedDuoImeRolloutBanner(
                visualTheme = visualTheme,
                notice = rolloutNotice,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        if (showingKeyboardWhiteboard && sketchHostStatus != null) {
            SketchHostStatusPill(
                status = sketchHostStatus,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 52.dp)
            )
        }
    }
}

@Composable
private fun IntegratedDuoImeRolloutBanner(
    visualTheme: DeckVisualTheme,
    notice: IntegratedDuoImeRolloutNotice,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(visualTheme)
    val surfaceBg = if (visualTheme.isGlass) tokens.panelBg.copy(alpha = 0.96f) else tokens.cardBg
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = surfaceBg,
        border = BorderStroke(1.dp, tokens.borderStrong),
        shadowElevation = if (visualTheme == DeckVisualTheme.EINK_MONOCHROME) 0.dp else 4.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = strings.systemIme.integratedDuoImeRolloutTitle,
                color = tokens.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            )
            Text(
                text = strings.systemIme.integratedDuoImeRolloutMessage,
                color = tokens.textSecondary,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 2
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.weight(1f))
                RolloutBannerPill(
                    label = strings.systemIme.integratedDuoImeRolloutSwitchClassic,
                    background = tokens.keyBase,
                    textColor = tokens.textPrimary,
                    borderColor = tokens.border,
                    onClick = notice.onSwitchToClassic
                )
                RolloutBannerPill(
                    label = strings.systemIme.integratedDuoImeRolloutDismiss,
                    background = tokens.primaryAccent,
                    textColor = tokens.onPrimaryAccent,
                    borderColor = tokens.primaryAccent,
                    onClick = notice.onDismiss
                )
            }
        }
    }
}

@Composable
private fun RolloutBannerPill(
    label: String,
    background: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    val pillShape = RoundedCornerShape(6.dp)
    Surface(
        modifier = Modifier
            .clip(pillShape)
            .clickable(onClick = onClick),
        shape = pillShape,
        color = background,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = label,
            color = textColor,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
