/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

const val EINK_KEY_HOLD_DURATION_MS = 260L

@Composable
fun rememberEinkHeldPressedState(
    interactionSource: InteractionSource,
    isEinkTheme: Boolean,
    holdDurationMs: Long = EINK_KEY_HOLD_DURATION_MS
): Boolean {
    val rawPressed by interactionSource.collectIsPressedAsState()
    if (!isEinkTheme) return rawPressed
    var held by remember(interactionSource) { mutableStateOf(false) }
    LaunchedEffect(rawPressed, holdDurationMs) {
        if (rawPressed) {
            held = true
        } else if (held) {
            delay(holdDurationMs)
            held = false
        }
    }
    return rawPressed || held
}
