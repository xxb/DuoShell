/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.duoshell.app.ssh.ShellSession
import kotlinx.coroutines.delay

internal const val SESSION_CLOSE_ARM_TIMEOUT_MS = 6000L

/**
 * Manages modal dialog visibility flags and long-press session-tab close-arming state.
 */
@Stable
class DuoShellDialogState {
    var showHostDialog by mutableStateOf(false)
        internal set

    var showSettingsDialog by mutableStateOf(false)
        internal set

    var showExpandedWhiteboard by mutableStateOf(false)
        internal set

    var showExpandedHerdrBoard by mutableStateOf(false)
        internal set

    var showQuickMenu by mutableStateOf(false)
        internal set

    var showActiveSshSync by mutableStateOf(false)
        internal set

    var closeArmedSessionId by mutableStateOf<String?>(null)
        internal set

    val hasOpenModal: Boolean
        get() = showHostDialog ||
            showSettingsDialog ||
            showExpandedWhiteboard ||
            showExpandedHerdrBoard ||
            showQuickMenu ||
            showActiveSshSync

    val usesSystemIme: Boolean
        get() = showHostDialog || showActiveSshSync

    fun openHostDialog() {
        showHostDialog = true
    }

    fun dismissHostDialog() {
        showHostDialog = false
    }

    fun openSettingsDialog() {
        showSettingsDialog = true
    }

    fun dismissSettingsDialog() {
        showSettingsDialog = false
    }

    fun openExpandedWhiteboard() {
        showExpandedWhiteboard = true
    }

    fun dismissExpandedWhiteboard() {
        showExpandedWhiteboard = false
    }

    fun openExpandedHerdrBoard() {
        showExpandedHerdrBoard = true
    }

    fun dismissExpandedHerdrBoard() {
        showExpandedHerdrBoard = false
    }

    fun openQuickMenu() {
        showQuickMenu = true
    }

    fun dismissQuickMenu() {
        showQuickMenu = false
    }

    fun openActiveSshSync() {
        showActiveSshSync = true
    }

    fun dismissActiveSshSync() {
        showActiveSshSync = false
    }

    fun dismissAllDialogs() {
        showHostDialog = false
        showSettingsDialog = false
        showExpandedWhiteboard = false
        showExpandedHerdrBoard = false
        showQuickMenu = false
        showActiveSshSync = false
    }

    fun resolveCloseArmedSession(targetSessionId: String, isSandbox: Boolean, isLongPress: Boolean) {
        closeArmedSessionId = resolveNextCloseArmedSessionId(
            currentArmedId = closeArmedSessionId,
            targetSessionId = targetSessionId,
            isSandbox = isSandbox,
            isLongPress = isLongPress
        )
    }

    fun clearCloseArmedSession() {
        closeArmedSessionId = null
    }

    fun pruneCloseArmedSession(nonSandboxSessionIds: Set<String>) {
        val armedId = closeArmedSessionId
        if (armedId != null && armedId !in nonSandboxSessionIds) {
            closeArmedSessionId = null
        }
    }

    fun pruneCloseArmedSession(sessions: List<ShellSession>) {
        val armedId = closeArmedSessionId
        if (armedId != null && sessions.none { !it.isSandbox && it.id == armedId }) {
            closeArmedSessionId = null
        }
    }
}

@Composable
fun rememberDuoShellDialogState(sessions: List<ShellSession>): DuoShellDialogState {
    val state = remember { DuoShellDialogState() }
    LaunchedEffect(sessions) {
        state.pruneCloseArmedSession(sessions)
    }
    LaunchedEffect(state.closeArmedSessionId) {
        if (state.closeArmedSessionId != null) {
            delay(SESSION_CLOSE_ARM_TIMEOUT_MS)
            state.clearCloseArmedSession()
        }
    }
    return state
}
