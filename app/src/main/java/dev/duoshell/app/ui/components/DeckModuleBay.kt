/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.i18n.LocalAppStrings

internal val LocalSketchSendTrigger = compositionLocalOf<((() -> Unit) -> Unit)?> { null }

internal data class HerdrBoardHostBindings(
    val boardState: HerdrBoardState,
    val onSelectTarget: (String, String) -> Unit,
    val onRefresh: () -> Unit,
    val onExpandModal: () -> Unit
)

internal val LocalHerdrBoardHostBindings = compositionLocalOf<HerdrBoardHostBindings?> { null }

internal fun visibleDeckBayModules(allowNone: Boolean): List<DeckBayModule> =
    supportedDeckBayModules(DuoShellPlatformCapabilities.AndroidDefault, allowNone)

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
    val sharedBindings = remember(bindings) {
        SharedDeckModuleBayBindings(
            onMarkInteraction = bindings.onMarkInteraction,
            hapticEnabled = bindings.hapticEnabled,
            hapticStrength = bindings.hapticStrength,
            feedbackPort = bindings.feedbackController,
            onTrackpadVerticalStep = bindings.onTrackpadVerticalStep,
            onTrackpadHorizontalStep = bindings.onTrackpadHorizontalStep,
            quickShelfEntries = bindings.quickShelfEntries,
            quickShelfCallbacks = QuickShelfCallbacks(
                onTriggerTextCommand = bindings.onQuickShelfTextCommand,
                onSendControlBytes = bindings.onQuickShelfControlBytes,
                onClearScreen = bindings.onQuickShelfClearScreen,
                onInsertShelfText = bindings.onQuickShelfInsertEntry,
                onMarkInteraction = bindings.onMarkInteraction
            ),
            defaultFallbackModule = DeckBayModule.WHITEBOARD
        )
    }
    val extraSlots = DeckModuleBayExtraSlotRenderers(
        renderCompactExtras = { mod -> DeckBayCompactModuleExtras(mod, bindings) },
        renderWhiteboard = { fill ->
            val triggerSend = LocalSketchSendTrigger.current
            val sendFromThisSlot: (() -> Unit)? = triggerSend?.let { send ->
                { send { onSelectModule(DeckBayModule.THEATER) } }
            }
            CompositionLocalProvider(LocalSketchToTheaterAction provides sendFromThisSlot) {
                UnifiedBayWhiteboardPanel(bindings = bindings.whiteboard, modifier = fill)
            }
        },
        renderTelemetry = { fill ->
            HostTelemetryPanel(
                telemetryState = bindings.telemetryState,
                activeSession = bindings.activeSession,
                onRefresh = bindings.onTelemetryRefresh,
                onMarkInteraction = bindings.onMarkInteraction,
                modifier = fill
            )
        },
        renderLiveBoard = { fill ->
            HerdrBoardFullBayContent(
                activeSession = bindings.activeSession,
                onMarkInteraction = bindings.onMarkInteraction,
                modifier = fill
            )
        },
        renderTheater = { fill ->
            CompositionLocalProvider(LocalTheaterTelemetryState provides bindings.telemetryState) {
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
                    modifier = fill
                )
            }
        }
    )
    SharedDeckModuleBay(
        module = module,
        onSelectModule = onSelectModule,
        bindings = sharedBindings,
        extraSlots = extraSlots,
        modifier = modifier
    )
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
        DeckBayModule.LIVE_BOARD -> HerdrBoardCompactBayPills(bindings.activeSession, bindings.onMarkInteraction)
        DeckBayModule.TRACKPAD, DeckBayModule.QUICK_SHELF, DeckBayModule.NONE, DeckBayModule.TELEMETRY -> Unit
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
