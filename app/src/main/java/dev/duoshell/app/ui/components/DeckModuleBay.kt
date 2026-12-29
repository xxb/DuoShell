/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

internal val LocalSketchSendTrigger = compositionLocalOf<((() -> Unit) -> Unit)?> { null }

internal data class HerdrBoardHostBindings(
    val boardState: HerdrBoardState,
    val onSelectTarget: (String, String) -> Unit,
    val onRefresh: () -> Unit,
    val onExpandModal: () -> Unit
)

internal val LocalHerdrBoardHostBindings = compositionLocalOf<HerdrBoardHostBindings?> { null }
internal val LocalBayAllowsNone = compositionLocalOf { true }

internal enum class DeckBayRenderMode {
    SPACER,
    COMPACT_ROW,
    FULL
}

internal fun resolveDeckBayRenderMode(maxHeightDp: Float, maxWidthDp: Float): DeckBayRenderMode {
    if (!maxHeightDp.isFinite() || !maxWidthDp.isFinite()) return DeckBayRenderMode.SPACER
    return when {
        maxHeightDp < 22f || maxWidthDp < 48f -> DeckBayRenderMode.SPACER
        maxHeightDp < 52f -> DeckBayRenderMode.COMPACT_ROW
        else -> DeckBayRenderMode.FULL
    }
}

@Stable
internal data class DeckModuleBayBindings(
    val onMarkInteraction: () -> Unit,
    val hapticEnabled: Boolean,
    val hapticStrength: Int,
    val feedbackController: KeyFeedbackController?,
    val onTrackpadVerticalStep: (scrollUp: Boolean, fastPage: Boolean) -> Unit,
    val onTrackpadHorizontalStep: (moveRight: Boolean) -> Unit,
    val whiteboard: WhiteboardSurfaceBindings,
    val telemetryState: HostTelemetryState,
    val activeSession: ShellSession?,
    val onTelemetryRefresh: () -> Unit,
    val quickShelfEntries: List<QuickShelfEntry> = emptyList(),
    val onQuickShelfTextCommand: (text: String, pressEnter: Boolean) -> Unit = { _, _ -> },
    val onQuickShelfControlBytes: (bytes: ByteArray) -> Unit = {},
    val onQuickShelfClearScreen: () -> Unit = {},
    val onQuickShelfInsertEntry: (text: String) -> Unit = {},
    val protectionStage: IdleProtectionStage = IdleProtectionStage.ACTIVE,
    val theaterMatchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
    val onSelectTheaterMatchup: (TheaterMatchup) -> Unit = {}
)

@Composable
internal fun DeckModuleBay(
    module: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: DeckModuleBayBindings,
    modifier: Modifier = Modifier
) {
    var lastActiveModule by remember { mutableStateOf(DeckBayModule.WHITEBOARD) }
    if (module != DeckBayModule.NONE) {
        lastActiveModule = module
    }

    BoxWithConstraints(modifier = modifier) {
        val renderMode = resolveDeckBayRenderMode(
            maxHeightDp = maxHeight.value,
            maxWidthDp = maxWidth.value
        )

        when (renderMode) {
            DeckBayRenderMode.SPACER -> Spacer(modifier = Modifier.fillMaxSize())
            DeckBayRenderMode.COMPACT_ROW -> DeckBayCompactRow(
                module = module,
                lastActiveModule = lastActiveModule,
                onSelectModule = onSelectModule,
                bindings = bindings
            )
            DeckBayRenderMode.FULL -> DeckBayFullContent(
                module = module,
                lastActiveModule = lastActiveModule,
                onSelectModule = onSelectModule,
                bindings = bindings
            )
        }
    }
}

