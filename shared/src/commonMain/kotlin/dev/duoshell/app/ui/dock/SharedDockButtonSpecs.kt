/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.dock

import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens

fun hideKeyboardDockButtonSpec(
    tokens: DeckSurfaceTokens,
    strings: AppStrings,
    onHideKeyboard: () -> Unit
): QuickToolButtonSpec = QuickToolButtonSpec(
    label = "⌄",
    accent = tokens.textUtility,
    active = false,
    weight = 0.76f,
    onClick = onHideKeyboard,
    contentDescription = strings.deck.hideKeyboardAction
)

fun buildStreamlinedDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: SharedDockToolState,
    callbacks: SharedDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val caps = env.capabilities
    addAll(streamlinedLeadingToolSpecs(isCompactWidth, dockState, callbacks, env))
    for (action in dockState.pinnedDockTools) {
        if (!isDockToolActionSupported(action, dockState.hideHandModeControls, caps)) continue
        add(buildPinnedDockButtonSpec(action, isCompactWidth, dockState, callbacks, env))
    }
    callbacks.onHideKeyboard?.let { onHide ->
        add(hideKeyboardDockButtonSpec(env.tokens, env.strings, onHide))
    }
    if (!caps.supportsBookReader && !caps.supportsVoiceInput &&
        DockToolAction.SETTINGS !in dockState.pinnedDockTools
    ) {
        add(buildPinnedDockButtonSpec(DockToolAction.SETTINGS, isCompactWidth, dockState, callbacks, env))
    }
    add(
        QuickToolButtonSpec(
            label = "≡",
            accent = env.tokens.primaryAccent,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onOpenQuickMenu
        )
    )
}

private fun streamlinedLeadingToolSpecs(
    isCompactWidth: Boolean,
    dockState: SharedDockToolState,
    callbacks: SharedDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    val caps = env.capabilities
    if (caps.supportsBookReader) {
        add(
            QuickToolButtonSpec(
                label = "📖",
                accent = tokens.textUtility,
                active = false,
                weight = 0.86f,
                onClick = callbacks.onOpenBookReader
            )
        )
    }
    if (caps.supportsVoiceInput) {
        add(
            QuickToolButtonSpec(
                label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
                accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
                active = dockState.voiceListening,
                weight = if (isCompactWidth) 0.90f else 0.96f,
                onClick = callbacks.onToggleVoice
            )
        )
    }
    if (caps.supportsLayoutUnlock &&
        dockState.layoutUnlocked &&
        DockToolAction.LAYOUT_LOCK !in dockState.pinnedDockTools
    ) {
        add(
            QuickToolButtonSpec(
                label = "🔓",
                accent = tokens.selectedText,
                active = true,
                weight = 0.78f,
                onClick = callbacks.onToggleLayoutLock
            )
        )
    }
}

private fun isDockToolActionSupported(
    action: DockToolAction,
    hideHandModeControls: Boolean,
    caps: DuoShellPlatformCapabilities
): Boolean = when (action) {
    DockToolAction.HAND_MODE -> !hideHandModeControls && caps.supportsHandModeToggle
    DockToolAction.LAYOUT_LOCK -> caps.supportsLayoutUnlock
    DockToolAction.SCREENSAVER -> caps.supportsOledScreensaver
    DockToolAction.SSH_SYNC -> caps.supportsRemoteSshSync
    DockToolAction.SETTINGS -> true
}

private fun buildPinnedDockButtonSpec(
    action: DockToolAction,
    isCompactWidth: Boolean,
    dockState: SharedDockToolState,
    callbacks: SharedDockToolCallbacks,
    env: DockButtonStyleEnv
): QuickToolButtonSpec {
    val tokens = env.tokens
    val strings = env.strings
    return when (action) {
        DockToolAction.HAND_MODE -> QuickToolButtonSpec(
            label = if (dockState.handMode == DeckHandMode.SPLIT) {
                strings.deck.dockOneHandedToggle
            } else {
                strings.dockMergedHandToggleLabel(dockState.handMode)
            },
            accent = tokens.textUtility,
            active = false,
            weight = if (isCompactWidth) 1.0f else 1.08f,
            onClick = callbacks.onCycleHandMode
        )
        DockToolAction.LAYOUT_LOCK -> QuickToolButtonSpec(
            label = if (dockState.layoutUnlocked) "🔓" else "🔒",
            accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
            active = dockState.layoutUnlocked,
            weight = 0.78f,
            onClick = callbacks.onToggleLayoutLock
        )
        DockToolAction.SCREENSAVER -> QuickToolButtonSpec(
            label = "🌙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onEnterScreensaver
        )
        DockToolAction.SSH_SYNC -> QuickToolButtonSpec(
            label = "⇅",
            accent = if (env.sshSyncConnected) tokens.infoAccent else tokens.textMuted,
            active = false,
            weight = 0.78f,
            onClick = { if (env.sshSyncConnected) callbacks.onOpenSshSync() }
        )
        DockToolAction.SETTINGS -> QuickToolButtonSpec(
            label = "⚙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onOpenSettings
        )
    }
}

