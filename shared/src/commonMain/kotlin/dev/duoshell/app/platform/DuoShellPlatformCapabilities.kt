/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.platform

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.duoshell.app.settings.DeckBayModule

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
    val supportsGamepadStickRadar: Boolean = true,
    val supportedBayModules: Set<DeckBayModule> = DeckBayModule.entries.toSet()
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
            supportsGamepadStickRadar = true,
            supportedBayModules = DeckBayModule.entries.toSet()
        )

        /**
         * Phase 4B iOS capability profile enabling shared module bay (whiteboard, trackpad,
         * quick shelf, theaters) and OLED screensaver. Later phases add telemetry, live board,
         * and book reader.
         */
        val IosDefault: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities(
            supportsSecondaryDisplay = false,
            supportsAndroidForegroundKeepAlive = false,
            supportsSystemImeBar = false,
            supportsVoiceInput = false,
            supportsRemoteSshSync = false,
            supportsBookReader = false,
            supportsOledScreensaver = true,
            supportsHardwareKeyboardAutoHide = true,
            supportsHandModeToggle = true,
            supportsLayoutUnlock = true,
            supportsClassicKeyboardMode = true,
            supportsScreenOrientationLock = false,
            supportsRemoteMicForwarding = false,
            supportsCustomKeySoundSynthesis = false,
            supportsModuleBay = true,
            supportsGamepadStickRadar = false,
            supportedBayModules = setOf(
                DeckBayModule.WHITEBOARD,
                DeckBayModule.TRACKPAD,
                DeckBayModule.QUICK_SHELF,
                DeckBayModule.THEATER,
                DeckBayModule.NONE
            )
        )
    }
}

val LocalPlatformCapabilities = staticCompositionLocalOf { DuoShellPlatformCapabilities.AndroidDefault }
