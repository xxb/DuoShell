/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime

import dev.duoshell.terminal.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputTrackersTest {
    @Test
    fun `RemotePasswordPromptTracker detects SSH and sudo prompts, sticks across renders, and clears on exit`() {
        val tracker = RemotePasswordPromptTracker()
        val emu1 = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emu2 = TerminalEmulator(initialCols = 80, initialRows = 24)

        assertFalse(tracker.evaluate(emu1))
        assertFalse(tracker.isTainted)

        emu1.processText("xxb@host:~$ ")
        assertFalse(tracker.evaluate(emu1))

        emu1.processText("\r\n[sudo] password for xxb: ")
        assertTrue(tracker.evaluate(emu1))
        assertTrue(tracker.isTainted)

        // Sticky across same render version and prefixed prompt redraws (e.g. warning banner)
        assertTrue(tracker.evaluate(emu1))
        emu1.processText("*")
        assertTrue(tracker.evaluate(emu1))

        // Enter / CR / Ctrl+C / Ctrl+D clear taint cleanly
        assertTrue(tracker.onInputBytes(byteArrayOf('\r'.code.toByte())))
        assertFalse(tracker.isTainted)
        assertFalse(tracker.onInputBytes(byteArrayOf('\r'.code.toByte())))

        emu1.processText("\r\nuser@prod's password: ")
        assertTrue(tracker.evaluate(emu1))
        assertTrue(tracker.onInputBytes(byteArrayOf(0x03)))
        assertFalse(tracker.isTainted)

        emu1.processText("\r\nEnter passphrase for key '/home/xxb/.ssh/id_ed25519': ")
        assertTrue(tracker.evaluate(emu1))
        assertTrue(tracker.onInputBytes(byteArrayOf(0x04)))
        assertFalse(tracker.isTainted)

        // Session change clears prior session taint
        emu1.processText("\r\nPassword: ")
        assertTrue(tracker.evaluate(emu1))
        assertTrue(tracker.onSessionChanged(emu2))
        assertFalse(tracker.isTainted)

        // Switching back to non-prompt line clears taint; forceHiddenPrompt tracks and clears taint state
        emu1.processText("\r\nResponse: ")
        assertFalse(tracker.evaluate(emu1))
        assertTrue(tracker.evaluate(emu1, forceHiddenPrompt = true))
        assertTrue(tracker.isTainted)
        assertFalse(tracker.evaluate(emu1, forceHiddenPrompt = false))
        assertFalse(tracker.isTainted)

        // Forced taint clears on session change and handles null emulator cleanly
        assertTrue(tracker.evaluate(emu1, forceHiddenPrompt = true))
        assertTrue(tracker.isTainted)
        assertTrue(tracker.onSessionChanged(emu2))
        assertFalse(tracker.isTainted)

        assertTrue(tracker.evaluate(null, forceHiddenPrompt = true))
        assertTrue(tracker.isTainted)
        assertFalse(tracker.evaluate(null, forceHiddenPrompt = false))
        assertFalse(tracker.isTainted)
    }

    @Test
    fun `SinkLineTracker tracks line start, post-whitespace, backspace, reset bytes, and session scope`() {
        val tracker = SinkLineTracker()
        val emu1 = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emu2 = TerminalEmulator(initialCols = 80, initialRows = 24)

        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(null, "/"))

        // '/' at line start triggers latch; mid-line '/' does not
        tracker.recordText(emu1, "/")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu1, "/"))
        tracker.recordText(emu1, "compact")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emu1, "/"))

        // Reset line with Enter (\r), mid-line '/' rejected, Backspace back to col 0 re-enables '/'
        tracker.recordRawBytes(emu1, byteArrayOf('\r'.code.toByte()))
        assertEquals(0, tracker.lineVisibleCharCount)
        assertTrue(tracker.isLastEmittedWhitespace)

        tracker.recordText(emu1, "hi")
        tracker.recordText(emu1, "/")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emu1, "/"))

        tracker.recordBackspace(emu1, 3)
        assertEquals(0, tracker.lineVisibleCharCount)
        tracker.recordText(emu1, "/")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu1, "/"))

        // '@' triggers at line start OR immediately after whitespace, never mid-word
        tracker.recordRawBytes(emu1, byteArrayOf('\n'.code.toByte()))
        tracker.recordText(emu1, "@")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu1, "@"))

        tracker.recordRawBytes(emu1, byteArrayOf(0x15)) // Ctrl+U
        tracker.recordText(emu1, "你好")
        tracker.recordText(emu1, "@")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emu1, "@"))

        tracker.recordText(emu1, " ")
        assertTrue(tracker.isLastEmittedWhitespace)
        tracker.recordText(emu1, "@")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu1, "@"))

        // Opaque control bytes (e.g. Tab / Escape) mark non-start non-whitespace
        tracker.recordRawBytes(emu1, byteArrayOf(0x09))
        tracker.recordText(emu1, "@")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emu1, "@"))

        // Session change resets line state
        tracker.recordText(emu2, "/")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu2, "/"))

        // QuickShelf multi-character text preserves char count across Backspace and trailing whitespace
        tracker.resetToStart(emu2)
        tracker.recordText(emu2, "git status")
        assertEquals(10, tracker.lineVisibleCharCount)
        assertFalse(tracker.isLastEmittedWhitespace)
        tracker.recordBackspace(emu2, 1)
        assertEquals(9, tracker.lineVisibleCharCount)
        tracker.recordText(emu2, "/")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emu2, "/"))

        tracker.resetToStart(emu2)
        tracker.recordText(emu2, "git ")
        assertEquals(4, tracker.lineVisibleCharCount)
        assertTrue(tracker.isLastEmittedWhitespace)
        tracker.recordText(emu2, "@")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emu2, "@"))

        tracker.recordText(emu2, "ls\r")
        assertEquals(0, tracker.lineVisibleCharCount)
        assertTrue(tracker.isLastEmittedWhitespace)
    }
}
