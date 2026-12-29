/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.platform.utf16CodePointCount
import dev.duoshell.terminal.TerminalEmulator

/**
 * Immutable snapshot of [SinkLineTracker] for rolling back speculative key-down emissions when an
 * upward/downward flick replaces a frame-0 emission.
 */
data class LineTrackerSnapshot(
    val visibleCharCount: Int,
    val lastEmittedWasWhitespace: Boolean
)

/**
 * Pure-Kotlin state machine tracking visible character counts and trailing whitespace on the
 * current terminal input line from locally emitted text/bytes, without waiting on remote SSH
 * echo. Shared by both Classic Deck (`DeckKeyActionDispatcher`) and Integrated DuoIME mode.
 */
class SinkLineTracker {
    private val lock = SharedLock()
    private var visibleCharCount: Int = 0
    private var lastEmittedWasWhitespace: Boolean = true
    private var emulator: TerminalEmulator? = null

    private var lastCommittedText: String? = null
    private var preLastCommitAtLineStart: Boolean = true
    private var preLastCommitAfterWhitespace: Boolean = true

    val lineVisibleCharCount: Int
        get() = sharedSynchronized(lock) { visibleCharCount }

    val isLastEmittedWhitespace: Boolean
        get() = sharedSynchronized(lock) { lastEmittedWasWhitespace }

    fun snapshot(): LineTrackerSnapshot = sharedSynchronized(lock) {
        LineTrackerSnapshot(
            visibleCharCount = visibleCharCount,
            lastEmittedWasWhitespace = lastEmittedWasWhitespace
        )
    }

    fun restore(emulator: TerminalEmulator?, snapshot: LineTrackerSnapshot) {
        sharedSynchronized(lock) {
            visibleCharCount = snapshot.visibleCharCount
            lastEmittedWasWhitespace = snapshot.lastEmittedWasWhitespace
            this.emulator = emulator
            lastCommittedText = null
        }
    }

    fun ensureMatches(emulator: TerminalEmulator?) {
        sharedSynchronized(lock) {
            ensureMatchesLocked(emulator)
        }
    }

    fun resetToStart(emulator: TerminalEmulator?) {
        sharedSynchronized(lock) {
            resetToStartLocked(emulator)
        }
    }

    fun markOpaque(emulator: TerminalEmulator?) {
        sharedSynchronized(lock) {
            markOpaqueLocked(emulator)
        }
    }

    fun recordText(emulator: TerminalEmulator?, text: String) {
        if (text.isEmpty()) return
        sharedSynchronized(lock) {
            ensureMatchesLocked(emulator)
            if (emulator != null) {
                preLastCommitAtLineStart = visibleCharCount == 0
                preLastCommitAfterWhitespace = lastEmittedWasWhitespace
                lastCommittedText = text
            } else {
                lastCommittedText = null
            }
            val lastBreak = maxOf(text.lastIndexOf('\r'), text.lastIndexOf('\n'))
            if (lastBreak >= 0) {
                val tail = text.substring(lastBreak + 1)
                if (tail.isEmpty()) {
                    visibleCharCount = 0
                    lastEmittedWasWhitespace = true
                } else {
                    visibleCharCount = utf16CodePointCount(tail)
                    lastEmittedWasWhitespace = tail.last().isWhitespace()
                }
                return
            }
            visibleCharCount += utf16CodePointCount(text)
            lastEmittedWasWhitespace = text.last().isWhitespace()
        }
    }

    fun recordBackspace(emulator: TerminalEmulator?, count: Int = 1) {
        sharedSynchronized(lock) {
            ensureMatchesLocked(emulator)
            lastCommittedText = null
            visibleCharCount = (visibleCharCount - count.coerceAtLeast(0)).coerceAtLeast(0)
            lastEmittedWasWhitespace = visibleCharCount == 0
        }
    }

    fun recordRawBytes(emulator: TerminalEmulator?, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        sharedSynchronized(lock) {
            ensureMatchesLocked(emulator)
            if (bytes.any { isLineResetByte(it) }) {
                resetToStartLocked(emulator)
            } else {
                markOpaqueLocked(emulator)
            }
        }
    }

    fun shouldStartAsciiLatchAfterCommit(emulator: TerminalEmulator?, committedText: String): Boolean =
        sharedSynchronized(lock) {
            if (emulator == null) {
                ensureMatchesLocked(null)
                false
            } else {
                ensureMatchesLocked(emulator)
                lastCommittedText == committedText && when (committedText) {
                    "/" -> preLastCommitAtLineStart
                    "@" -> preLastCommitAtLineStart || preLastCommitAfterWhitespace
                    else -> false
                }
            }
        }

    private fun ensureMatchesLocked(emulator: TerminalEmulator?) {
        if (emulator == null || emulator !== this.emulator) {
            visibleCharCount = 0
            lastEmittedWasWhitespace = true
            this.emulator = emulator
            lastCommittedText = null
        }
    }

    private fun resetToStartLocked(emulator: TerminalEmulator?) {
        visibleCharCount = 0
        lastEmittedWasWhitespace = true
        this.emulator = emulator
        lastCommittedText = null
    }

    private fun markOpaqueLocked(emulator: TerminalEmulator?) {
        visibleCharCount = 1
        lastEmittedWasWhitespace = false
        this.emulator = emulator
        lastCommittedText = null
    }

