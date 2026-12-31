/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable

/**
 * Cross-platform back-button interceptor: delegates to `androidx.activity.compose.BackHandler`
 * on Android and is a no-op on iOS.
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