fun buildMergedDockButtonSpecs(
    handMode: DeckHandMode,
    isCompactWidth: Boolean,
    dockState: SharedDockToolState,
    callbacks: SharedDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    val caps = env.capabilities
    if (caps.supportsVoiceInput) {
        add(
            QuickToolButtonSpec(
                label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
                accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
                active = dockState.voiceListening,
                weight = 0.90f,
                onClick = callbacks.onToggleVoice
            )
        )
    }
    if (caps.supportsBookReader) {
        add(
            QuickToolButtonSpec(
                label = "📖",
                accent = tokens.textUtility,
                active = false,
                weight = 0.85f,
                onClick = callbacks.onOpenBookReader
            )
        )
    }
    if (!dockState.hideHandModeControls && caps.supportsHandModeToggle) {
        add(
            QuickToolButtonSpec(
                label = strings.dockMergedHandToggleLabel(handMode),
                accent = tokens.textUtility,
                active = false,
                weight = if (isCompactWidth) 1.25f else 1.15f,
                onClick = callbacks.onCycleHandMode
            )
        )
    }
    if (caps.supportsLayoutUnlock) {
        add(
            QuickToolButtonSpec(
                label = if (dockState.layoutUnlocked) "🔓" else "🔒",
                accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
                active = dockState.layoutUnlocked,
                weight = 0.80f,
                onClick = callbacks.onToggleLayoutLock
            )
        )
    }
    if (caps.supportsOledScreensaver) {
        add(
            QuickToolButtonSpec(
                label = "🌙",
                accent = tokens.textUtility,
                active = false,
                weight = 0.80f,
                onClick = callbacks.onEnterScreensaver
            )
        )
    }
    callbacks.onHideKeyboard?.let { onHide ->
        add(hideKeyboardDockButtonSpec(tokens, strings, onHide))
    }
    add(
        QuickToolButtonSpec(
            label = "⚙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.80f,
            onClick = callbacks.onOpenSettings
        )
    )
}

fun buildRightDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: SharedDockToolState,
    callbacks: SharedDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    val caps = env.capabilities
    if (caps.supportsVoiceInput) {
        add(
            QuickToolButtonSpec(
                label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
                accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
                active = dockState.voiceListening,
                weight = if (isCompactWidth) 0.90f else 0.96f,
                onClick = callbacks.onToggleVoice
            )
        )
    }
    if (caps.supportsBookReader) {
        add(
            QuickToolButtonSpec(
                label = "📖",
                accent = tokens.textUtility,
                active = false,
                weight = 0.86f,
                onClick = callbacks.onOpenBookReader
            )
        )
    }
    if (caps.supportsHandModeToggle) {
        add(
            QuickToolButtonSpec(
                label = strings.deck.dockOneHandedToggle,
                accent = tokens.textUtility,
                active = false,
                weight = 0.94f,
                onClick = callbacks.onCycleHandMode
            )
        )
    }
    if (caps.supportsLayoutUnlock) {
        add(
            QuickToolButtonSpec(
                label = if (dockState.layoutUnlocked) "🔓" else "🔒",
                accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
                active = dockState.layoutUnlocked,
                weight = 0.74f,
                onClick = callbacks.onToggleLayoutLock
            )
        )
    }
    if (caps.supportsOledScreensaver) {
        add(
            QuickToolButtonSpec(
                label = "🌙",
                accent = tokens.textUtility,
                active = false,
                weight = 0.74f,
                onClick = callbacks.onEnterScreensaver
            )
        )
    }
    callbacks.onHideKeyboard?.let { onHide ->
        add(hideKeyboardDockButtonSpec(tokens, strings, onHide))
    }
    add(
        QuickToolButtonSpec(
            label = "⚙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.74f,
            onClick = callbacks.onOpenSettings
        )
    )
}
