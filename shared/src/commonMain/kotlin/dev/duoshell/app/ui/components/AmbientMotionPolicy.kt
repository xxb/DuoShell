/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

val LocalKeyPulseMotionOverride = compositionLocalOf<Boolean?> { null }
val LocalKeyPulseCountObserver = compositionLocalOf<((Int) -> Unit)?> { null }

/**
 * Returns a lambda indicating whether the host window is active/started and OS accessibility /
 * low-power settings currently allow ambient GPU motion.
 */
@Composable
expect fun rememberAmbientMotionPolicy(): Pair<Boolean, () -> Boolean>

/**
 * Resolves `(isUiStarted, pulseMotionAllowed)` using the platform ambient motion policy,
 * [LocalKeyPulseMotionOverride], and caller-supplied [motionSuppressed].
 */
@Composable
fun rememberKeyPulseMotionAllowed(motionSuppressed: Boolean = false): Pair<Boolean, Boolean> {
    val (isUiStarted, canContinue) = rememberAmbientMotionPolicy()
    val forceOverride = LocalKeyPulseMotionOverride.current
    val pulseAllowed = isUiStarted && (forceOverride ?: (!motionSuppressed && canContinue()))
    return isUiStarted to pulseAllowed
}