@Composable
private fun DeckBayCompactRow(
    module: DeckBayModule,
    lastActiveModule: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: DeckModuleBayBindings
) {
    if (module == DeckBayModule.NONE) {
        Box(modifier = Modifier.fillMaxSize()) {
            RestoreModulePill(
                onClick = {
                    bindings.onMarkInteraction()
                    onSelectModule(lastActiveModule)
                },
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        return
    }
    Row(
        modifier = Modifier
            .fillMaxSize()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BayModuleSwitcherChips(
            selected = module,
            onSelect = { target ->
                bindings.onMarkInteraction()
                onSelectModule(target)
            },
            pillHeightDp = 22.dp
        )
        DeckBayCompactModuleExtras(module = module, bindings = bindings)
    }
}

@Composable
private fun DeckBayCompactModuleExtras(module: DeckBayModule, bindings: DeckModuleBayBindings) {
    when (module) {
        DeckBayModule.WHITEBOARD -> {
            CompactBayPill(
                label = "⛶",
                selected = false,
                onClick = {
                    bindings.onMarkInteraction()
                    bindings.whiteboard.onExpandModal()
                }
            )
            CompactBayPill(
                label = "📎",
                selected = false,
                onClick = {
                    bindings.onMarkInteraction()
                    bindings.whiteboard.onPickFile()
                }
            )
        }
        DeckBayModule.QUICK_SHELF -> {
            val strings = LocalAppStrings.current
            for (capsule in QuickShelfLogic.DEFAULT_CAPSULES) {
                CompactBayPill(
                    label = strings.quickShelfCapsuleLabel(capsule.id, capsule.label),
                    selected = false,
                    onClick = {
                        bindings.onMarkInteraction()
                        when (val act = capsule.action) {
                            is QuickShelfCapsuleAction.TextCommand -> {
                                bindings.onQuickShelfTextCommand(act.text, false)
                            }
                            is QuickShelfCapsuleAction.ControlBytes -> {
                                bindings.onQuickShelfControlBytes(act.bytes)
                            }
                            QuickShelfCapsuleAction.ClearScreen -> {
                                bindings.onQuickShelfClearScreen()
                            }
                        }
                    }
                )
            }
        }
        DeckBayModule.THEATER -> {
            val strings = LocalAppStrings.current
            CompactBayPill(
                label = strings.theaterMatchupLabel(bindings.theaterMatchup),
                selected = false,
                onClick = {
                    bindings.onMarkInteraction()
                    bindings.onSelectTheaterMatchup(bindings.theaterMatchup.next())
                }
            )
        }
        DeckBayModule.LIVE_BOARD -> {
            HerdrBoardCompactBayPills(
                activeSession = bindings.activeSession,
                onMarkInteraction = bindings.onMarkInteraction
            )
        }
        DeckBayModule.TRACKPAD,
        DeckBayModule.NONE,
        DeckBayModule.TELEMETRY -> Unit
    }
}

@Composable
private fun DeckBayFullContent(
    module: DeckBayModule,
    lastActiveModule: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: DeckModuleBayBindings
) {
    if (module == DeckBayModule.NONE) {
        Box(modifier = Modifier.fillMaxSize()) {
            RestoreModulePill(
                onClick = {
                    bindings.onMarkInteraction()
                    onSelectModule(lastActiveModule)
                },
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        return
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        BayHeaderBar(
            selected = module,
            onSelectModule = { target ->
                bindings.onMarkInteraction()
                onSelectModule(target)
            }
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            DeckBayModuleSlotBody(
                module = module,
                onSelectModule = onSelectModule,
                bindings = bindings
            )
        }
    }
}

@Composable
private fun DeckBayModuleSlotBody(
    module: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: DeckModuleBayBindings
) {
    when (module) {
        DeckBayModule.TRACKPAD -> TrackpadStrip(
            hapticEnabled = bindings.hapticEnabled,
            onVerticalScrollStep = bindings.onTrackpadVerticalStep,
            onHorizontalStep = bindings.onTrackpadHorizontalStep,
            hapticStrength = bindings.hapticStrength,
            feedbackController = bindings.feedbackController,
            modifier = Modifier.fillMaxSize()
        )
        DeckBayModule.WHITEBOARD -> {
            val triggerSend = LocalSketchSendTrigger.current
            val sendFromThisSlot: (() -> Unit)? = triggerSend?.let { send ->
                { send { onSelectModule(DeckBayModule.THEATER) } }
            }
            CompositionLocalProvider(LocalSketchToTheaterAction provides sendFromThisSlot) {
                UnifiedBayWhiteboardPanel(
                    bindings = bindings.whiteboard,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        DeckBayModule.TELEMETRY -> HostTelemetryPanel(
            telemetryState = bindings.telemetryState,
            activeSession = bindings.activeSession,
            onRefresh = bindings.onTelemetryRefresh,
            onMarkInteraction = bindings.onMarkInteraction,
            modifier = Modifier.fillMaxSize()
        )
        DeckBayModule.LIVE_BOARD -> HerdrBoardFullBayContent(
            activeSession = bindings.activeSession,
            onMarkInteraction = bindings.onMarkInteraction,
            modifier = Modifier.fillMaxSize()
        )
        DeckBayModule.QUICK_SHELF -> QuickShelfPanel(
            entries = bindings.quickShelfEntries,
            onTriggerTextCommand = bindings.onQuickShelfTextCommand,
            onSendControlBytes = bindings.onQuickShelfControlBytes,
            onClearScreen = bindings.onQuickShelfClearScreen,
            onInsertShelfText = bindings.onQuickShelfInsertEntry,
            onMarkInteraction = bindings.onMarkInteraction,
            modifier = Modifier.fillMaxSize()
        )
        DeckBayModule.THEATER -> CompositionLocalProvider(LocalTheaterTelemetryState provides bindings.telemetryState) {
            CyberTheaterPanel(
                activeSession = bindings.activeSession,
                protectionStage = bindings.protectionStage,
                matchup = bindings.theaterMatchup,
                onSelectMatchup = bindings.onSelectTheaterMatchup,
                onMarkInteraction = bindings.onMarkInteraction,
                isVisible = true,
                hapticEnabled = bindings.hapticEnabled,
                hapticStrength = bindings.hapticStrength,
                feedbackController = bindings.feedbackController,
                modifier = Modifier.fillMaxSize()
            )
        }
        DeckBayModule.NONE -> Unit
    }
}

internal fun visibleDeckBayModules(allowNone: Boolean): List<DeckBayModule> = if (allowNone) {
    DeckBayModule.entries
} else {
    DeckBayModule.entries.filter { it != DeckBayModule.NONE }
}

@Composable
private fun BayHeaderBar(selected: DeckBayModule, onSelectModule: (DeckBayModule) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BayModuleSwitcherChips(
            selected = selected,
            onSelect = onSelectModule,
            pillHeightDp = 30.dp
        )
    }
}

@Composable
private fun BayModuleSwitcherChips(
    selected: DeckBayModule,
    onSelect: (DeckBayModule) -> Unit,
    pillHeightDp: Dp = 22.dp
) {
    val strings = LocalAppStrings.current
    val allowNone = LocalBayAllowsNone.current
    visibleDeckBayModules(allowNone).forEach { mod ->
        CompactBayPill(
            label = strings.deckBayModuleSwitcherChipLabel(mod),
            selected = selected == mod,
            onClick = { onSelect(mod) },
            pillHeightDp = pillHeightDp
        )
    }
}

private data class CompactBayPillColors(
    val bg: Color,
    val fg: Color,
    val border: Color
)

private data class CompactBayPillMetrics(
    val cornerDp: Dp,
    val horizPadDp: Dp,
    val fontSizeDp: Dp,
    val lineHeightDp: Dp
)

private fun resolveCompactBayPillColors(
    selected: Boolean,
    visualTheme: DeckVisualTheme,
    intensity: Float
): CompactBayPillColors {
    if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        return if (selected) {
            CompactBayPillColors(
                bg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f),
                fg = NeonGlassColors.ActiveCyanInk,
                border = Color(0xFFE8FDFF)
            )
        } else {
            CompactBayPillColors(
                bg = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.50f),
                fg = NeonGlassColors.InkUtilitySub,
                border = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.30f + 0.18f * intensity)
            )
        }
    }
    val tokens = themeSurfaceTokens(visualTheme)
    return if (selected) {
        CompactBayPillColors(
            bg = tokens.selectedBg,
            fg = tokens.selectedText,
            border = tokens.selectedBg
        )
    } else {
        CompactBayPillColors(
            bg = tokens.cardBg,
            fg = tokens.textSecondary,
            border = tokens.border
        )
    }
}

private fun resolveCompactBayPillMetrics(isFullTab: Boolean): CompactBayPillMetrics = if (isFullTab) {
    CompactBayPillMetrics(cornerDp = 8.dp, horizPadDp = 10.dp, fontSizeDp = 11.5.dp, lineHeightDp = 13.dp)
} else {
    CompactBayPillMetrics(cornerDp = 6.dp, horizPadDp = 7.dp, fontSizeDp = 9.5.dp, lineHeightDp = 11.dp)
}

@Composable
private fun CompactBayPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pillHeightDp: Dp = 22.dp
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val colors = resolveCompactBayPillColors(selected, visualTheme, intensity)
    val pillMetrics = resolveCompactBayPillMetrics(pillHeightDp >= 26.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(pillHeightDp)
            .clip(RoundedCornerShape(pillMetrics.cornerDp))
            .background(colors.bg)
            .border(0.8.dp, colors.border, RoundedCornerShape(pillMetrics.cornerDp))
            .clickable(onClick = onClick)
            .padding(horizontal = pillMetrics.horizPadDp)
    ) {
        Text(
            text = label,
            color = colors.fg,
            fontSize = with(density) { pillMetrics.fontSizeDp.toSp() },
            lineHeight = with(density) { pillMetrics.lineHeightDp.toSp() },
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun RestoreModulePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)

    val bg = if (isGlass) {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.42f)
    } else {
        tokens.cardBg.copy(alpha = 0.85f)
    }
    val fg = if (isGlass) {
        NeonGlassColors.InkUtilitySub.copy(alpha = 0.85f)
    } else {
        tokens.textSecondary
    }
    val border = if (isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = 0.32f)
    } else {
        tokens.border.copy(alpha = 0.85f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = LocalAppStrings.current.deck.bayRestoreModule,
            color = fg,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun HerdrBoardCompactBayPills(activeSession: ShellSession?, onMarkInteraction: () -> Unit) {
    val bindings = LocalHerdrBoardHostBindings.current ?: return
    val strings = LocalAppStrings.current
    val snapshot = bindings.boardState.snapshotFor(activeSession?.id)
    val label = snapshot?.targetLabel?.let { "📡 $it" } ?: "📡 ${strings.overlays.herdrBoardPickerFallback}"
    CompactBayPill(
        label = label,
        selected = false,
        onClick = {
            onMarkInteraction()
            bindings.onExpandModal()
        }
    )
    CompactBayPill(
        label = "↻",
        selected = false,
        onClick = {
            onMarkInteraction()
            bindings.onRefresh()
        }
    )
    CompactBayPill(
        label = "⛶",
        selected = false,
        onClick = {
            onMarkInteraction()
            bindings.onExpandModal()
        }
    )
}

@Composable
private fun HerdrBoardFullBayContent(
    activeSession: ShellSession?,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bindings = LocalHerdrBoardHostBindings.current ?: return
    HerdrBoardPanel(
        boardState = bindings.boardState,
        activeSession = activeSession,
        callbacks = HerdrBoardPanelCallbacks(
            onSelectTarget = bindings.onSelectTarget,
            onRefresh = bindings.onRefresh,
            onExpandModal = bindings.onExpandModal,
            onMarkInteraction = onMarkInteraction
        ),
        modifier = modifier
    )
}
