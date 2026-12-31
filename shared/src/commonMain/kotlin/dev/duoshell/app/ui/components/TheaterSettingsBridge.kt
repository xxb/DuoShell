/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import kotlinx.coroutines.flow.StateFlow

/**
 * Cross-platform read/notify port consumed by shared Theater settings pages without referencing
 * Android-only `TheaterSignalBus`.
 */
@Stable
interface TheaterDisplaySignalPort {
    val displayedMatchup: StateFlow<TheaterMatchup?>

    fun notifyManualMatchupSelected()
}

val LocalTheaterDisplaySignalPort = compositionLocalOf<TheaterDisplaySignalPort?> { null }

fun resolveSettingsRotationSelection(
    current: AppSettings,
    targetMode: TheaterRotationMode,
    liveDisplayedMatchup: TheaterMatchup?
): AppSettings {
    val pinnedMatchup = if (targetMode == TheaterRotationMode.OFF &&
        current.theaterRotationMode != TheaterRotationMode.OFF &&
        liveDisplayedMatchup != null
    ) {
        liveDisplayedMatchup
    } else {
        current.theaterMatchup
    }
    return current.copy(
        theaterMatchup = pinnedMatchup,
        theaterRotationMode = targetMode
    )
}

fun resolveSettingsHighlightedMatchup(settings: AppSettings, liveDisplayedMatchup: TheaterMatchup?): TheaterMatchup =
    if (settings.theaterRotationMode != TheaterRotationMode.OFF && liveDisplayedMatchup != null) {
        liveDisplayedMatchup
    } else {
        settings.theaterMatchup
    }
