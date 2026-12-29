/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

/**
 * Five parallel ergonomic input scenarios resolved automatically from the physical display/form factor:
 * Dual-Screen -> [DUAL_SCREEN], Portrait -> [PORTRAIT], Landscape -> [LEFT_ONE_HANDED] / [SPLIT] / [RIGHT_ONE_HANDED].
 */
enum class DeckInputScenario {
    SPLIT,
    LEFT_ONE_HANDED,
    RIGHT_ONE_HANDED,
    PORTRAIT,
    DUAL_SCREEN
}

/** Whether Chinese 9-key T9 mode is permitted in this input scenario (all except 2-handed Split). */
val DeckInputScenario.supportsT9: Boolean
    get() = this != DeckInputScenario.SPLIT

fun resolveActiveInputScenario(
    isDualScreenDeck: Boolean,
    isPortraitLayout: Boolean,
    handMode: DeckHandMode
): DeckInputScenario = when {
    isDualScreenDeck -> DeckInputScenario.DUAL_SCREEN
    isPortraitLayout -> DeckInputScenario.PORTRAIT
    else -> when (handMode) {
        DeckHandMode.SPLIT -> DeckInputScenario.SPLIT
        DeckHandMode.LEFT_ONE_HANDED -> DeckInputScenario.LEFT_ONE_HANDED
        DeckHandMode.RIGHT_ONE_HANDED -> DeckInputScenario.RIGHT_ONE_HANDED
    }
}
