/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable

/**
 * Returns a lambda indicating whether the host window is active/started and OS accessibility /
 * low-power settings currently allow ambient GPU motion.
 */
@Composable
expect fun rememberAmbientMotionPolicy(): Pair<Boolean, () -> Boolean>
