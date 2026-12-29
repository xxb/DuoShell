/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import dev.duoshell.app.settings.DeckVisualTheme

val DeckVisualTheme.isEink: Boolean
    get() = this == DeckVisualTheme.EINK_MONOCHROME
