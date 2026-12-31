/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ui.components.QuickShelfCallbacks
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.QuickShelfEntryKind
import dev.duoshell.app.ui.components.QuickShelfLogic
import dev.duoshell.app.ui.components.SharedDeckBayLiveBoardBindings
import dev.duoshell.app.ui.components.SharedDeckBayTelemetryBindings
import dev.duoshell.app.ui.components.SharedDeckBayTheaterBindings
import dev.duoshell.app.ui.components.SharedDeckModuleBay
import dev.duoshell.app.ui.components.SharedDeckModuleBayBindings
import dev.duoshell.app.ui.components.TheaterDeckSide
import dev.duoshell.app.ui.components.TheaterKeyImpulseKind
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.TrackpadPointerBindings
import dev.duoshell.app.ui.components.TrackpadPointerHostCallbacks
import dev.duoshell.app.ui.components.TrackpadPointerTarget
import dev.duoshell.app.ui.components.buildSharedTrackpadPointerBindings
import dev.duoshell.terminal.TerminalPointerController

@Stable
internal class IosQuickShelfHistoryState {
    var entries by mutableStateOf<List<QuickShelfEntry>>(emptyList())
        private set

    fun recordClipboard(text: String) {
        entries = QuickShelfLogic.recordShelfEntry(
            existing = entries,
            text = text,
            kind = QuickShelfEntryKind.CLIPBOARD,
            isPasswordPromptActive = false
        )
    }
}

@Composable
internal fun rememberIosTrackpadPointerBindings(
    pointerController: TerminalPointerController,
    services: IosRootServices,
    inputRuntime: IosDeckInputRuntime,
    onMarkInteraction: () -> Unit,
    onCopyLocalText: (String) -> Unit
): TrackpadPointerBindings = remember(pointerController, services, inputRuntime, onMarkInteraction, onCopyLocalText) {
    buildSharedTrackpadPointerBindings(
        pointerController = pointerController,
        target = TrackpadPointerTarget(
            activeSessionIdProvider = { services.sessionController.tabs.value.firstOrNull { it.isActive }?.id },
            activeEmulatorProvider = { services.sessionController.emulator }
        ),
        callbacks = TrackpadPointerHostCallbacks(
            onMarkInteraction = onMarkInteraction,
            onSendDirectInput = { bytes -> services.sessionController.sendInputBytes(bytes) },
            onCopyLocalText = onCopyLocalText,
            onFallbackVerticalScroll = inputRuntime.dispatcher::onTrackpadVertical
        )
    )
}

@Composable
internal fun rememberIosBayRuntimeCallbacks(
    inputRuntime: IosDeckInputRuntime,
    onMarkInteraction: () -> Unit,
    theaterSignals: TheaterSignalBus? = null
): IosBayRuntimeCallbacks = remember(inputRuntime, onMarkInteraction, theaterSignals) {
    IosBayRuntimeCallbacks(
        onTrackpadVertical = { up, fast ->
            onMarkInteraction()
            inputRuntime.dispatcher.onTrackpadVertical(up, fast)
        },
        onTrackpadHorizontal = { right ->
            onMarkInteraction()
            inputRuntime.dispatcher.onTrackpadHorizontal(right)
        },
        shelfCallbacks = QuickShelfCallbacks(
            onTriggerTextCommand = { text, enter ->
                onMarkInteraction()
                theaterSignals?.emit(
                    TheaterDeckSide.RIGHT,
                    if (enter) TheaterKeyImpulseKind.HEAVY_ENTER else TheaterKeyImpulseKind.TAP_STRIKE
                )
                inputRuntime.dispatcher.injectQuickCommand(inputRuntime.terminalSink, text, enter)
            },
            onSendControlBytes = { bytes ->
                onMarkInteraction()
                theaterSignals?.recordControlBytes(bytes)
                inputRuntime.dispatcher.sendQuickControlBytes(inputRuntime.terminalSink, bytes)
            },
            onClearScreen = {
                onMarkInteraction()
                inputRuntime.dispatcher.clearActiveTerminalScreen()
            },
            onInsertShelfText = { text ->
                onMarkInteraction()
                inputRuntime.dispatcher.injectQuickCommand(inputRuntime.terminalSink, text, false)
            },
            onMarkInteraction = onMarkInteraction
        )
    )
}

@Composable
internal fun IosDeckModuleBay(
    module: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    ctx: IosDeckSharedPaneContext,
    defaultFallbackModule: DeckBayModule,
    modifier: Modifier = Modifier
) {
    val settings = ctx.settings
    val quickShelfEntries = ctx.quickShelfHistory.entries
    val bindings = remember(
        ctx,
        settings.hapticEnabled,
        settings.hapticStrength,
        settings.theaterMatchup,
        quickShelfEntries,
        defaultFallbackModule
    ) {
        val telemetryBindings = ctx.liveBay.telemetryState?.let { state ->
            SharedDeckBayTelemetryBindings(
                telemetryState = state,
                activeSession = ctx.liveBay.activeOobSession,
                onRefresh = state::requestImmediateRefresh,
                supportsLocalTelemetry = false
            )
        }
        val liveBoardBindings = ctx.liveBay.herdrBoardState?.let { state ->
            SharedDeckBayLiveBoardBindings(
                boardState = state,
                activeSession = ctx.liveBay.activeOobSession,
                onSelectTarget = ctx.layoutActions.onSelectHerdrBoardTarget,
                onRefresh = state::requestImmediateRefresh,
                onExpandModal = ctx.liveBay.onExpandHerdrBoard
            )
        }
        SharedDeckModuleBayBindings(
            onMarkInteraction = ctx.onMarkInteraction,
            hapticEnabled = settings.hapticEnabled,
            hapticStrength = settings.hapticStrength,
            feedbackPort = ctx.feedbackPort,
            onTrackpadVerticalStep = ctx.quickShelfCallbacks.onTrackpadVertical,
            onTrackpadHorizontalStep = ctx.quickShelfCallbacks.onTrackpadHorizontal,
            quickShelfEntries = quickShelfEntries,
            quickShelfCallbacks = ctx.quickShelfCallbacks.shelfCallbacks,
            whiteboard = ctx.whiteboardBindings,
            theater = SharedDeckBayTheaterBindings(
                activeSession = ctx.activeTheaterSession,
                protectionStage = ctx.protectionStage,
                matchup = settings.theaterMatchup,
                onSelectMatchup = ctx.layoutActions.onSelectTheaterMatchup,
                isLifecycleStarted = ctx.isAppForeground
            ),
            telemetry = telemetryBindings,
            liveBoard = liveBoardBindings,
            defaultFallbackModule = defaultFallbackModule
        )
    }
    SharedDeckModuleBay(
        module = module,
        onSelectModule = onSelectModule,
        bindings = bindings,
        modifier = modifier
    )
}

@Stable
internal data class IosBayRuntimeCallbacks(
    val onTrackpadVertical: (Boolean, Boolean) -> Unit,
    val onTrackpadHorizontal: (Boolean) -> Unit,
    val shelfCallbacks: QuickShelfCallbacks
)
