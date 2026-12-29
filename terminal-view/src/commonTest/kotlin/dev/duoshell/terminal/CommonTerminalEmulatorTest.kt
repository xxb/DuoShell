/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommonTerminalEmulatorTest {

    @Test
    fun base64StrictAndUtf8StrictAndOscDownloadPathRunOnAllKmpTargets() {
        assertEquals("hello", decodeBase64Strict("aGVsbG8=")?.decodeToString())
        assertEquals("hello", decodeBase64Strict("aGVsbG8")?.decodeToString())
        assertEquals("", decodeBase64Strict("")?.decodeToString())
        assertNull(decodeBase64Strict("a"))
        assertNull(decodeBase64Strict("aGVsbG8=="))
        assertNull(decodeBase64Strict("!!!!"))

        assertEquals("中文✓", decodeUtf8StrictOrNull("中文✓".encodeToByteArray()))
        assertNull(decodeUtf8StrictOrNull(byteArrayOf(0xFF.toByte(), 0xFE.toByte())))

        // "/tmp/test.txt" -> "L3RtcC90ZXN0LnR4dA=="
        assertEquals("/tmp/test.txt", parseValidatedOscDownloadPath("L3RtcC90ZXN0LnR4dA=="))
        // "relative/path" -> "cmVsYXRpdmUvcGF0aA=="
        assertNull(parseValidatedOscDownloadPath("cmVsYXRpdmUvcGF0aA=="))
        // "/tmp/../etc/passwd" -> "L3RtcC8uLi9ldGMvcGFzc3dk"
        assertNull(parseValidatedOscDownloadPath("L3RtcC8uLi9ldGMvcGFzc3dk"))
    }

    @Test
    fun emulatorVt100SgrTrueColorCjkAndUserVarsRunOnAllKmpTargets() {
        val writtenBack = mutableListOf<ByteArray>()
        var latestTitle = ""
        val emulator = TerminalEmulator(
            initialCols = 40,
            initialRows = 10,
            onWriteBack = { writtenBack += it },
            onTitleChanged = { latestTitle = it }
        )

        val payload = "\u001B]0;DuoShell KMP\u0007\u001B[38;2;12;34;56mHi中文\u001B[0m\r\n"
        emulator.processBytes(payload.encodeToByteArray())

        assertEquals("DuoShell KMP", latestTitle)
        emulator.withLock {
            val row0 = activeBuffer.getScreenRow(0)
            assertEquals("Hi中文", row0.toPlainString())
            assertEquals('H'.code, row0.codePoints[0])
            assertEquals(0xFF0C2238.toInt(), row0.fgColors[0])
            assertEquals('中'.code, row0.codePoints[2])
            assertEquals(2, WcWidth.width(row0.codePoints[2]))
            assertEquals(1, cursorRow)
        }

        // Verify Kitty disambiguate + special key encoding
        val escSeq = emulator.encodeSpecialKey(SpecialKey.UP)
        assertNotNull(escSeq)
        assertContentEquals("\u001B[A".encodeToByteArray(), escSeq)

        // Verify OSC 1337 SetUserVar with Base64 payload ("foo" -> "Zm9v")
        emulator.processBytes("\u001B]1337;SetUserVar=mode=Zm9v\u0007".encodeToByteArray())
        assertEquals("foo", emulator.getUserVar("mode"))
        assertTrue(emulator.userVarsSnapshot().containsKey("mode"))
        assertFalse(emulator.isRemoteMouseWheelActive())
    }
}
