/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.supportsT9
import dev.duoshell.app.ui.PlatformBackHandler
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Immutable
data class QuickMenuDualScreenState(
    val available: Boolean = false,
    val active: Boolean = false,
    val activeTerminalEink: Boolean = false,
    val deckVisible: Boolean = true,
    val singleScreenOverlayActive: Boolean = false,
    val activeScenario: DeckInputScenario = DeckInputScenario.SPLIT
)

@Immutable
data class DeckQuickMenuCallbacks(
    val onSelectLayoutStyle: (DeckLayoutStyle) -> Unit,
    val onToggleAuxCollapsed: () -> Unit,
    val onTogglePinTool: (DockToolAction) -> Unit,
    val onToggleDualScreenMode: () -> Unit = {},
    val onSwapDualScreenRole: () -> Unit = {},
    val onToggleDeckVisibility: () -> Unit = {},
    val onDockSingleScreenDeck: () -> Unit = {},
    val onTriggerEinkRefresh: () -> Unit = {},
    val onToggleScenarioT9: () -> Unit = {},
    val onSelectKeyboardMode: (KeyboardMode) -> Unit = {},
    val onToggleLayoutLock: () -> Unit,
    val onCycleHandMode: () -> Unit,
    val onEnterScreensaver: () -> Unit,
    val onOpenSshSync: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onDismiss: () -> Unit
)

data class QuickMenuToolEntry(
    val action: DockToolAction,
    val icon: String,
    val title: String,
    val enabled: Boolean,
    val activeHighlight: Boolean = false,
    val testTag: String? = null,
    val onTrigger: () -> Unit
)

@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckQuickMenuOverlay(
    settings: AppSettings,
    sshSyncAvailable: Boolean,
    callbacks: DeckQuickMenuCallbacks,
    modifier: Modifier = Modifier,
    dualScreen: QuickMenuDualScreenState = QuickMenuDualScreenState(),
    capabilities: DuoShellPlatformCapabilities = LocalPlatformCapabilities.current
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val scrimColor = if (tokens.isLight) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.56f)
    val cardClassicBg = if (tokens.isLight) tokens.cardBg else CyberColors.VoidBg.copy(alpha = 0.96f)
    val backdropSource = remember { MutableInteractionSource() }
    val cardSource = remember { MutableInteractionSource() }

    PlatformBackHandler(onBack = callbacks.onDismiss)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scrimColor)
            .clickable(
                interactionSource = backdropSource,
                indication = null,
                onClick = callbacks.onDismiss
            )
            .padding(14.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 240.dp, max = 380.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(14.dp))
                .liquidGlassPanel(
                    visualTheme = visualTheme,
                    intensity = intensity,
                    cornerRadius = 14.dp,
                    classicFill = cardClassicBg,
                    classicBorder = tokens.borderStrong,
                    glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.94f),
                    topLeftRim = NeonGlassColors.NeonCyan,
                    bottomRightRim = NeonGlassColors.NeonPink,
                    topSheenAlpha = 0.16f
                )
                .clickable(
                    interactionSource = cardSource,
                    indication = null,
                    onClick = {}
                )
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickMenuHeader(
                title = strings.deck.dockQuickMenuTitle,
                tokens = tokens,
                onDismiss = callbacks.onDismiss
            )

            QuickMenuLayoutStyleSection(
                settings = settings,
                strings = strings,
                tokens = tokens,
                dualScreen = dualScreen,
                capabilities = capabilities,
                callbacks = callbacks
            )

            QuickMenuKeyboardModeSection(
                settings = settings,
                strings = strings,
                tokens = tokens,
                capabilities = capabilities,
                onSelectMode = { mode ->
                    callbacks.onSelectKeyboardMode(mode)
                    callbacks.onDismiss()
                }
            )

            QuickMenuToolsSection(
                settings = settings,
                sshSyncAvailable = sshSyncAvailable,
                showHandMode = !dualScreen.active &&
                    dualScreen.activeScenario != DeckInputScenario.PORTRAIT &&
                    capabilities.supportsHandModeToggle,
                capabilities = capabilities,
                tokens = tokens,
                callbacks = callbacks
            )
        }
    }
}

