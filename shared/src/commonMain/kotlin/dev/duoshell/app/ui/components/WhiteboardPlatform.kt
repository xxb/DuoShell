/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import dev.duoshell.app.settings.AppLanguage

@Composable
expect fun ProvideSharedDuoLocale(appLanguage: AppLanguage, content: @Composable () -> Unit)

@Composable
expect fun ConfigureFullscreenWhiteboardWindow()
