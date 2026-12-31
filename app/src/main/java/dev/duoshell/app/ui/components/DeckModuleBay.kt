/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.i18n.LocalAppStrings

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
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isLifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val sessionSource = remember(bindings.activeSession?.id, bindings.activeSession?.emulator) {
        bindings.activeSession?.let { TheaterSessionSource(sessionId = it.id, emulator = it.emulator) }
    }
    val sharedBindings = remember(bindings, sessionSource, isLifecycleStarted) {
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
            whiteboard = bindings.whiteboard,
            theater = SharedDeckBayTheaterBindings(
                activeSession = sessionSource,
                protectionStage = bindings.protectionStage,
                matchup = bindings.theaterMatchup,
                onSelectMatchup = bindings.onSelectTheaterMatchup,
                isLifecycleStarted = isLifecycleStarted
            ),
            defaultFallbackModule = DeckBayModule.WHITEBOARD
        )
    }
    val extraSlots = DeckModuleBayExtraSlotRenderers(
        renderCompactExtras = { mod ->
            if (mod == DeckBayModule.LIVE_BOARD) {
                HerdrBoardCompactBayPills(bindings.activeSession, bindings.onMarkInteraction)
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
        }
    )
    val telemetryFeedProvider = remember(bindings.telemetryState, bindings.activeSession?.id) {
        { bindings.telemetryState.snapshotFor(bindings.activeSession?.id).toOrbitalFeed() }
    }
    CompositionLocalProvider(LocalOrbitalTelemetryFeed provides telemetryFeedProvider) {
        SharedDeckModuleBay(
            module = module,
            onSelectModule = onSelectModule,
            bindings = sharedBindings,
            extraSlots = extraSlots,
            modifier = modifier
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
