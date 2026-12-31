/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.window.DialogProperties

expect fun bookReaderDialogProperties(): DialogProperties

expect fun isBookReaderPlatformDismissKey(key: Key): Boolean
