/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode

fun selectPrimaryBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    primaryBayModule = module,
    trackpadEnabled = module != DeckBayModule.NONE,
    deckBayMigrated = true
)

fun selectDualScreenBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    dualScreenBayModule = AppSettings.sanitizeNonNoneBoardModule(module),
    boardModuleMigrated = true
)

fun selectPortraitBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    portraitBayModule = AppSettings.sanitizeNonNoneBoardModule(module),
    boardModuleMigrated = true
)

fun selectLeftSplitBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    leftSplitBayModule = module,
    streamlinedDualBayEnabled = module != DeckBayModule.NONE,
    deckBayMigrated = true,
    telemetryDefaultApplied = true
)

fun applySketchSceneToTheaterSettings(
    current: AppSettings,
    sceneJson: String,
    switchActiveWhiteboardSlot: Boolean
): AppSettings {
    val safeRotationMode = if (
        current.theaterRotationMode != TheaterRotationMode.OFF &&
        TheaterMatchup.SKETCH_PHYSICS_SANDBOX !in current.theaterRotationMode.pool()
    ) {
        TheaterRotationMode.OFF
    } else {
        current.theaterRotationMode
    }
    val base = current.copy(
        sketchTheaterSceneJson = sceneJson,
        theaterMatchup = TheaterMatchup.SKETCH_PHYSICS_SANDBOX,
        theaterRotationMode = safeRotationMode,
        deckBayMigrated = true
    )
    if (!switchActiveWhiteboardSlot) return base
    return when {
        base.handMode == DeckHandMode.SPLIT &&
            base.effectiveLeftSplitBayModule() == DeckBayModule.WHITEBOARD &&
            base.primaryBayModule != DeckBayModule.WHITEBOARD -> {
            base.copy(
                leftSplitBayModule = DeckBayModule.THEATER,
                streamlinedDualBayEnabled = true
            )
        }
        base.primaryBayModule == DeckBayModule.WHITEBOARD -> {
            base.copy(primaryBayModule = DeckBayModule.THEATER)
        }
        base.handMode == DeckHandMode.SPLIT &&
            base.effectiveLeftSplitBayModule() == DeckBayModule.WHITEBOARD -> {
            base.copy(
                leftSplitBayModule = DeckBayModule.THEATER,
                streamlinedDualBayEnabled = true
            )
        }
        else -> base.copy(primaryBayModule = DeckBayModule.THEATER)
    }
}
