/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.model.FieldKind
import dev.duoime.core.model.SinkCapabilities
import dev.duoime.core.model.SymbolTabId
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoShellTerminalInputSinkTest {
    @Test
    fun commitTextAndDeleteBackwardEmitTerminalBytes() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) }
        )

        assertEquals(SinkCapabilities.TERMINAL, sink.capabilities)
        sink.commitText("你好 ls")
        assertArrayEquals("你好 ls".toByteArray(Charsets.UTF_8), emitted.last())

        sink.deleteBackward(2)
        val expectedDel = emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
        assertArrayEquals(expectedDel + expectedDel, emitted.last())
    }

    @Test
    fun plainCtrlLettersAndPunctuationEmitC0BytesAndNotifyCtrlLatch() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        var ctrlDispatchedCount = 0
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) },
            onCtrlKeyDispatched = { ctrlDispatchedCount++ }
        )

        // Ctrl+C -> 0x03
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_A + 2, TerminalKeyCodeMap.META_CTRL_ON)
        assertArrayEquals(byteArrayOf(0x03), emitted.last())
        assertEquals(1, ctrlDispatchedCount)

        // Ctrl+B -> 0x02
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_A + 1, TerminalKeyCodeMap.META_CTRL_ON)
        assertArrayEquals(byteArrayOf(0x02), emitted.last())
        assertEquals(2, ctrlDispatchedCount)

        // Ctrl+[ -> 0x1B, Ctrl+Space -> 0x00
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_LEFT_BRACKET, TerminalKeyCodeMap.META_CTRL_ON)
        assertArrayEquals(byteArrayOf(0x1B), emitted.last())
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_SPACE, TerminalKeyCodeMap.META_CTRL_ON)
        assertArrayEquals(byteArrayOf(0x00), emitted.last())
        assertEquals(4, ctrlDispatchedCount)

        // Plain arrow key does NOT trigger ctrl latch consumption
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_DPAD_UP, 0)
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.UP), emitted.last())
        assertEquals(4, ctrlDispatchedCount)
    }

    @Test
    fun ctrlShiftUsesCsiUAndAltPrefixesEscape() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) }
        )

        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_A + 2,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertArrayEquals(
            emulator.encodeCsiUCodePoint('c'.code, shift = true, alt = false, ctrl = true),
            emitted.last()
        )

        // Shifted C0 control symbols emit standard C0 control bytes (with ESC prefix when Alt is held)
        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_0 + 6,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertArrayEquals(byteArrayOf(0x1E), emitted.last())

        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_MINUS,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertArrayEquals(byteArrayOf(0x1F), emitted.last())

        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_0 + 2,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertArrayEquals(byteArrayOf(0x00), emitted.last())

        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_SLASH,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertArrayEquals(byteArrayOf(0x1F), emitted.last())

        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_MINUS,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON or TerminalKeyCodeMap.META_ALT_ON
        )
        assertArrayEquals(byteArrayOf(0x1B, 0x1F), emitted.last())

        sink.sendKey(TerminalKeyCodeMap.KEYCODE_A, TerminalKeyCodeMap.META_ALT_ON)
        assertArrayEquals(
            emulator.encodeCsiUCodePoint('a'.code, shift = false, alt = true, ctrl = false),
            emitted.last()
        )
    }

    @Test
    fun terminalEditorContextDeclaresAccessoryBarAndNlCommandEmitsLf() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) }
        )

        val off = DuoShellTerminalExtensionSpec.buildEditorContext(
            DuoShellTerminalExtensionSpec.SoftCtrlVisualState.OFF
        )
        assertEquals(FieldKind.TERMINAL, off.fieldKind)
        val ext = off.extension!!
        assertEquals(SymbolTabId.CLI, ext.defaultSymbolTab)
        assertEquals(true, ext.gamepadPassthrough)
        assertEquals(listOf("left", "up", "down", "right"), ext.toolbarButtons.map { it.id })
        assertTrue(ext.toolbarButtons.all { it.repeatable })
        assertEquals(13, ext.accessoryButtons.size)
        assertFalse(ext.accessoryButtons.any { it.id == DuoShellTerminalExtensionSpec.BUTTON_NL_ID })
        assertFalse(ext.accessoryButtons.any { it.id in setOf("left", "up", "down", "right") })
        val ctrl = ext.accessoryButtons.first { it.id == "ctrl" }
        assertEquals(ExtensionActionType.MODIFIER, ctrl.actionType)
        assertEquals("ctrl", ctrl.value)
        assertEquals("CTRL", ctrl.label)
        assertTrue(ext.accessoryButtons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_PGUP_ID }.repeatable)
        assertTrue(ext.accessoryButtons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_PGDN_ID }.repeatable)
        assertFalse(ext.accessoryButtons.any { it.id == DuoShellTerminalExtensionSpec.BUTTON_SHIFT_TAB_ID })
        val tab = ext.accessoryButtons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_TAB_ID }
        assertEquals(ExtensionActionType.SEND_KEY, tab.actionType)
        assertEquals(TerminalKeyCodeMap.KEYCODE_TAB.toString(), tab.value)
        assertEquals(ExtensionActionType.SEND_KEY, tab.longPressActionType)
        assertEquals(DuoShellTerminalExtensionSpec.SEND_KEY_SHIFT_TAB, tab.longPressValue)
        assertEquals("⇧", tab.longPressLabel)
        assertEquals("Tab", tab.label)
        assertFalse(ext.accessoryButtons.any { it.id in setOf("slash", "dash", "pipe", "tilde", "colon") })
        val quickButtons = ext.accessoryButtons.filter {
            it.id.startsWith(DuoShellTerminalExtensionSpec.BUTTON_QUICK_INPUT_PREFIX)
        }
        assertEquals(listOf("/usage", "/compact", "/clear", "git status"), quickButtons.map { it.value })
        assertTrue(quickButtons.all { it.actionType == ExtensionActionType.SEND_TEXT && it.longPressSubmit })
        val tmuxPrefix = ext.accessoryButtons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_TMUX_PREFIX_ID }
        assertEquals(ExtensionActionType.SEND_KEY, tmuxPrefix.actionType)
        assertEquals(DuoShellTerminalExtensionSpec.SEND_KEY_TMUX_PREFIX, tmuxPrefix.value)
        assertEquals("^B", tmuxPrefix.label)
        assertFalse(ext.accessoryButtons.any { it.label == "^C" })

        val longCmd = "git status --short --branch"
        val customCtx = DuoShellTerminalExtensionSpec.buildEditorContext(
            quickInputs = listOf("  /usage\n", longCmd, "/usage", "   ")
        )
        val customQuick = customCtx.extension!!.accessoryButtons.filter {
            it.id.startsWith(DuoShellTerminalExtensionSpec.BUTTON_QUICK_INPUT_PREFIX)
        }
        assertEquals(listOf("/usage", longCmd), customQuick.map { it.value })
        assertEquals(16, customQuick[1].label.codePointCount(0, customQuick[1].label.length))
        assertTrue(customQuick[1].label.endsWith("…"))

        val wireJson = dev.duoshell.app.ui.components.DuoImeExtensionProtocolPayload.buildJson(
            quickInputs = listOf("/usage", longCmd)
        )
        val parsedWire = dev.duoime.core.protocol.ExtensionConfigParser.parse(wireJson)
        requireNotNull(parsedWire)
        val wireTab = parsedWire.accessoryButtons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_TAB_ID }
        assertEquals(ExtensionActionType.SEND_KEY, wireTab.longPressActionType)
        assertEquals(DuoShellTerminalExtensionSpec.SEND_KEY_SHIFT_TAB, wireTab.longPressValue)
        assertEquals("⇧", wireTab.longPressLabel)
        assertFalse(parsedWire.accessoryButtons.any { it.id == DuoShellTerminalExtensionSpec.BUTTON_NL_ID })
        val wireUsage = parsedWire.accessoryButtons.first { it.value == "/usage" }
        assertTrue(wireUsage.longPressSubmit)

        val held = DuoShellTerminalExtensionSpec.buildEditorContext(
            DuoShellTerminalExtensionSpec.SoftCtrlVisualState.HARDWARE_HELD
        )
        assertEquals("L1^", held.extension!!.accessoryButtons.first { it.id == "ctrl" }.label)
        assertTrue(ext.accessoryButtons.all { it.value.isNotEmpty() })

        assertTrue(
            sink.sendHostCommand(
                DuoShellTerminalExtensionSpec.BUTTON_NL_ID,
                DuoShellTerminalExtensionSpec.CMD_SOFT_NEWLINE
            )
        )
        assertArrayEquals(byteArrayOf(0x0A), emitted.last())

        assertTrue(
            sink.sendHostCommand(
                DuoShellTerminalExtensionSpec.BUTTON_SHIFT_TAB_ID,
                DuoShellTerminalExtensionSpec.CMD_SHIFT_TAB
            )
        )
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.TAB, shift = true), emitted.last())

        assertTrue(
            sink.sendHostCommand(
                DuoShellTerminalExtensionSpec.BUTTON_TMUX_PREFIX_ID,
                DuoShellTerminalExtensionSpec.CMD_TMUX_PREFIX
            )
        )
        assertArrayEquals(byteArrayOf(0x02), emitted.last())

        val defaultCtx = DuoShellTerminalExtensionSpec.buildEditorContext()
        assertFalse(defaultCtx.incognito)
        for (state in DuoShellTerminalExtensionSpec.SoftCtrlVisualState.entries) {
            assertTrue(
                DuoShellTerminalExtensionSpec.buildEditorContext(state, passwordTainted = true).incognito
            )
        }
    }

    @Test
    fun sinkUpdatesLineTrackerAndNotifiesEmittedBytesAcrossCommitDeleteKeysAndNewline() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val notified = mutableListOf<ByteArray>()
        val tracker = SinkLineTracker()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) },
            lineTracker = tracker,
            onBytesEmitted = { notified.add(it) }
        )

        sink.commitText("/")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emulator, "/"))
        assertEquals(1, notified.size)

        sink.deleteBackward(1)
        assertEquals(0, tracker.lineVisibleCharCount)
        assertTrue(tracker.isLastEmittedWhitespace)

        sink.commitText("@")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emulator, "@"))

        sink.sendKey(TerminalKeyCodeMap.KEYCODE_SPACE, 0)
        assertTrue(tracker.isLastEmittedWhitespace)

        sink.sendHostCommand(
            DuoShellTerminalExtensionSpec.BUTTON_NL_ID,
            DuoShellTerminalExtensionSpec.CMD_SOFT_NEWLINE
        )
        assertEquals(0, tracker.lineVisibleCharCount)
        assertEquals(emitted.size, notified.size)
    }

    @Test
    fun keyEncoderHonorsKittyAndModifyOtherKeysBeforeLegacyC0Fallback() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)

        // Legacy default: Ctrl+/ -> 0x1F
        assertArrayEquals(
            byteArrayOf(0x1F),
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_SLASH,
                TerminalKeyCodeMap.META_CTRL_ON
            )
        )

        // Kitty disambiguate (flag 1): Ctrl+/ -> CSI 47;5 u
        emulator.processText("\u001B[>1u")
        assertEquals(
            "\u001B[47;5u",
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_SLASH,
                TerminalKeyCodeMap.META_CTRL_ON
            )!!.decodeToString()
        )

        // Kitty flag 5 (disambiguate + alternate keys): Ctrl+^ -> CSI 54:94;6 u
        emulator.processText("\u001B[>5u")
        assertEquals(
            "\u001B[54:94;6u",
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_0 + 6,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )!!.decodeToString()
        )

        // Pop to disabled, enable modifyOtherKeys=2 -> CSI 27;5;47 ~
        emulator.processText("\u001B[<2u\u001B[>4;2m")
        assertEquals(
            "\u001B[27;5;47~",
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_SLASH,
                TerminalKeyCodeMap.META_CTRL_ON
            )!!.decodeToString()
        )
    }

    @Test
    fun sinkPreservesLineTrackerResetsForEncodedCtrlLineResetChords() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val tracker = SinkLineTracker()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) },
            lineTracker = tracker
        )

        // Under Kitty disambiguate, Ctrl+C emits CSI 99;5u but still resets the line tracker
        emulator.processText("\u001B[>1u")
        sink.commitText("foo")
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emulator, "/"))
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_C, TerminalKeyCodeMap.META_CTRL_ON)
        assertEquals("\u001B[99;5u", emitted.last().decodeToString())
        assertEquals(0, tracker.lineVisibleCharCount)
        assertTrue(tracker.isLastEmittedWhitespace)
        sink.commitText("/")
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emulator, "/"))

        // Ctrl+Shift+C does not trigger a shell line-reset
        sink.sendKey(
            TerminalKeyCodeMap.KEYCODE_C,
            TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
        )
        assertEquals("\u001B[99;6u", emitted.last().decodeToString())
        assertEquals(1, tracker.lineVisibleCharCount)

        // Plain Enter resets the line before checking modifyOtherKeys=2 chords
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_ENTER, 0)
        assertEquals(0, tracker.lineVisibleCharCount)

        // Under modifyOtherKeys=2, Ctrl+U / Ctrl+J / Ctrl+M / Ctrl+Enter also reset cleanly
        emulator.processText("\u001B[<u\u001B[>4;2m")
        for (resetCode in listOf(
            TerminalKeyCodeMap.KEYCODE_U,
            TerminalKeyCodeMap.KEYCODE_J,
            TerminalKeyCodeMap.KEYCODE_M,
            TerminalKeyCodeMap.KEYCODE_ENTER
        )) {
            sink.commitText("bar")
            assertEquals(3, tracker.lineVisibleCharCount)
            sink.sendKey(resetCode, TerminalKeyCodeMap.META_CTRL_ON)
            assertEquals(0, tracker.lineVisibleCharCount)
            assertTrue(tracker.isLastEmittedWhitespace)
        }

        // Shift+Space under modifyOtherKeys=2 and Alt+Tab under modifyOtherKeys=1
        assertEquals(
            "\u001B[27;2;32~",
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_SPACE,
                TerminalKeyCodeMap.META_SHIFT_ON
            )!!.decodeToString()
        )
        emulator.processText("\u001B[>4;1m")
        assertEquals(
            "\u001B[27;3;9~",
            TerminalSinkKeyEncoder.encodeKey(
                emulator,
                TerminalKeyCodeMap.KEYCODE_TAB,
                TerminalKeyCodeMap.META_ALT_ON
            )!!.decodeToString()
        )
    }

    @Test
    fun sinkTracksPrintableSendKeyViaRecordTextAndKeepsEscapeSequencesOpaque() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val tracker = SinkLineTracker()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted.add(it) },
            lineTracker = tracker
        )

        // Unmodified printable ASCII keys increment visibleCharCount via recordText
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_A, 0)
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_A + 1, TerminalKeyCodeMap.META_SHIFT_ON)
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_0 + 7, 0)
        assertEquals("aB7", emitted.joinToString("") { it.decodeToString() })
        assertEquals(3, tracker.lineVisibleCharCount)
        assertFalse(tracker.isLastEmittedWhitespace)

        // Single Backspace drops count from 3 to 2 (not 0), so mid-line '/' must NOT latch
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_DEL, 0)
        assertEquals(2, tracker.lineVisibleCharCount)
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_SLASH, 0)
        assertFalse(tracker.shouldStartAsciiLatchAfterCommit(emulator, "/"))

        // Trailing space preserves whitespace state so '@' triggers ASCII latch
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_SPACE, 0)
        assertTrue(tracker.isLastEmittedWhitespace)
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_AT, 0)
        assertTrue(tracker.shouldStartAsciiLatchAfterCommit(emulator, "@"))

        // Under modifyOtherKeys=2, Shift+Space emits an escape sequence (opaque, not literal whitespace)
        emulator.processText("\u001B[>4;2m")
        sink.sendKey(TerminalKeyCodeMap.KEYCODE_SPACE, TerminalKeyCodeMap.META_SHIFT_ON)
        assertEquals("\u001B[27;2;32~", emitted.last().decodeToString())
        assertFalse(tracker.isLastEmittedWhitespace)
    }
}
