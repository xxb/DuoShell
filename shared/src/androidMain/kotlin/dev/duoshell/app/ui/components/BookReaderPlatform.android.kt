/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.window.DialogProperties

actual fun bookReaderDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

actual fun isBookReaderPlatformDismissKey(key: Key): Boolean = key == Key.Back