    companion object {
        private const val CTRL_C_BYTE: Byte = 0x03
        private const val CTRL_U_BYTE: Byte = 0x15
        private const val CR_BYTE: Byte = '\r'.code.toByte()
        private const val LF_BYTE: Byte = '\n'.code.toByte()

        private fun isLineResetByte(b: Byte): Boolean =
            b == CR_BYTE || b == LF_BYTE || b == CTRL_C_BYTE || b == CTRL_U_BYTE
    }
}

/**
 * Pure-Kotlin detector and sticky debounce state machine for remote SSH/sudo/passphrase password
 * prompts, scoped strictly per [TerminalEmulator] instance and cleared on Enter/`^C`/`^D`,
 * session switches, or prompt line changes. Shared by Classic Deck and Integrated DuoIME mode.
 */
class RemotePasswordPromptTracker {
    private val lock = SharedLock()
    private var tainted: Boolean = false
    private var taintedByForceHidden: Boolean = false
    private var taintedEmulator: TerminalEmulator? = null
    private var taintedRenderVersion: Long = 0L
    private var taintedPrefix: String = ""

    val isTainted: Boolean
        get() = sharedSynchronized(lock) { tainted }

    fun clear(): Boolean = sharedSynchronized(lock) { clearLocked() }

    fun onSessionChanged(emulator: TerminalEmulator?): Boolean = sharedSynchronized(lock) {
        if (tainted && (emulator == null || emulator !== taintedEmulator)) {
            clearLocked()
        } else {
            false
        }
    }

    fun onInputBytes(bytes: ByteArray): Boolean = sharedSynchronized(lock) {
        if (tainted && bytes.any { isPromptExitByte(it) }) {
            clearLocked()
        } else {
            false
        }
    }

    fun evaluate(emulator: TerminalEmulator?, forceHiddenPrompt: Boolean = false): Boolean = sharedSynchronized(lock) {
        when {
            forceHiddenPrompt -> {
                tainted = true
                taintedByForceHidden = true
                taintedEmulator = emulator
                taintedRenderVersion = emulator?.renderVersion?.value ?: 0L
                taintedPrefix = ""
                true
            }
            emulator == null -> {
                clearLocked()
                false
            }
            emulator.renderVersion.value == 0L -> {
                if (tainted) clearLocked()
                false
            }
            else -> evaluateRenderedPromptLocked(emulator)
        }
    }

    private fun clearLocked(): Boolean {
        val wasTainted = tainted
        tainted = false
        taintedByForceHidden = false
        taintedEmulator = null
        taintedRenderVersion = 0L
        taintedPrefix = ""
        return wasTainted
    }

    private fun evaluateRenderedPromptLocked(emulator: TerminalEmulator): Boolean {
        if (tainted && taintedByForceHidden) {
            clearLocked()
        }
        val trimmedLine = emulator.textBeforeCursorOnCurrentLine(
            maxColumns = PASSWORD_PROMPT_SCAN_CHARS,
            includeWrappedLines = true
        ).trim()
        if (tainted && taintedEmulator === emulator) {
            if (isTaintedPromptStillActive(emulator, trimmedLine)) {
                return true
            }
            clearLocked()
        }
        val matched = trimmedLine.isNotEmpty() && PASSWORD_PROMPT_REGEX.matches(trimmedLine)
        if (matched) {
            tainted = true
            taintedByForceHidden = false
            taintedEmulator = emulator
            taintedRenderVersion = emulator.renderVersion.value
            taintedPrefix = trimmedLine
        }
        return matched
    }

    private fun isTaintedPromptStillActive(emu: TerminalEmulator, currentTrimmedLine: String): Boolean =
        emu.renderVersion.value == taintedRenderVersion ||
            (taintedPrefix.isNotEmpty() && currentTrimmedLine.startsWith(taintedPrefix)) ||
            (currentTrimmedLine.isNotEmpty() && PASSWORD_PROMPT_REGEX.matches(currentTrimmedLine))

    companion object {
        private const val PASSWORD_PROMPT_SCAN_CHARS = 256
        private const val CTRL_C_BYTE: Byte = 0x03
        private const val CTRL_D_BYTE: Byte = 0x04
        private const val CR_BYTE: Byte = '\r'.code.toByte()
        private const val LF_BYTE: Byte = '\n'.code.toByte()

        private fun isPromptExitByte(b: Byte): Boolean =
            b == CR_BYTE || b == LF_BYTE || b == CTRL_C_BYTE || b == CTRL_D_BYTE

        private const val PROMPT_PREFIX_WORDS =
            """\(current\)|enter|type|confirm|retype|verify|your|unix|ssh|sudo|login|new|current|old|root|user|api|access|auth|key"""
        private const val SECRET_PROMPT_NOUNS =
            """password|passphrase|passcode|pin(?:\s*code)?|verification\s+code|secret(?:\s*key)?|token|api[\s_-]*key|otp"""
        private val PASSWORD_PROMPT_REGEX = Regex(
            pattern = """^(?:\[sudo\]\s+password|\S+'s\s+password|(?:(?:$PROMPT_PREFIX_WORDS)[\s_-]+){0,6}(?:$SECRET_PROMPT_NOUNS))(?:\s+for\s+.+)?\s*:$""",
            option = RegexOption.IGNORE_CASE
        )
    }
}
