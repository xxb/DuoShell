/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoshell.app.ime.RemotePasswordPromptTracker
import dev.duoshell.terminal.TerminalEmulator

/**
 * Coordinates SSH/sudo/passphrase prompt incognito protection for DuoShell's Integrated DuoIME
 * host:
 *
 * - **Entering prompt (`false -> true`)**: strictly runs `reset()` first (discarding any uncommitted
 *   Chinese pre-edit so `setLanguage(ENGLISH)` never flushes pinyin characters into a password
 *   prompt), then switches logical language to `ENGLISH`, and finally syncs `EditorContext` with
 *   `incognito = true` (`restarting = true`).
 * - **Staying on prompt**: leaves user language changes untouched per `xxb/DuoIME#80` input-first
 *   policy; manual switching back to Chinese keeps `incognito = true` (Rime switches into
 *   `*_incognito`, pausing user-dict learning and clipboard recording without locking voice input).
 * - **Exiting prompt (`true -> false`)**: triggered by Enter (`\r`), NL (`\n`), `^C`, `^D`,
 *   prompt line changes, or active session switches; syncs `EditorContext(..., incognito = false)`
 *   with `restarting = true` while keeping `ENGLISH` instead of forcing Chinese back.
 * - **Known low-probability edge**: if the user started typing uncommitted Chinese pinyin right
 *   before a remote password prompt rendered, `reset()` discards that uncommitted pre-edit.
 */
internal class IntegratedPasswordPromptCoordinator(
    private val tracker: RemotePasswordPromptTracker = RemotePasswordPromptTracker(),
    private val onResetController: () -> Unit,
    private val onSwitchToEnglish: () -> Unit,
    private val onSyncPasswordContext: (passwordTainted: Boolean) -> Unit
) {
    private val lock = Any()

    val isPasswordTainted: Boolean
        get() = synchronized(lock) { tracker.isTainted }

    fun onEmulatorRendered(emulator: TerminalEmulator?, forceHiddenPrompt: Boolean = false) {
        val action = synchronized(lock) {
            val wasTainted = tracker.isTainted
            val nowTainted = tracker.evaluate(emulator, forceHiddenPrompt = forceHiddenPrompt)
            when {
                !wasTainted && nowTainted -> Transition.ENTER
                wasTainted && !nowTainted -> Transition.EXIT
                else -> Transition.NONE
            }
        }
        applyTransition(action)
    }

    fun onSessionChanged(emulator: TerminalEmulator?, forceHiddenPrompt: Boolean = false) {
        val action = synchronized(lock) {
            val wasTainted = tracker.isTainted
            val cleared = tracker.onSessionChanged(emulator)
            val nowTainted = tracker.evaluate(emulator, forceHiddenPrompt = forceHiddenPrompt)
            when {
                nowTainted && (!wasTainted || cleared) -> Transition.ENTER
                !nowTainted && (wasTainted || cleared) -> Transition.EXIT
                else -> Transition.NONE
            }
        }
        applyTransition(action)
    }

    fun onTerminalInputBytes(bytes: ByteArray) {
        val cleared = synchronized(lock) { tracker.onInputBytes(bytes) }
        if (cleared) {
            onSyncPasswordContext(false)
        }
    }

    fun clear() {
        val cleared = synchronized(lock) { tracker.clear() }
        if (cleared) {
            onSyncPasswordContext(false)
        }
    }

    private fun applyTransition(transition: Transition) {
        when (transition) {
            Transition.ENTER -> {
                onResetController()
                onSwitchToEnglish()
                onSyncPasswordContext(true)
            }
            Transition.EXIT -> onSyncPasswordContext(false)
            Transition.NONE -> Unit
        }
    }

    private enum class Transition {
        NONE,
        ENTER,
        EXIT
    }
}
