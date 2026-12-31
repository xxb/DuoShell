/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule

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
