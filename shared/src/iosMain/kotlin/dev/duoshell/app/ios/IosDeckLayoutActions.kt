/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.runtime.Immutable
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.adjustBottomPadding
import dev.duoshell.app.ui.adjustKeypadHeight
import dev.duoshell.app.ui.adjustOneHandedDeckWidth
import dev.duoshell.app.ui.adjustPortraitKeypadHeight
import dev.duoshell.app.ui.adjustSplitLeftDeckWidth
import dev.duoshell.app.ui.adjustSplitRightDeckWidth
import dev.duoshell.app.ui.applyOneHandedSideRailSplitterDrag
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.applySelectHerdrBoardTargetSettings
import dev.duoshell.app.ui.components.resolveSettingsRotationSelection
import dev.duoshell.app.ui.selectLeftSplitBayModuleSettings
import dev.duoshell.app.ui.selectPortraitBayModuleSettings
import dev.duoshell.app.ui.selectPrimaryBayModuleSettings

@Immutable
internal data class IosDeckLayoutActions(
    val onDragLeftSplitWidth: (Float, Float) -> Unit,
    val onDragRightSplitWidth: (Float, Float) -> Unit,
    val onDragOneHandedWidth: (Float, Float) -> Unit,
    val onDragOneHandedSideRailWidth: (Float, Float) -> Unit,
    val onDragKeypadHeight: (Float, DeckViewportMetrics) -> Unit,
    val onDragPortraitKeypadHeight: (Float, DeckViewportMetrics) -> Unit,
    val onAdjustBottomPadding: (Float, DeckViewportMetrics) -> Unit,
    val onSelectLayoutStyle: (DeckLayoutStyle) -> Unit,
    val onToggleAuxCollapsed: () -> Unit,
    val onTogglePinTool: (DockToolAction) -> Unit,
    val onToggleLayoutLock: () -> Unit,
    val onCycleHandMode: () -> Unit,
    val onSetSideRailCollapsed: (Boolean) -> Unit,
    val onToggleScenarioT9: (DeckInputScenario) -> Unit,
    val onSelectKeyboardMode: (KeyboardMode) -> Unit,
    val onSelectPrimaryBayModule: (DeckBayModule) -> Unit,
    val onSelectLeftSplitBayModule: (DeckBayModule) -> Unit,
    val onSelectPortraitBayModule: (DeckBayModule) -> Unit,
    val onTogglePortraitBayExpanded: () -> Unit,
    val onSetPortraitBayExpanded: (Boolean) -> Unit,
    val onSelectTheaterMatchup: (TheaterMatchup) -> Unit = {},
    val onSelectTheaterRotationMode: (TheaterRotationMode, TheaterMatchup?) -> Unit = { _, _ -> },
    val onSelectHerdrBoardTarget: (String, String) -> Unit = { _, _ -> }
)

@Suppress("LongParameterList")
internal fun createIosDeckLayoutActions(
    settingsRepo: AppSettingsRepository,
    inputRuntime: IosDeckInputRuntime,
    visibilityHost: IosDeckVisibilityHost = IosDeckVisibilityHost(),
    theaterSignals: TheaterSignalBus? = null,
    herdrTargetContextProvider: () -> Pair<String?, dev.duoshell.app.ssh.HerdrBoardSnapshot?> = { null to null }
): IosDeckLayoutActions = IosDeckLayoutActions(
    onDragLeftSplitWidth = { dx, w -> settingsRepo.update { adjustSplitLeftDeckWidth(it, dx, w) } },
    onDragRightSplitWidth = { dx, w -> settingsRepo.update { adjustSplitRightDeckWidth(it, -dx, w) } },
    onDragOneHandedWidth = { delta, w -> settingsRepo.update { adjustOneHandedDeckWidth(it, delta, w) } },
    onDragOneHandedSideRailWidth = { dx, w -> settingsRepo.update { applyOneHandedSideRailSplitterDrag(it, dx, w) } },
    onDragKeypadHeight = { dy, metrics ->
        settingsRepo.update {
            adjustKeypadHeight(it, dy, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
        }
    },
    onDragPortraitKeypadHeight = { dy, metrics ->
        settingsRepo.update {
            adjustPortraitKeypadHeight(it, dy, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
        }
    },
    onAdjustBottomPadding = { delta, metrics ->
        settingsRepo.update {
            adjustBottomPadding(it, delta, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
        }
    },
    onSelectLayoutStyle = { style -> settingsRepo.update { it.copy(deckLayoutStyle = style) } },
    onToggleAuxCollapsed = {
        settingsRepo.update { it.copy(streamlinedAuxCollapsed = !it.streamlinedAuxCollapsed) }
    },
    onTogglePinTool = { tool -> settingsRepo.update { it.togglePinnedDockTool(tool) } },
    onToggleLayoutLock = { settingsRepo.update { it.copy(layoutUnlocked = !it.layoutUnlocked) } },
    onCycleHandMode = { settingsRepo.update { it.copy(handMode = it.handMode.nextCycle()) } },
    onSetSideRailCollapsed = { collapsed -> settingsRepo.update { it.copy(oneHandedSideRailCollapsed = collapsed) } },
    onToggleScenarioT9 = { scenario -> inputRuntime.toggleScenarioT9(scenario) },
    onSelectKeyboardMode = { mode ->
        inputRuntime.dispatcher.clearPreEdit()
        val normalized = normalizeIosKeyboardMode(mode)
        settingsRepo.update { current: AppSettings ->
            current.copy(
                keyboardMode = normalized,
                integratedDuoImeDefaultMigrated = true,
                showIntegratedDuoImeRolloutHint = false
            )
        }
    },
    onSelectPrimaryBayModule = { mod -> settingsRepo.update { selectPrimaryBayModuleSettings(it, mod) } },
    onSelectLeftSplitBayModule = { mod -> settingsRepo.update { selectLeftSplitBayModuleSettings(it, mod) } },
    onSelectPortraitBayModule = { mod -> settingsRepo.update { selectPortraitBayModuleSettings(it, mod) } },
    onTogglePortraitBayExpanded = {
        visibilityHost.state.portraitBoardActive = !visibilityHost.state.portraitBoardActive
    },
    onSetPortraitBayExpanded = { expanded ->
        visibilityHost.state.portraitBoardActive = expanded
    },
    onSelectTheaterMatchup = { matchup ->
        settingsRepo.update { it.copy(theaterMatchup = matchup, deckBayMigrated = true) }
        theaterSignals?.notifyManualMatchupSelected()
    },
    onSelectTheaterRotationMode = { mode, liveDisplayed ->
        settingsRepo.update { current ->
            resolveSettingsRotationSelection(
                current = current,
                targetMode = mode,
                liveDisplayedMatchup = liveDisplayed ?: theaterSignals?.displayedMatchup?.value
            )
        }
    },
    onSelectHerdrBoardTarget = { target, hint ->
        val (focusedHerdr, boardSnapshot) = herdrTargetContextProvider()
        settingsRepo.update { current ->
            applySelectHerdrBoardTargetSettings(
                current = current,
                targetAddress = target,
                targetHint = hint,
                focusedHerdrTerminal = focusedHerdr,
                currentBoardSnapshot = boardSnapshot
            )
        }
    }
)
