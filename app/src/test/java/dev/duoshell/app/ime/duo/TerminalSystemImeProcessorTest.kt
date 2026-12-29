/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.view.KeyEvent
import dev.duoime.core.protocol.ExtensionConfigParser
import dev.duoshell.app.ui.components.DuoImeExtensionProtocolPayload
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSystemImeProcessorTest {

    private fun createHarness(): Triple<TerminalEmulator, ByteArrayOutputStream, TerminalSystemImeProcessor> {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val out = ByteArrayOutputStream()
        val processor = TerminalSystemImeProcessor(
            emulatorProvider = { emulator },
            sendBytes = { out.write(it) }
        )
        return Triple(emulator, out, processor)
    }

    @Test
    fun vimSingleKeyCommandsStreamImmediatelyWithoutBuffering() {
        val (_, out, processor) = createHarness()

        processor.onCommitText("j")
        assertEquals("j", out.toByteArray().decodeToString())

        out.reset()
        processor.onCommitText("k")
        assertEquals("k", out.toByteArray().decodeToString())

        out.reset()
        processor.onCommitText("dd")
        assertEquals("dd", out.toByteArray().decodeToString())

        out.reset()
        processor.onSpecialKey(SpecialKey.ESCAPE)
        assertArrayEquals(byteArrayOf(0x1B), out.toByteArray())

        out.reset()
        processor.onCommitText(":wq")
        assertEquals(":wq", out.toByteArray().decodeToString())

        out.reset()
        processor.onCommitText("\r")
        assertArrayEquals(byteArrayOf('\r'.code.toByte()), out.toByteArray())

        out.reset()
        processor.onCommitText("\n")
        assertArrayEquals(byteArrayOf('\n'.code.toByte()), out.toByteArray())
    }

    @Test
    fun softNewlineEmitsLfAndAltSoftNewlineEmitsEscCr() {
        val (_, out, processor) = createHarness()

        processor.onSoftNewline()
        assertArrayEquals(byteArrayOf(0x0A), out.toByteArray())

        out.reset()
        processor.onCommitText("\n")
        assertArrayEquals(byteArrayOf(0x0A), out.toByteArray())

        out.reset()
        processor.tapAlt(nowMs = 500L)
        processor.onSoftNewline()
        assertArrayEquals(byteArrayOf(0x1B, '\r'.code.toByte()), out.toByteArray())
        assertFalse(processor.modifiers.isAltEffective)
    }

    @Test
    fun bashTabCompletionAndBackspaceStreamImmediatelyWithZeroPasteWrap() {
        val (emulator, out, processor) = createHarness()
        emulator.processText("\u001B[?2004h")

        processor.onCommitText("cd /etc/n")
        assertEquals("cd /etc/n", out.toByteArray().decodeToString())

        out.reset()
        processor.onSpecialKey(SpecialKey.TAB)
        assertArrayEquals(byteArrayOf('\t'.code.toByte()), out.toByteArray())

        out.reset()
        processor.onDeleteBackward(2)
        assertArrayEquals(byteArrayOf(0x7F, 0x7F), out.toByteArray())

        out.reset()
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_DEL, 0, 0))
        assertArrayEquals(byteArrayOf(0x7F), out.toByteArray())
    }

    @Test
    fun stickyCtrlAndAltEncodesVimAndShellChords() {
        val (_, out, processor) = createHarness()

        // Latched CTRL + c -> 0x03 then auto-clears
        processor.tapCtrl(nowMs = 100L)
        assertTrue(processor.modifiers.isCtrlEffective)
        processor.onCommitText("c")
        assertArrayEquals(byteArrayOf(0x03), out.toByteArray())
        assertFalse(processor.modifiers.isCtrlEffective)

        // Latched CTRL + r (Vim redo / bash reverse-search) -> 0x12
        out.reset()
        processor.tapCtrl(nowMs = 600L)
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_R, 'r'.code, 0))
        assertArrayEquals(byteArrayOf(0x12), out.toByteArray())
        assertFalse(processor.modifiers.isCtrlEffective)

        // Latched CTRL + [ (Vim ESC alias) -> 0x1B
        out.reset()
        processor.tapCtrl(nowMs = 1_200L)
        processor.onCommitText("[")
        assertArrayEquals(byteArrayOf(0x1B), out.toByteArray())

        // Latched ALT + b -> ESC + 'b' then auto-clears
        out.reset()
        processor.tapAlt(nowMs = 2_000L)
        assertTrue(processor.modifiers.isAltEffective)
        processor.onCommitText("b")
        assertArrayEquals(byteArrayOf(0x1B, 'b'.code.toByte()), out.toByteArray())
        assertFalse(processor.modifiers.isAltEffective)
    }

    @Test
    fun doubleTapLocksAndHardwareCtrlCombinesCleanly() {
        val (_, out, processor) = createHarness()

        // Double tap locks CTRL across multiple chords until tapped off
        processor.tapCtrl(nowMs = 1_000L)
        assertEquals(TerminalModifierLatch.LATCHED, processor.modifiers.ctrlLatch)
        processor.tapCtrl(nowMs = 1_150L)
        assertEquals(TerminalModifierLatch.LOCKED, processor.modifiers.ctrlLatch)

        processor.onCommitText("b")
        processor.onCommitText("d")
        assertArrayEquals(byteArrayOf(0x02, 0x04), out.toByteArray())
        assertEquals(TerminalModifierLatch.LOCKED, processor.modifiers.ctrlLatch)

        processor.tapCtrl(nowMs = 2_000L)
        assertEquals(TerminalModifierLatch.OFF, processor.modifiers.ctrlLatch)

        // Hardware L1 hold + key -> C0 control byte, releasing L1 clears only hardware hold
        out.reset()
        processor.setHardwareCtrlHeld(true)
        processor.lockAlt()
        processor.onCommitText("b")
        assertArrayEquals(byteArrayOf(0x1B, 0x02), out.toByteArray())
        processor.setHardwareCtrlHeld(false)
        assertFalse(processor.modifiers.isCtrlEffective)
        assertEquals(TerminalModifierLatch.LOCKED, processor.modifiers.altLatch)
    }

    @Test
    fun hardwareKeyboardChordsMultilinePasteUtf8AndIgnoredKeys() {
        val (emulator, out, processor) = createHarness()
        emulator.processText("\u001B[?2004h")

        // Hardware Ctrl+Shift+C -> CSI-u
        assertTrue(
            processor.onAndroidKeyDown(
                KeyEvent.KEYCODE_C,
                'C'.code,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )
        )
        assertEquals("\u001B[99;6u", out.toByteArray().decodeToString())

        // Hardware shifted Ctrl control symbols (Ctrl+^, Ctrl+_, Ctrl+@), Ctrl+B, and Shift+Tab
        out.reset()
        assertTrue(
            processor.onAndroidKeyDown(
                KeyEvent.KEYCODE_6,
                '^'.code,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )
        )
        assertArrayEquals(byteArrayOf(0x1E), out.toByteArray())

        out.reset()
        assertTrue(
            processor.onAndroidKeyDown(
                KeyEvent.KEYCODE_MINUS,
                '_'.code,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )
        )
        assertArrayEquals(byteArrayOf(0x1F), out.toByteArray())

        out.reset()
        assertTrue(
            processor.onAndroidKeyDown(
                KeyEvent.KEYCODE_2,
                '@'.code,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )
        )
        assertArrayEquals(byteArrayOf(0x00), out.toByteArray())

        out.reset()
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_B, 'b'.code, TerminalKeyCodeMap.META_CTRL_ON))
        assertArrayEquals(byteArrayOf(0x02), out.toByteArray())

        out.reset()
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_TAB, 0, TerminalKeyCodeMap.META_SHIFT_ON))
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.TAB, shift = true), out.toByteArray())

        // Numpad enter -> CR
        out.reset()
        assertTrue(processor.onAndroidKeyDown(160, 0, 0))
        assertArrayEquals(byteArrayOf('\r'.code.toByte()), out.toByteArray())

        // Ignored navigation / modifier keys return false without emitting bytes
        out.reset()
        assertFalse(processor.onAndroidKeyDown(KeyEvent.KEYCODE_BACK, 0, 0))
        assertFalse(processor.onAndroidKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
        assertFalse(processor.onAndroidKeyDown(KeyEvent.KEYCODE_VOLUME_UP, 0, 0))
        assertEquals(0, out.size())

        // Single-line CJK streams directly as UTF-8; multi-line paste uses bracketed paste
        processor.onCommitText("你好Vim")
        assertEquals("你好Vim", out.toByteArray().decodeToString())

        out.reset()
        processor.onCommitText("line1\nline2")
        assertEquals("\u001B[200~line1\nline2\u001B[201~", out.toByteArray().decodeToString())
    }

    @Test
    fun privateImeOptionsPayloadRoundTripsThroughExtensionConfigParser() {
        val parsed = ExtensionConfigParser.parseWithFallback(
            rawExtrasJson = null,
            privateImeOptions = DuoImeExtensionProtocolPayload.buildPrivateImeOptions()
        )
        assertNotNull(parsed)
        assertEquals(true, parsed?.preferInline)
        assertEquals(true, parsed?.gamepadPassthrough)
    }

    @Test
    fun systemImeProcessorEncodesCtrlSlashAndShiftedCaretUnderKittyAndModifyOtherKeys() {
        val out = ByteArrayOutputStream()
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val processor = TerminalSystemImeProcessor(
            emulatorProvider = { emulator },
            sendBytes = { out.write(it) }
        )

        // Kitty disambiguate + alternate keys: Ctrl+/ -> CSI 47;5 u, Ctrl+^ -> CSI 54:94;6 u
        emulator.processText("\u001B[>5u")
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_SLASH, '/'.code, TerminalKeyCodeMap.META_CTRL_ON))
        assertEquals("\u001B[47;5u", out.toByteArray().decodeToString())

        out.reset()
        assertTrue(
            processor.onAndroidKeyDown(
                KeyEvent.KEYCODE_6,
                '^'.code,
                TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON
            )
        )
        assertEquals("\u001B[54:94;6u", out.toByteArray().decodeToString())

        // modifyOtherKeys=2: Ctrl+/ -> CSI 27;5;47 ~
        emulator.processText("\u001B[<u\u001B[>4;2m")
        out.reset()
        assertTrue(processor.onAndroidKeyDown(KeyEvent.KEYCODE_SLASH, '/'.code, TerminalKeyCodeMap.META_CTRL_ON))
        assertEquals("\u001B[27;5;47~", out.toByteArray().decodeToString())

        // Direct shifted symbol commit with latched Ctrl under Kitty preserves '^' (94) and '/' (47)
        emulator.processText("\u001B[>4m\u001B[>1u")
        out.reset()
        processor.tapCtrl(nowMs = 1_000L)
        processor.onCommitText("^")
        assertEquals("\u001B[94;5u", out.toByteArray().decodeToString())

        out.reset()
        processor.tapCtrl(nowMs = 2_000L)
        processor.onCommitText("/")
        assertEquals("\u001B[47;5u", out.toByteArray().decodeToString())

        // Committed uppercase 'A' with latched Alt preserves uppercase across modifyOtherKeys=2 and Kitty
        emulator.processText("\u001B[<u\u001B[>4;2m")
        out.reset()
        processor.tapAlt(nowMs = 3_000L)
        processor.onCommitText("A")
        assertEquals("\u001B[27;3;65~", out.toByteArray().decodeToString())

        emulator.processText("\u001B[>4m\u001B[>1u")
        out.reset()
        processor.tapAlt(nowMs = 4_000L)
        processor.onCommitText("A")
        assertEquals("\u001B[97;4u", out.toByteArray().decodeToString())

        emulator.processText("\u001B[>5u")
        out.reset()
        processor.tapAlt(nowMs = 5_000L)
        processor.onCommitText("A")
        assertEquals("\u001B[97:65;4u", out.toByteArray().decodeToString())

        emulator.processText("\u001B[<2u")
        assertEquals(0, emulator.kittyKeyboardFlags)

        // Supplementary Unicode character (U+1F600) honors negotiated modifyOtherKeys=2 and Kitty
        emulator.processText("\u001B[>4;2m")
        out.reset()
        processor.tapAlt(nowMs = 6_000L)
        processor.onCommitText("\uD83D\uDE00")
        assertEquals("\u001B[27;3;128512~", out.toByteArray().decodeToString())

        out.reset()
        processor.tapCtrl(nowMs = 7_000L)
        processor.onCommitText("\uD83D\uDE00")
        assertEquals("\u001B[27;5;128512~", out.toByteArray().decodeToString())

        emulator.processText("\u001B[>4m\u001B[>1u")
        out.reset()
        processor.tapAlt(nowMs = 8_000L)
        processor.onCommitText("\uD83D\uDE00")
        assertEquals("\u001B[128512;3u", out.toByteArray().decodeToString())
        emulator.processText("\u001B[<u")
    }
}
