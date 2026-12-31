/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.duoshell.app.settings.KeyboardMode

@Immutable
data class KeyboardModeQuickSwitch(
    val activeMode: KeyboardMode,
    val onSelectMode: (KeyboardMode) -> Unit
)

val LocalKeyboardModeQuickSwitch = staticCompositionLocalOf<KeyboardModeQuickSwitch?> { null }
