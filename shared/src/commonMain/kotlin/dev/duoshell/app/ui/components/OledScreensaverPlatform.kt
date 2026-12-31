/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable

/** Returns the current local wall-clock time formatted as 24-hour `HH:mm`. */
expect fun formatCurrentLocalClockHm(): String

/**
 * Applies a temporary hardware screen-brightness override while the OLED screensaver is active
 * in the foreground and strictly restores the original brightness on wake, backgrounding, or disposal.
 */
@Composable
expect fun OledScreensaverBrightnessEffect(active: Boolean, isForeground: Boolean, targetBrightness: Float)
