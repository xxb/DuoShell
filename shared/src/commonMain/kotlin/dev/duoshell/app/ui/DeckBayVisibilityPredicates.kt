/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode

fun isTelemetrySlotVisible(
    settings: AppSettings,
    isPortraitLayout: Boolean = false,
    dualScreenActive: Boolean = false,
    deckVisible: Boolean = true,
    boardActive: Boolean = false
): Boolean = isBayModuleVisible(
    target = DeckBayModule.TELEMETRY,
    settings = settings,
    isPortraitLayout = isPortraitLayout,
    dualScreenActive = dualScreenActive,
    deckVisible = deckVisible,
    boardActive = boardActive
)

fun isLiveBoardSlotVisible(
    settings: AppSettings,
    isPortraitLayout: Boolean = false,
    dualScreenActive: Boolean = false,
    deckVisible: Boolean = true,
    boardActive: Boolean = false
): Boolean = isBayModuleVisible(
    target = DeckBayModule.LIVE_BOARD,
    settings = settings,
    isPortraitLayout = isPortraitLayout,
    dualScreenActive = dualScreenActive,
    deckVisible = deckVisible,
    boardActive = boardActive
)

@Suppress("LongParameterList")
private fun isBayModuleVisible(
    target: DeckBayModule,
    settings: AppSettings,
    isPortraitLayout: Boolean,
    dualScreenActive: Boolean,
    deckVisible: Boolean,
    boardActive: Boolean
): Boolean = when {
    !deckVisible -> false
    dualScreenActive -> boardActive && settings.dualScreenBayModule == target
    isPortraitLayout -> boardActive && settings.portraitBayModule == target
    settings.handMode == DeckHandMode.SPLIT ->
        settings.effectiveLeftSplitBayModule() == target || settings.primaryBayModule == target
    else -> settings.primaryBayModule == target
}