@Composable
private fun QuickMenuHeader(title: String, tokens: DeckSurfaceTokens, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "≡ $title",
            color = tokens.primaryAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.keyFn)
                .border(0.8.dp, tokens.border, RoundedCornerShape(6.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = "✕",
                color = tokens.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickMenuKeyboardModeSection(
    settings: AppSettings,
    strings: AppStrings,
    tokens: DeckSurfaceTokens,
    capabilities: DuoShellPlatformCapabilities,
    onSelectMode: (KeyboardMode) -> Unit
) {
    val supportedModes = KeyboardMode.entries.filter { mode ->
        when (mode) {
            KeyboardMode.INTEGRATED_DUOIME -> true
            KeyboardMode.CLASSIC -> capabilities.supportsClassicKeyboardMode
            KeyboardMode.SYSTEM_IME -> capabilities.supportsSystemImeBar
        }
    }
    if (supportedModes.size <= 1) return
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = strings.systemIme.keyboardModeQuickSwitchPrefix,
            color = tokens.textSecondary,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            supportedModes.forEach { mode ->
                QuickMenuPill(
                    label = strings.keyboardModeLabel(mode),
                    selected = settings.keyboardMode == mode,
                    tokens = tokens,
                    onClick = { onSelectMode(mode) }
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickMenuLayoutStyleSection(
    settings: AppSettings,
    strings: AppStrings,
    tokens: DeckSurfaceTokens,
    dualScreen: QuickMenuDualScreenState,
    capabilities: DuoShellPlatformCapabilities,
    callbacks: DeckQuickMenuCallbacks
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = strings.deck.dockQuickMenuLayoutSection,
            color = tokens.textSecondary,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (capabilities.supportsClassicKeyboardMode) {
                DeckLayoutStyle.entries.forEach { style ->
                    val selected = settings.deckLayoutStyle == style
                    QuickMenuPill(
                        label = strings.deckLayoutStyleLabel(style),
                        selected = selected,
                        tokens = tokens,
                        onClick = { callbacks.onSelectLayoutStyle(style) }
                    )
                }
                if (settings.isStreamlinedLayout) {
                    val auxStateLabel = if (settings.streamlinedAuxCollapsed) {
                        "${strings.deck.dockQuickMenuAuxToggle} · ${strings.common.off}"
                    } else {
                        "${strings.deck.dockQuickMenuAuxToggle} · ${strings.common.on}"
                    }
                    QuickMenuPill(
                        label = auxStateLabel,
                        selected = !settings.streamlinedAuxCollapsed,
                        tokens = tokens,
                        onClick = callbacks.onToggleAuxCollapsed
                    )
                }
            }
            if (dualScreen.available && capabilities.supportsSecondaryDisplay) {
                val dualScreenLabel = if (dualScreen.active) {
                    "${strings.deck.dockQuickMenuDualScreenToggle} · ${strings.common.on}"
                } else {
                    "${strings.deck.dockQuickMenuDualScreenToggle} · ${strings.common.off}"
                }
                QuickMenuPill(
                    label = dualScreenLabel,
                    selected = dualScreen.active,
                    tokens = tokens,
                    onClick = callbacks.onToggleDualScreenMode
                )
                if (dualScreen.active) {
                    QuickMenuPill(
                        label = "⇄ ${strings.deck.dockQuickMenuSwapScreens}",
                        selected = false,
                        tokens = tokens,
                        onClick = callbacks.onSwapDualScreenRole
                    )
                }
            }
            QuickMenuPill(
                label = if (dualScreen.deckVisible) {
                    "⌨ ${strings.deck.hideKeyboardAction}"
                } else {
                    "⌨ ${strings.deck.showKeyboardAction}"
                },
                selected = !dualScreen.deckVisible,
                tokens = tokens,
                onClick = {
                    callbacks.onToggleDeckVisibility()
                    callbacks.onDismiss()
                }
            )
            if (dualScreen.singleScreenOverlayActive) {
                QuickMenuPill(
                    label = "📌 ${strings.deck.dockKeyboardAction}",
                    selected = false,
                    tokens = tokens,
                    onClick = {
                        callbacks.onDockSingleScreenDeck()
                        callbacks.onDismiss()
                    }
                )
            }
            if (dualScreen.activeTerminalEink) {
                QuickMenuPill(
                    label = "⟳ ${strings.deck.einkFullRefreshAction}",
                    selected = false,
                    tokens = tokens,
                    onClick = {
                        callbacks.onTriggerEinkRefresh()
                        callbacks.onDismiss()
                    }
                )
            }
            if (capabilities.supportsClassicKeyboardMode) {
                QuickMenuScenarioPill(
                    settings = settings,
                    activeScenario = dualScreen.activeScenario,
                    strings = strings,
                    tokens = tokens,
                    onToggleScenarioT9 = callbacks.onToggleScenarioT9
                )
            }
        }
    }
}

@Composable
private fun QuickMenuScenarioPill(
    settings: AppSettings,
    activeScenario: DeckInputScenario,
    strings: AppStrings,
    tokens: DeckSurfaceTokens,
    onToggleScenarioT9: () -> Unit
) {
    val t9Enabled = settings.isT9EnabledForScenario(activeScenario)
    val scenarioLabel = "${strings.deck.dockQuickMenuScenarioPrefix} · ${strings.inputScenarioLabel(activeScenario)}"
    val keyboardTypeLabel = when {
        !activeScenario.supportsT9 -> strings.settings.scenarioModeQwerty
        t9Enabled -> strings.settings.scenarioModeT9
        else -> strings.settings.scenarioModeQwerty
    }
    QuickMenuPill(
        label = "$scenarioLabel ($keyboardTypeLabel)",
        selected = activeScenario.supportsT9 && t9Enabled,
        tokens = tokens,
        onClick = {
            if (activeScenario.supportsT9) {
                onToggleScenarioT9()
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
private fun QuickMenuToolsSection(
    settings: AppSettings,
    sshSyncAvailable: Boolean,
    showHandMode: Boolean,
    capabilities: DuoShellPlatformCapabilities,
    tokens: DeckSurfaceTokens,
    callbacks: DeckQuickMenuCallbacks
) {
    val strings = LocalAppStrings.current
    val entries = remember(settings, sshSyncAvailable, showHandMode, capabilities, strings, callbacks) {
        buildQuickMenuToolEntries(
            settings = settings,
            sshSyncAvailable = sshSyncAvailable,
            strings = strings,
            callbacks = callbacks,
            showHandMode = showHandMode,
            capabilities = capabilities
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = strings.deck.dockQuickMenuToolsSection,
            color = tokens.textSecondary,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current
        )
        entries.forEach { entry ->
            val isPinned = entry.action in settings.pinnedDockTools
            QuickMenuToolRow(
                entry = entry,
                showPin = settings.isStreamlinedLayout && capabilities.supportsClassicKeyboardMode,
                isPinned = isPinned,
                tokens = tokens,
                onTogglePin = { callbacks.onTogglePinTool(entry.action) }
            )
        }
    }
}

@Suppress("LongParameterList")
fun buildQuickMenuToolEntries(
    settings: AppSettings,
    sshSyncAvailable: Boolean,
    strings: AppStrings,
    callbacks: DeckQuickMenuCallbacks,
    showHandMode: Boolean = true,
    capabilities: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities.AndroidDefault
): List<QuickMenuToolEntry> {
    val lockLabel = if (settings.layoutUnlocked) {
        strings.deck.dockQuickMenuUnlockLayoutActive
    } else {
        strings.dockToolActionLabel(DockToolAction.LAYOUT_LOCK)
    }
    val sshLabel = if (sshSyncAvailable) {
        strings.dockToolActionLabel(DockToolAction.SSH_SYNC)
    } else {
        "${strings.dockToolActionLabel(DockToolAction.SSH_SYNC)} (${strings.deck.dockQuickMenuSshUnavailable})"
    }
    return buildList {
        if (capabilities.supportsLayoutUnlock) {
            add(
                QuickMenuToolEntry(
                    action = DockToolAction.LAYOUT_LOCK,
                    icon = if (settings.layoutUnlocked) "🔓" else "🔒",
                    title = lockLabel,
                    enabled = true,
                    activeHighlight = settings.layoutUnlocked,
                    testTag = "quick_menu_layout_lock",
                    onTrigger = {
                        callbacks.onToggleLayoutLock()
                        callbacks.onDismiss()
                    }
                )
            )
        }
        if (showHandMode && capabilities.supportsHandModeToggle) {
            add(
                QuickMenuToolEntry(
                    action = DockToolAction.HAND_MODE,
                    icon = "⇄",
                    title = "${strings.dockToolActionLabel(
                        DockToolAction.HAND_MODE
                    )} · ${strings.handModeLabel(settings.handMode)}",
                    enabled = true,
                    onTrigger = {
                        callbacks.onCycleHandMode()
                        callbacks.onDismiss()
                    }
                )
            )
        }
        if (capabilities.supportsOledScreensaver) {
            add(
                QuickMenuToolEntry(
                    action = DockToolAction.SCREENSAVER,
                    icon = "🌙",
                    title = strings.dockToolActionLabel(DockToolAction.SCREENSAVER),
                    enabled = true,
                    onTrigger = {
                        callbacks.onDismiss()
                        callbacks.onEnterScreensaver()
                    }
                )
            )
        }
        if (capabilities.supportsRemoteSshSync) {
            add(
                QuickMenuToolEntry(
                    action = DockToolAction.SSH_SYNC,
                    icon = "⇅",
                    title = sshLabel,
                    enabled = sshSyncAvailable,
                    onTrigger = {
                        callbacks.onDismiss()
                        callbacks.onOpenSshSync()
                    }
                )
            )
        }
        add(
            QuickMenuToolEntry(
                action = DockToolAction.SETTINGS,
                icon = "⚙",
                title = strings.dockToolActionLabel(DockToolAction.SETTINGS),
                enabled = true,
                onTrigger = {
                    callbacks.onDismiss()
                    callbacks.onOpenSettings()
                }
            )
        )
    }
}

@Composable
private fun QuickMenuToolRow(
    entry: QuickMenuToolEntry,
    showPin: Boolean,
    isPinned: Boolean,
    tokens: DeckSurfaceTokens,
    onTogglePin: () -> Unit
) {
    val strings = LocalAppStrings.current
    val rowBg = if (entry.activeHighlight) tokens.selectedBg.copy(alpha = 0.22f) else tokens.keyFn
    val rowBorder = if (entry.activeHighlight) tokens.primaryAccent else tokens.border
    val textColor = when {
        !entry.enabled -> tokens.textMuted
        entry.activeHighlight -> tokens.primaryAccent
        else -> tokens.textPrimary
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val actionModifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .border(0.8.dp, rowBorder, RoundedCornerShape(8.dp))
            .let { mod -> if (entry.testTag != null) mod.testTag(entry.testTag) else mod }
            .let { mod -> if (entry.enabled) mod.clickable(onClick = entry.onTrigger) else mod }
            .padding(horizontal = 10.dp, vertical = 8.dp)

        Row(
            modifier = actionModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.icon,
                color = textColor,
                fontSize = 13.sp,
                fontFamily = LocalCyberMonoFont.current
            )
            Text(
                text = entry.title,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = if (entry.activeHighlight) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = LocalCyberMonoFont.current
            )
        }

        if (showPin) {
            val pinText = if (isPinned) "📌 ${strings.deck.dockQuickMenuPinnedLabel}" else "📌 ${strings.deck.dockQuickMenuPinLabel}"
            QuickMenuPill(
                label = pinText,
                selected = isPinned,
                tokens = tokens,
                onClick = onTogglePin
            )
        }
    }
}

@Composable
private fun QuickMenuPill(label: String, selected: Boolean, tokens: DeckSurfaceTokens, onClick: () -> Unit) {
    val visualTheme = LocalDeckVisualTheme.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val bg = when {
        selected && isGlass -> NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f)
        selected -> tokens.selectedBg
        else -> tokens.keyFn
    }
    val fg = when {
        selected && isGlass -> NeonGlassColors.ActiveCyanInk
        selected -> tokens.selectedText
        else -> tokens.textSecondary
    }
    val border = if (selected) tokens.primaryAccent else tokens.border
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}
