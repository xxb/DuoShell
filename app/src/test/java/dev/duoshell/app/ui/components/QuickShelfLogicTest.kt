/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickShelfLogicTest {

    @Test
    fun defaultCapsulesExposeExpectedCliActionsAndControlSequences() {
        val byLabel = QuickShelfLogic.DEFAULT_CAPSULES.associateBy { it.label }
        assertEquals(
            setOf("/compact", "/clear", "git status", "⇧Tab", "Esc×2", "^R 历史", "清屏"),
            byLabel.keys
        )
        assertEquals(
            QuickShelfCapsuleAction.TextCommand("/compact"),
            byLabel["/compact"]?.action
        )
        assertEquals(
            QuickShelfCapsuleAction.TextCommand("/clear"),
            byLabel["/clear"]?.action
        )
        assertEquals(
            QuickShelfCapsuleAction.TextCommand("git status"),
            byLabel["git status"]?.action
        )
        assertArrayEquals(
            "\u001B[Z".toByteArray(Charsets.US_ASCII),
            (byLabel["⇧Tab"]?.action as QuickShelfCapsuleAction.ControlBytes).bytes
        )
        assertArrayEquals(
            "\u001B\u001B".toByteArray(Charsets.US_ASCII),
            (byLabel["Esc×2"]?.action as QuickShelfCapsuleAction.ControlBytes).bytes
        )
        assertArrayEquals(
            "\u0012".toByteArray(Charsets.US_ASCII),
            (byLabel["^R 历史"]?.action as QuickShelfCapsuleAction.ControlBytes).bytes
        )
        assertEquals(
            QuickShelfCapsuleAction.ClearScreen,
            byLabel["清屏"]?.action
        )
    }

    @Test
    fun recordsShelfEntriesWithDeduplicationNewestFirstAndMaxFiveCap() {
        var entries = emptyList<QuickShelfEntry>()
        entries = QuickShelfLogic.recordShelfEntry(entries, "/tmp/a.png", QuickShelfEntryKind.PATH)
        entries = QuickShelfLogic.recordShelfEntry(entries, "git diff", QuickShelfEntryKind.CLIPBOARD)
        entries = QuickShelfLogic.recordShelfEntry(entries, "/tmp/b.png", QuickShelfEntryKind.PATH)
        entries = QuickShelfLogic.recordShelfEntry(entries, "kubectl get pods", QuickShelfEntryKind.CLIPBOARD)
        entries = QuickShelfLogic.recordShelfEntry(entries, "/tmp/c.png", QuickShelfEntryKind.PATH)
        assertEquals(5, entries.size)

        // Adding a 6th distinct item evicts the oldest (/tmp/a.png)
        entries = QuickShelfLogic.recordShelfEntry(entries, "docker ps", QuickShelfEntryKind.CLIPBOARD)
        assertEquals(5, entries.size)
        assertEquals("docker ps", entries.first().text)
        assertFalse(entries.any { it.text == "/tmp/a.png" })

        // Re-recording an existing entry moves it to front without duplicates
        entries = QuickShelfLogic.recordShelfEntry(entries, "git diff", QuickShelfEntryKind.CLIPBOARD)
        assertEquals(5, entries.size)
        assertEquals("git diff", entries.first().text)
        assertEquals(1, entries.count { it.text == "git diff" })
    }

    @Test
    fun passwordPromptGuardBlocksClipboardRecordingAndBlankOrNulPayloads() {
        assertFalse(QuickShelfLogic.shouldRecordClipboardText("super-secret", isPasswordPromptActive = true))
        assertFalse(QuickShelfLogic.shouldRecordClipboardText("   \n ", isPasswordPromptActive = false))
        assertFalse(QuickShelfLogic.shouldRecordClipboardText("bad\u0000text", isPasswordPromptActive = false))
        assertTrue(QuickShelfLogic.shouldRecordClipboardText("ls -la", isPasswordPromptActive = false))

        var clips = listOf("first")
        clips = QuickShelfLogic.recordClipboardText(
            existing = clips,
            text = "my-ssh-password",
            isPasswordPromptActive = true
        )
        assertEquals(listOf("first"), clips)

        var shelf = listOf(QuickShelfEntry("first", QuickShelfEntryKind.CLIPBOARD))
        shelf = QuickShelfLogic.recordShelfEntry(
            existing = shelf,
            text = "my-ssh-password",
            kind = QuickShelfEntryKind.CLIPBOARD,
            isPasswordPromptActive = true
        )
        assertEquals(1, shelf.size)
        assertEquals("first", shelf.first().text)
    }

    @Test
    fun formatsLongPathsKeepingFilenameVisible() {
        val longPath = "/home/developer/workspaces/project-alpha/assets/sketches/sketch_20261115_120000.png"
        val preview = QuickShelfLogic.formatEntryPreview(longPath, QuickShelfEntryKind.PATH, maxChars = 34)
        assertTrue(preview.startsWith("…/"))
        assertTrue(preview.endsWith("sketch_20261115_120000.png"))
        assertTrue(preview.length <= 34)
    }
}
