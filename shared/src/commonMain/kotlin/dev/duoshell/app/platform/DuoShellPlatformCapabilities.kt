/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.platform

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Single-source capability flags gating platform-restricted controls inside the shared Compose UI.
 *
 * Android and iOS render the exact same composables and theme/dock chrome; only capabilities that
 * are physically unavailable on a given OS (or awaiting a later unification phase) are hidden.
 */
@Immutable
data class DuoShellPlatformCapabilities(
    val supportsSecondaryDisplay: Boolean,
    val supportsAndroidForegroundKeepAlive: Boolean,
    val supportsSystemImeBar: Boolean,
    val supportsVoiceInput: Boolean,
    val supportsRemoteSshSync: Boolean,
    val supportsBookReader: Boolean,
    val supportsOledScreensaver: Boolean,
    val supportsHardwareKeyboardAutoHide: Boolean,
    val supportsHandModeToggle: Boolean,
    val supportsLayoutUnlock: Boolean,
    val supportsClassicKeyboardMode: Boolean,
    val supportsScreenOrientationLock: Boolean,
    val supportsRemoteMicForwarding: Boolean,
    val supportsCustomKeySoundSynthesis: Boolean,
    val supportsModuleBay: Boolean,
    val supportsGamepadStickRadar: Boolean = true
) {
    companion object {
        val AndroidDefault: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities(
            supportsSecondaryDisplay = true,
            supportsAndroidForegroundKeepAlive = true,
            supportsSystemImeBar = true,
            supportsVoiceInput = true,
            supportsRemoteSshSync = true,
            supportsBookReader = true,
            supportsOledScreensaver = true,
            supportsHardwareKeyboardAutoHide = false,
            supportsHandModeToggle = true,
            supportsLayoutUnlock = true,
            supportsClassicKeyboardMode = true,
            supportsScreenOrientationLock = true,
            supportsRemoteMicForwarding = true,
            supportsCustomKeySoundSynthesis = true,
            supportsModuleBay = true,
            supportsGamepadStickRadar = true
        )

        /**
         * Phase 3 iOS capability profile. Phase 4 flips module bay, OLED screensaver, and book
         * reader to `true` as shared modules land.
         */
        val IosDefault: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities(
            supportsSecondaryDisplay = false,
            supportsAndroidForegroundKeepAlive = false,
            supportsSystemImeBar = false,
            supportsVoiceInput = false,
            supportsRemoteSshSync = false,
            supportsBookReader = false,
            supportsOledScreensaver = false,
            supportsHardwareKeyboardAutoHide = true,
            supportsHandModeToggle = true,
            supportsLayoutUnlock = true,
            supportsClassicKeyboardMode = true,
            supportsScreenOrientationLock = false,
            supportsRemoteMicForwarding = false,
            supportsCustomKeySoundSynthesis = false,
            supportsModuleBay = false,
            supportsGamepadStickRadar = false
        )
    }
}

val LocalPlatformCapabilities = staticCompositionLocalOf { DuoShellPlatformCapabilities.AndroidDefault }
