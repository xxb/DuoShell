/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.OutOfBandExecSession

val LocalBayAllowsNone = compositionLocalOf { true }

enum class DeckBayRenderMode {
    SPACER,
    COMPACT_ROW,
    FULL
}

fun resolveDeckBayRenderMode(maxHeightDp: Float, maxWidthDp: Float): DeckBayRenderMode = when {
    !maxHeightDp.isFinite() || !maxWidthDp.isFinite() || maxHeightDp < 22f || maxWidthDp < 48f ->
        DeckBayRenderMode.SPACER
    maxHeightDp < 52f -> DeckBayRenderMode.COMPACT_ROW
    else -> DeckBayRenderMode.FULL
}

fun supportedDeckBayModules(capabilities: DuoShellPlatformCapabilities, allowNone: Boolean): List<DeckBayModule> =
    DeckBayModule.entries.filter { module ->
        module in capabilities.supportedBayModules && (allowNone || module != DeckBayModule.NONE)
    }

fun resolveSupportedBayModule(
    requested: DeckBayModule,
    capabilities: DuoShellPlatformCapabilities,
    allowNone: Boolean,
    fallback: DeckBayModule = DeckBayModule.TRACKPAD
): DeckBayModule {
    val allowed = capabilities.supportedBayModules
    return when {
        requested == DeckBayModule.NONE && allowNone && DeckBayModule.NONE in allowed -> DeckBayModule.NONE
        requested != DeckBayModule.NONE && requested in allowed -> requested
        fallback != DeckBayModule.NONE && fallback in allowed -> fallback
        else -> supportedDeckBayModules(capabilities, allowNone).firstOrNull() ?: DeckBayModule.NONE
    }
}

@Stable
data class SharedDeckBayTheaterBindings(
    val activeSession: TheaterSessionSource? = null,
    val protectionStage: IdleProtectionStage = IdleProtectionStage.ACTIVE,
    val matchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
    val onSelectMatchup: (TheaterMatchup) -> Unit = {},
    val isLifecycleStarted: Boolean = true
)

@Stable
data class SharedDeckBayTelemetryBindings(
    val telemetryState: HostTelemetryState,
    val activeSession: OutOfBandExecSession?,
    val onRefresh: () -> Unit,
    val supportsLocalTelemetry: Boolean = false
)

@Stable
data class SharedDeckBayLiveBoardBindings(
    val boardState: HerdrBoardState,
    val activeSession: OutOfBandExecSession?,
    val onSelectTarget: (targetAddress: String, targetHint: String) -> Unit,
    val onRefresh: () -> Unit,
    val onExpandModal: () -> Unit
)

@Stable
data class SharedDeckModuleBayBindings(
    val onMarkInteraction: () -> Unit,
    val hapticEnabled: Boolean,
    val hapticStrength: Int,
    val feedbackPort: DeckKeyFeedbackPort?,
    val onTrackpadVerticalStep: (scrollUp: Boolean, fastPage: Boolean) -> Unit,
    val onTrackpadHorizontalStep: (moveRight: Boolean) -> Unit,
    val quickShelfEntries: List<QuickShelfEntry> = emptyList(),
    val quickShelfCallbacks: QuickShelfCallbacks = QuickShelfCallbacks(),
    val whiteboard: WhiteboardSurfaceBindings? = null,
    val theater: SharedDeckBayTheaterBindings? = null,
    val telemetry: SharedDeckBayTelemetryBindings? = null,
    val liveBoard: SharedDeckBayLiveBoardBindings? = null,
    val defaultFallbackModule: DeckBayModule = DeckBayModule.TRACKPAD
)

@Stable
data class DeckModuleBayExtraSlotRenderers(
    val renderCompactExtras: (@Composable (DeckBayModule) -> Unit)? = null,
    val renderWhiteboard: (@Composable (Modifier) -> Unit)? = null,
    val renderTelemetry: (@Composable (Modifier) -> Unit)? = null,
    val renderLiveBoard: (@Composable (Modifier) -> Unit)? = null,
    val renderTheater: (@Composable (Modifier) -> Unit)? = null
)
