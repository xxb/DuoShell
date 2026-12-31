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
import dev.duoshell.app.ssh.asOutOfBandExecSession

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
    val herdrBindings = LocalHerdrBoardHostBindings.current
    val oobSession = remember(bindings.activeSession) { bindings.activeSession?.asOutOfBandExecSession() }
    val sessionSource = remember(bindings.activeSession?.id, bindings.activeSession?.emulator) {
        bindings.activeSession?.let { TheaterSessionSource(sessionId = it.id, emulator = it.emulator) }
    }
    val sharedBindings = remember(bindings, oobSession, sessionSource, herdrBindings, isLifecycleStarted) {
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
            telemetry = SharedDeckBayTelemetryBindings(
                telemetryState = bindings.telemetryState,
                activeSession = oobSession,
                onRefresh = bindings.onTelemetryRefresh,
                supportsLocalTelemetry = true
            ),
            liveBoard = herdrBindings?.let { herdr ->
                SharedDeckBayLiveBoardBindings(
                    boardState = herdr.boardState,
                    activeSession = oobSession,
                    onSelectTarget = herdr.onSelectTarget,
                    onRefresh = herdr.onRefresh,
                    onExpandModal = herdr.onExpandModal
                )
            },
            defaultFallbackModule = DeckBayModule.WHITEBOARD
        )
    }
    val telemetryFeedProvider = remember(bindings.telemetryState, bindings.activeSession?.id) {
        { bindings.telemetryState.snapshotFor(bindings.activeSession?.id).toOrbitalFeed() }
    }
    CompositionLocalProvider(LocalOrbitalTelemetryFeed provides telemetryFeedProvider) {
        SharedDeckModuleBay(
            module = module,
            onSelectModule = onSelectModule,
            bindings = sharedBindings,
            modifier = modifier
        )
    }
}
