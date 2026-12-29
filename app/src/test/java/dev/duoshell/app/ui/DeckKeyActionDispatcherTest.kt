/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.ChineseConverter
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoime.engine.lite.LocalChineseInputEngine
import dev.duoime.engine.lite.PinyinDictionary
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyFeedbackProfile
import dev.duoshell.app.feedback.KeySoundSlot
import dev.duoshell.app.feedback.KeySoundSynthesizer
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.FlickGesturePhysics
import dev.duoshell.app.ui.components.FlickSpringBack
import dev.duoshell.app.ui.components.KeyStrikePulsePhysics
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.buildT9PanelSymbolKeySpec
import dev.duoshell.app.ui.components.defersPrimaryToTapRelease
import dev.duoshell.app.ui.components.effectiveSwipeDownAction
import dev.duoshell.app.ui.components.resolveT9CategorySymbols
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckKeyActionDispatcherTest {

    private class FakeSink(var echoToEmulator: Boolean = false) : DeckTerminalSink {
        override val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        private val out = ByteArrayOutputStream()
        var clearCount = 0

        override fun sendBytes(bytes: ByteArray) {
            out.write(bytes)
            if (echoToEmulator) {
                val decoded = String(bytes, Charsets.UTF_8)
                if (decoded == "\u001B") return
                for (ch in decoded) {
                    if (ch == '\u007F') {
                        emulator.processText("\b \b")
                    } else if (ch == '\r') {
                        emulator.processText("\r\n")
                    } else {
                        emulator.processText(ch.toString())
                    }
                }
            }
        }

        override fun clearScreenAndScrollback() {
            clearCount++
        }

        fun takeBytes(): ByteArray {
            val b = out.toByteArray()
            out.reset()
            return b
        }

        fun takeString(): String = String(takeBytes(), Charsets.UTF_8)
    }

    @Test
    fun `soft newline emits Ctrl-J LF and commits active Chinese pre-edit candidate first`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var currentSink = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val softNewlineKey = KeySpec(label = "NL", subLabel = "^J", action = "SOFT_NEWLINE")
        dispatcher.onKeyDown(softNewlineKey)
        assertArrayEquals(byteArrayOf(0x0A), sink.takeBytes())

        // Switch to Chinese mode via deferred TOGGLE_LANG tap and type "nihao", then tap NL
        val langKey = KeySpec(
            label = "中/英",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME"
        )
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)

        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)

        dispatcher.onKeyDown(softNewlineKey)
        assertEquals("你好\n", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
    }

    @Test
    fun `Win-Cmd modifier triggers local Paste on Cmd-V Clear on Cmd-K and CSI-u Super sequences otherwise`() {
        val sink = FakeSink()
        var pasteCount = 0
        var nowMs = 1000L
        var latestMods = ModifierIndicatorState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = { pasteCount++ },
            onStatePublished = { _, mods -> latestMods = mods },
            clockMs = { nowMs }
        )

        val winKey = KeySpec(label = "Win", subLabel = "⌘", action = "MOD_SUPER")

        // 1. One-shot Cmd + V -> paste callback, zero stray bytes
        dispatcher.onKeyDown(winKey)
        assertTrue(latestMods.superActive)
        dispatcher.onKeyDown(KeySpec(label = "V", action = "CHAR:v"))
        assertEquals(1, pasteCount)
        assertEquals("", sink.takeString())
        assertFalse(latestMods.superActive)

        // 2. One-shot Cmd + K -> clearScreenAndScrollback
        nowMs += 1000L
        dispatcher.onKeyDown(winKey)
        dispatcher.onKeyDown(KeySpec(label = "K", action = "CHAR:k"))
        assertEquals(1, sink.clearCount)
        assertEquals("", sink.takeString())

        // 3. Double-tap Cmd lock -> Cmd+A and Cmd+C both emit CSI-u ;9u until unlocked
        nowMs += 1000L
        dispatcher.onKeyDown(winKey)
        nowMs += 150L
        dispatcher.onKeyDown(winKey)
        assertTrue(latestMods.superLocked)

        dispatcher.onKeyDown(KeySpec(label = "A", action = "CHAR:a"))
        assertEquals("\u001B[97;9u", sink.takeString())
        assertTrue("Locked Super must remain active across keys", latestMods.superLocked)

        dispatcher.onKeyDown(KeySpec(label = "C", action = "CHAR:c"))
        assertEquals("\u001B[99;9u", sink.takeString())

        dispatcher.onKeyDown(winKey)
        assertFalse(latestMods.superActive)
    }

    @Test
    fun `Tab upward flick emits clean Shift-Tab without deleting preceding character or emitting stray Tab`() {
        val sink = FakeSink()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        )

        val keyA = KeySpec(label = "A", action = "CHAR:a", swipeUpLabel = "A", swipeUpAction = "CHAR:A")
        val tabKey = KeySpec(
            label = "Tab",
            subLabel = "⇧Tab",
            action = "SPECIAL:TAB",
            swipeUpLabel = "⇧Tab",
            swipeUpAction = "SPECIAL:SHIFT_TAB"
        )

        // Type 'a', then flick Tab upward -> must produce "a\u001B[Z" (no '\t', no '\u007F' backspace!)
        dispatcher.onKeyDown(keyA)
        dispatcher.onKeyUp(keyA)
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeySwipeUpAdjust(tabKey)
        dispatcher.onKeyUp(tabKey)
        assertEquals("a\u001B[Z", sink.takeString())

        // Plain tap on Tab -> emits "\t"
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeyUp(tabKey)
        assertEquals("\t", sink.takeString())

        // Cancelled pointer on Tab -> emits nothing and leaves no stale pending Tab
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeyUp(tabKey, cancelled = true)
        dispatcher.onKeyDown(keyA)
        dispatcher.onKeyUp(keyA)
        assertEquals("a", sink.takeString())
    }

    @Test
    fun `two-thumb rollover preserves strict key order and modifier consumption when Tab or Lang is still held`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni\t你\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var currentSink = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val tabKey = KeySpec(
            label = "Tab",
            subLabel = "⇧Tab",
            action = "SPECIAL:TAB",
            swipeUpLabel = "⇧Tab",
            swipeUpAction = "SPECIAL:SHIFT_TAB"
        )
        val ctrlKey = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL")
        val keyA = KeySpec(label = "A", action = "CHAR:a", swipeUpLabel = "A", swipeUpAction = "CHAR:A")
        val langKey = KeySpec(
            label = "中/英",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME"
        )

        // 1. Hold Tab, press 'a' before releasing Tab -> must emit "\ta" (not "a\t")
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeyDown(keyA)
        // Even if the still-held Tab finger drifts upward while lifting, it was already flushed
        dispatcher.onKeySwipeUpAdjust(tabKey)
        dispatcher.onKeyUp(tabKey)
        dispatcher.onKeyUp(keyA)
        assertEquals("\ta", sink.takeString())

        // 2. Latch Ctrl, hold Tab, press 'a' before releasing Tab -> Ctrl applies to Tab (\u001B[9;5u), 'a' is plain
        dispatcher.onKeyDown(ctrlKey)
        dispatcher.onKeyUp(ctrlKey)
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeyDown(keyA)
        dispatcher.onKeyUp(tabKey)
        dispatcher.onKeyUp(keyA)
        assertEquals("\u001B[9;5ua", sink.takeString())

        // 3. Hold 中/英, press 'n' and 'i' before releasing 中/英 -> Chinese mode activates before 'n'
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `Shift modifier latch CapsLock Paste Ctrl-V flick Enter soft-newline flick and Q-P digit flicks work cleanly`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("qi\t起\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        var pasteCount = 0
        var nowMs = 2000L
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var currentSink = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = { pasteCount++ },
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            clockMs = { nowMs }
        )

        val shiftKey = KeySpec(label = "Shift", subLabel = "⇧", action = "MOD_SHIFT")
        val tabKey = KeySpec(
            label = "Tab",
            subLabel = "⇧Tab",
            action = "SPECIAL:TAB",
            swipeUpLabel = "⇧Tab",
            swipeUpAction = "SPECIAL:SHIFT_TAB"
        )
        val pasteKey = KeySpec(
            label = "\uf0ea",
            subLabel = "^V",
            action = "PASTE_CLIPBOARD",
            swipeUpLabel = "^V",
            swipeUpAction = "CTRL_CHAR:v"
        )
        val enterKey = KeySpec(
            label = "⏎",
            subLabel = "NL",
            action = "ENTER",
            swipeUpLabel = "NL",
            swipeUpAction = "SOFT_NEWLINE"
        )
        val qDigitKey = KeySpec(
            label = "Q",
            subLabel = "1",
            action = "CHAR:q",
            swipeUpLabel = "1",
            swipeUpAction = "RAW:1"
        )

        // 1. One-shot Shift + Tab -> emits \u001B[Z (Claude Code mode switch) and clears latch
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        assertTrue(latestMods.shiftActive)
        dispatcher.onKeyDown(tabKey)
        dispatcher.onKeyUp(tabKey)
        assertEquals("\u001B[Z", sink.takeString())
        assertFalse(latestMods.shiftActive)

        // 2. Double-tap Shift -> Caps Lock across letters until unlocked
        nowMs += 1000L
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        nowMs += 150L
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        assertTrue(latestMods.shiftLocked)
        dispatcher.onKeyDown(KeySpec(label = "A", action = "CHAR:a"))
        dispatcher.onKeyDown(KeySpec(label = "B", action = "CHAR:b"))
        assertEquals("AB", sink.takeString())
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        assertFalse(latestMods.shiftActive)

        // 3. Paste upward flick -> emits pure ^V (0x16) for Agent image paste WITHOUT calling text clipboard paste
        dispatcher.onKeyDown(pasteKey)
        dispatcher.onKeySwipeUpAdjust(pasteKey)
        dispatcher.onKeyUp(pasteKey)
        assertEquals(0, pasteCount)
        assertArrayEquals(byteArrayOf(0x16), sink.takeBytes())

        // Plain tap on Paste -> calls onPasteClipboard
        dispatcher.onKeyDown(pasteKey)
        dispatcher.onKeyUp(pasteKey)
        assertEquals(1, pasteCount)

        // 4. Enter upward flick -> emits pure SOFT_NEWLINE (0x0A LF) WITHOUT submitting '\r'
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeySwipeUpAdjust(enterKey)
        dispatcher.onKeyUp(enterKey)
        assertArrayEquals(byteArrayOf(0x0A), sink.takeBytes())

        // Plain tap on Enter -> emits '\r'
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        assertArrayEquals(byteArrayOf(0x0D), sink.takeBytes())

        // 5. Q upward flick in Chinese mode -> cleanly undoes 'q' pre-edit and emits "1"
        val langKey = KeySpec(
            label = "中/英",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME"
        )
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)

        dispatcher.onKeyDown(qDigitKey)
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeySwipeUpAdjust(qDigitKey)
        dispatcher.onKeyUp(qDigitKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("1", sink.takeString())
    }

    @Test
    fun `Alt and Ctrl modifiers combine cleanly with arrows Backspace and Space`() {
        val sink = FakeSink()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        )

        val altKey = KeySpec(label = "Alt", subLabel = "⌥", action = "MOD_ALT")
        val ctrlKey = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL")

        // Alt + Left Arrow -> xterm word-backward \u001B[1;3D
        dispatcher.onKeyDown(altKey)
        dispatcher.onKeyDown(KeySpec(label = "←", action = "SPECIAL:LEFT"))
        assertEquals("\u001B[1;3D", sink.takeString())

        // Alt + Backspace -> Meta-DEL \u001B\u007F (backward-kill-word)
        dispatcher.onKeyDown(altKey)
        dispatcher.onKeyDown(KeySpec(label = "⌫", action = "BACKSPACE"))
        assertEquals("\u001B\u007F", sink.takeString())

        // Ctrl + Space -> NUL byte 0x00
        dispatcher.onKeyDown(ctrlKey)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertArrayEquals(byteArrayOf(0x00), sink.takeBytes())
    }

    @Test
    fun `dedicated number row selects 1-to-0 Chinese candidates across pages and digit candidate pick ignores upward flick drift`() {
        val sink = FakeSink()
        val entries = (1..25).joinToString("\n") { i -> "shi\t詞$i\t${1000 - i}" } + "\n"
        val dict = PinyinDictionary.fromStream(entries.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )

        for (ch in "shi") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertEquals(0, latestSnap.candidatePage)

        // Plain tap '=' (which has swipeUpAction = "RAW:+") flips to Page 1 while keeping pre-edit intact
        val equalsKey =
            KeySpec(label = "=", subLabel = "+", action = "RAW:=", swipeUpLabel = "+", swipeUpAction = "RAW:+")
        dispatcher.onKeyDown(equalsKey)
        dispatcher.onKeyUp(equalsKey)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals("shi", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())

        // Tapping '0' while composing is safely consumed without committing out-of-row items
        val zeroKey =
            KeySpec(label = "0", subLabel = ")", action = "RAW:0", swipeUpLabel = ")", swipeUpAction = "RAW:)")
        dispatcher.onKeyDown(zeroKey)
        dispatcher.onKeyUp(zeroKey)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())

        // Tap '5' (which has swipeUpAction = "RAW:%") on Page 1 -> commits 10th candidate ("詞10");
        // cancelling preview in deadzone before UP also restores candidate selection;
        // explicit upward flick commits highlighted candidate + '％' / ')'.
        val fiveKey =
            KeySpec(label = "5", subLabel = "%", action = "RAW:5", swipeUpLabel = "%", swipeUpAction = "RAW:%")
        val token5 = Any()
        dispatcher.onKeyDown(fiveKey, token5)
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyFlickPreviewChanged(fiveKey, dev.duoshell.app.ui.components.FlickDirection.UP, token5)
        dispatcher.onKeyFlickPreviewChanged(fiveKey, null, token5)
        dispatcher.onKeyUp(fiveKey, pressToken = token5)
        assertEquals("詞10", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // Flicking '0' upward explicitly emits Page 1 highlighted primary candidate + '）'
        for (ch in "shi") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(equalsKey)
        dispatcher.onKeyUp(equalsKey)
        dispatcher.onKeyDown(zeroKey)
        dispatcher.onKeySwipeUpAdjust(zeroKey)
        dispatcher.onKeyUp(zeroKey)
        assertEquals("詞6）", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
    }

    @Test
    fun `2D arrow keys navigate Chinese candidate highlight and Space or soft-newline commits highlighted candidate`() {
        val sink = FakeSink()
        val entries = (1..15).joinToString("\n") { i -> "shi\t詞$i\t${1000 - i}" } + "\n"
        val dict = PinyinDictionary.fromStream(entries.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )

        for (ch in "shi") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        // Right -> index 1 ("詞2"), Down -> index 6 ("詞7"), Down -> index 11 ("詞12" on Page 1), Left -> index 10 ("詞11")
        dispatcher.onKeyDown(KeySpec(label = "→", action = "SPECIAL:RIGHT"))
        assertEquals(1, latestSnap.highlightedIndex)
        dispatcher.onKeyDown(KeySpec(label = "↓", action = "SPECIAL:DOWN"))
        assertEquals(6, latestSnap.highlightedIndex)
        dispatcher.onKeyDown(KeySpec(label = "↓", action = "SPECIAL:DOWN"))
        assertEquals(11, latestSnap.highlightedIndex)
        assertEquals(2, latestSnap.candidatePage)
        dispatcher.onKeyDown(KeySpec(label = "←", action = "SPECIAL:LEFT"))
        assertEquals(10, latestSnap.highlightedIndex)
        // Zero stray terminal escape sequences emitted while navigating candidates!
        assertEquals("", sink.takeString())

        // Space commits index 10 ("詞11")
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("詞11", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
    }

    @Test
    fun `soft Up and Down flip full 20-candidate pages when expanded while gamepad D-pad stays 2D`() {
        val sink = FakeSink()
        val entries = (1..25).joinToString("\n") { idx -> "shi\t詞$idx\t${2000 - idx}" }
        val dict = PinyinDictionary.fromStream(entries.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )

        for (ch in "shi") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(dispatcher.toggleImeCandidateExpanded())
        assertTrue(latestSnap.isExpandedWindow)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals(0, latestSnap.highlightedIndex)

        // Soft Down flips entire 20-candidate page to Page 1 (index 20)
        dispatcher.onKeyDown(KeySpec(label = "↓", action = "SPECIAL:DOWN"))
        assertEquals(1, latestSnap.candidatePage)
        assertEquals(20, latestSnap.highlightedIndex)

        // Soft Up flips back to Page 0 (index 0)
        dispatcher.onKeyDown(KeySpec(label = "↑", action = "SPECIAL:UP"))
        assertEquals(0, latestSnap.candidatePage)
        assertEquals(0, latestSnap.highlightedIndex)

        // Physical gamepad D-pad Down moves row-by-row within the 4-row grid (0 -> 5)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.DOWN)))
        assertEquals(0, latestSnap.candidatePage)
        assertEquals(5, latestSnap.highlightedIndex)
    }

    @Test
    fun `control keys tmux Ctrl-B F-keys and two-stage ESC switch Chinese mode cleanly to English`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni\t你\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var currentSink = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()
        assertTrue(latestMods.isChineseMode)

        // 1. Two-stage ESC guard: first ESC cancels active pre-edit WITHOUT sending \u001B or exiting Chinese mode
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        assertTrue(latestSnap.hasPreEdit)
        val escKey = KeySpec(label = "ESC", action = "SPECIAL:ESCAPE")
        dispatcher.onKeyDown(escKey)
        assertFalse(latestSnap.hasPreEdit)
        assertTrue("First ESC only cancels pre-edit and preserves Chinese mode", latestMods.isChineseMode)
        assertEquals("", sink.takeString())

        // Second ESC (with empty pre-edit) sends \u001B AND switches to English (Vim Normal mode ready!)
        dispatcher.onKeyDown(escKey)
        assertFalse("Second ESC with empty pre-edit switches to English", latestMods.isChineseMode)
        assertEquals("\u001B", sink.takeString())

        // 2. Re-enable Chinese mode, tap ^B (tmux prefix), then type 'c' (new tmux window) -> 'c' emits raw ASCII!
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        dispatcher.onKeyDown(langKey)
        assertTrue(latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "^B", action = "CTRL_CHAR:b"))
        assertFalse("^B tmux prefix auto-switches to English", latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "C", action = "CHAR:c"))
        assertArrayEquals(byteArrayOf(0x02, 'c'.code.toByte()), sink.takeBytes())

        // 3. Re-enable Chinese mode, press Ctrl -> switches immediately to English; Ctrl+R followed by "ssh" types raw ASCII!
        dispatcher.onKeyDown(langKey)
        assertTrue(latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "Ctrl", action = "MOD_CTRL"))
        assertFalse("Pressing Ctrl switches to English", latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "R", action = "CHAR:r"))
        dispatcher.onKeyDown(KeySpec(label = "S", action = "CHAR:s"))
        assertArrayEquals(byteArrayOf(0x12, 's'.code.toByte()), sink.takeBytes())

        // 4. Re-enable Chinese mode, press F1 -> switches to English and sends F1 sequence
        dispatcher.onKeyDown(langKey)
        assertTrue(latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "F1", action = "SPECIAL:F1"))
        assertFalse(latestMods.isChineseMode)
        assertTrue(sink.takeBytes().isNotEmpty())
    }

    @Test
    fun `Backspace hold auto-brake stops at empty pre-edit boundary and Agent slash-at tokens pass through in Chinese mode`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream(
            "ni hao\t你好\t1000\njian cha\t检查\t1000\n".byteInputStream(Charsets.UTF_8)
        )
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var currentSink = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        // 1. Backspace hold auto-brake: type "nihao" (5 chars), hold Backspace for Down + 8 Repeats -> 0 terminal DEL bytes!
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        val bkspKey = KeySpec(label = "⌫", action = "BACKSPACE", repeatable = true)
        dispatcher.onKeyDown(bkspKey)
        repeat(8) {
            dispatcher.onKeyRepeat(bkspKey)
        }
        dispatcher.onKeyUp(bkspKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals(
            "Held Backspace from pre-edit must brake at empty pre-edit and emit 0 terminal bytes",
            "",
            sink.takeString()
        )

        // Fresh Backspace press when pre-edit is already empty sends normal DEL (0x7F) to terminal
        dispatcher.onKeyDown(bkspKey)
        dispatcher.onKeyUp(bkspKey)
        assertArrayEquals(byteArrayOf(0x7F), sink.takeBytes())

        // 2. Smart Agent `/compact 你好` in Chinese mode without manual language switching!
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/@", latestMods.chineseBadge)
        for (ch in "compact") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("全拼", latestMods.chineseBadge)
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("/compact 你好", sink.takeString())

        // 3. Smart `@Main.kt:42 你好` after space in Chinese sentence (no bypass when glued mid-word without space)
        for (ch in "jiancha") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "Main.kt:42") {
            val spec = if (ch.isLetter()) {
                KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
            } else {
                KeySpec(label = ch.toString(), action = "RAW:$ch")
            }
            dispatcher.onKeyDown(spec)
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("检查 @Main.kt:42 你好", sink.takeString())

        // 4. Deleting line-start '/' via Backspace cancels ASCII pass-through immediately
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeBytes()
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/@", latestMods.chineseBadge)
        dispatcher.onKeyDown(bkspKey)
        dispatcher.onKeyUp(bkspKey)
        assertEquals("全拼", latestMods.chineseBadge)
        sink.takeBytes()
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sink.takeString())

        // 5. Overlapping key press (e.g. Fn) while Backspace is still held must NOT disarm the pre-edit brake
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(bkspKey)
        assertFalse(latestSnap.hasPreEdit)
        val fnKey = KeySpec(label = "Fn", action = "TOGGLE_FN")
        dispatcher.onKeyDown(fnKey)
        dispatcher.onKeyUp(fnKey)
        repeat(4) {
            dispatcher.onKeyRepeat(bkspKey)
        }
        assertEquals("Overlapping key press must not disarm held Backspace brake", "", sink.takeString())
        dispatcher.onKeyUp(bkspKey)
        // Toggle Fn back off
        dispatcher.onKeyDown(fnKey)
        dispatcher.onKeyUp(fnKey)

        // 6. Tapping ':' (default deck home row) or flicking ''' -> ':' (Fn deck) inside `@Main.kt:42` preserves ASCII bypass
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeBytes()
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "Main.kt") {
            val spec = if (ch.isLetter()) {
                KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
            } else {
                KeySpec(label = ch.toString(), action = "RAW:$ch")
            }
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        val colonHomeKey = KeySpec(
            label = ":",
            subLabel = ";",
            action = "RAW::",
            swipeUpLabel = ";",
            swipeUpAction = "RAW:;"
        )
        dispatcher.onKeyDown(colonHomeKey)
        dispatcher.onKeyUp(colonHomeKey)
        assertEquals("Tapping ':' (home row) must preserve '/@' ASCII bypass", "/@", latestMods.chineseBadge)
        for (ch in "42") {
            val spec = KeySpec(label = ch.toString(), action = "RAW:$ch")
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        val apostropheFlickKey = KeySpec(
            label = "'",
            subLabel = ":",
            action = "RAW:'",
            swipeUpLabel = ":",
            swipeUpAction = "RAW::"
        )
        dispatcher.onKeyDown(apostropheFlickKey)
        dispatcher.onKeySwipeUpAdjust(apostropheFlickKey)
        dispatcher.onKeyUp(apostropheFlickKey)
        for (ch in "col") {
            val spec = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        // Apply terminal BACKSPACE (0x7F) semantics to verify final effective terminal buffer
        val rawOut = sink.takeString()
        val effectiveBuf = StringBuilder()
        for (cp in rawOut.codePoints().toArray()) {
            if (cp == 0x7F) {
                if (effectiveBuf.isNotEmpty()) {
                    val lastIdx = effectiveBuf.offsetByCodePoints(effectiveBuf.length, -1)
                    effectiveBuf.delete(lastIdx, effectiveBuf.length)
                }
            } else {
                effectiveBuf.appendCodePoint(cp)
            }
        }
        assertEquals("@Main.kt:42:col", effectiveBuf.toString())
        assertFalse(latestSnap.hasPreEdit)

        // 7. Switching terminal sessions while `/compact` ASCII bypass is active must NOT leak ASCII bypass to the new tab
        assertEquals("/@", latestMods.chineseBadge)
        val sinkTab2 = FakeSink()
        currentSink = sinkTab2
        dispatcher.onActiveSessionChanged()
        assertEquals("Badge must revert to 全拼 immediately on tab switch", "全拼", latestMods.chineseBadge)
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(
            "Typing in new tab must open Chinese pre-edit instead of leaking ASCII bypass",
            latestSnap.hasPreEdit
        )
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sinkTab2.takeString())

        // Even if activeSinkProvider swaps without explicit onActiveSessionChanged(), emulator identity guard resets bypass
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sinkTab2.takeBytes()
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/@", latestMods.chineseBadge)
        val sinkTab3 = FakeSink()
        currentSink = sinkTab3
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sinkTab3.takeString())

        // 8. Moving cursor via Trackpad (horizontal LEFT/RIGHT or fastPage UP/DOWN) exits `/@` ASCII bypass immediately
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        sinkTab3.takeBytes()
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "file") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertEquals("/@", latestMods.chineseBadge)
        sinkTab3.takeBytes()
        dispatcher.onTrackpadHorizontal(moveRight = false)
        assertEquals("Trackpad cursor movement must reset `/@` badge", "全拼", latestMods.chineseBadge)
        sinkTab3.takeBytes() // consume CSI D (LEFT)
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue("Typing after trackpad cursor move must open Chinese pre-edit", latestSnap.hasPreEdit)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sinkTab3.takeString())
    }

    @Test
    fun `trackpad vertical scroll emits viewport-centered SGR wheel instead of row 1 tab bar`() {
        val sink = FakeSink()
        // Enable SGR mouse capture (?1000h + ?1006h) on default 80x24 emulator, matching herdr-tui
        sink.emulator.processText("\u001B[?1000h\u001B[?1006h")

        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var activeSink: DeckTerminalSink = sink
        var latestMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { activeSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, mods -> latestMods = mods }
        )
        dispatcher.syncState()

        // Finger swipe down (scrollUp = true) -> SGR wheel up (64) at center (col=40, row=12), NOT (1,1)!
        dispatcher.onTrackpadVertical(scrollUp = true, fastPage = false)
        assertEquals("\u001B[<64;40;12M", sink.takeString())

        // Finger swipe up (scrollUp = false) -> SGR wheel down (65) at center (col=40, row=12)
        dispatcher.onTrackpadVertical(scrollUp = false, fastPage = false)
        assertEquals("\u001B[<65;40;12M", sink.takeString())

        // Direct terminal touch input on active session resets `/@` ASCII token bypass in Chinese mode
        assertTrue(latestMods.isChineseMode)
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/@", latestMods.chineseBadge)
        sink.takeBytes()

        dispatcher.onTerminalDirectInput(sink, "\u001B[<0;15;1M\u001B[<0;15;1m".toByteArray(Charsets.UTF_8))
        assertEquals("Direct terminal mouse click must reset `/@` bypass", "全拼", latestMods.chineseBadge)
        assertEquals("\u001B[<0;15;1M\u001B[<0;15;1m", sink.takeString())

        // Cancellation mouse release bound to an earlier session after tab switch goes ONLY to originating session
        val sinkOtherTab = FakeSink()
        activeSink = sinkOtherTab
        dispatcher.onActiveSessionChanged()
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/@", latestMods.chineseBadge)
        sinkOtherTab.takeBytes()

        dispatcher.onTerminalDirectInput(sink, "\u001B[<0;22;8m".toByteArray(Charsets.UTF_8))
        assertEquals("\u001B[<0;22;8m", sink.takeString())
        assertEquals("", sinkOtherTab.takeString())
        assertEquals(
            "Inactive tab cleanup release must not clobber active tab `/@` bypass",
            "/@",
            latestMods.chineseBadge
        )
    }

    @Test
    fun `Ctrl+A with Ctrl+E swipeUp and Backspace with Del swipeUp defer cleanly without stray primary actions`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        )

        val ctrlASpec = KeySpec(
            label = "^A",
            subLabel = "^E",
            action = "CTRL_CHAR:a",
            swipeUpLabel = "^E",
            swipeUpAction = "CTRL_CHAR:e",
            style = "function"
        )
        // Tap ^A -> emits 0x01 on release; flick ^A -> emits ONLY 0x05 (^E) with zero stray ^A
        dispatcher.onKeyDown(ctrlASpec)
        assertEquals("", sink.takeString())
        dispatcher.onKeyUp(ctrlASpec)
        assertArrayEquals(byteArrayOf(0x01), sink.takeBytes())

        dispatcher.onKeyDown(ctrlASpec)
        assertEquals("", sink.takeString())
        dispatcher.onKeySwipeUpAdjust(ctrlASpec)
        assertArrayEquals(byteArrayOf(0x05), sink.takeBytes())
        dispatcher.onKeyUp(ctrlASpec)
        assertEquals("", sink.takeString())

        val bkspDelSpec = KeySpec(
            label = "⌫",
            subLabel = "Del",
            action = "BACKSPACE",
            swipeUpLabel = "Del",
            swipeUpAction = "SPECIAL:DELETE",
            style = "function",
            repeatable = true
        )
        val expectedBksp = sink.emulator.encodeSpecialKey(dev.duoshell.terminal.SpecialKey.BACKSPACE)

        // 1. Quick tap ⌫ -> emits BACKSPACE on release
        dispatcher.onKeyDown(bkspDelSpec)
        assertEquals("Deferred Backspace must wait for tap vs flick resolution", 0, sink.takeBytes().size)
        dispatcher.onKeyUp(bkspDelSpec)
        assertArrayEquals(expectedBksp, sink.takeBytes())

        // 2. Upward flick ⌫ -> emits forward DELETE (\u001B[3~) WITHOUT deleting backward!
        dispatcher.onKeyDown(bkspDelSpec)
        assertEquals(0, sink.takeBytes().size)
        dispatcher.onKeySwipeUpAdjust(bkspDelSpec)
        assertEquals("\u001B[3~", sink.takeString())
        dispatcher.onKeyUp(bkspDelSpec)
        assertEquals("", sink.takeString())

        // 3. Hold repeat ⌫ -> flushes initial BACKSPACE + emits repeat BACKSPACE cleanly
        dispatcher.onKeyDown(bkspDelSpec)
        assertEquals(0, sink.takeBytes().size)
        dispatcher.onKeyRepeat(bkspDelSpec)
        assertArrayEquals(expectedBksp + expectedBksp, sink.takeBytes())
        dispatcher.onKeyUp(bkspDelSpec)
        assertEquals(0, sink.takeBytes().size)

        // 4. Chinese pre-edit boundary brake still stops Backspace hold from spilling into terminal!
        dispatcher.onKeyDown(KeySpec(label = "中/英", action = "TOGGLE_LANG"))
        dispatcher.onKeyUp(KeySpec(label = "中/英", action = "TOGGLE_LANG"))
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        assertTrue(engine.snapshot.hasPreEdit)
        sink.takeBytes()

        dispatcher.onKeyDown(bkspDelSpec)
        dispatcher.onKeyRepeat(bkspDelSpec)
        dispatcher.onKeyRepeat(bkspDelSpec)
        dispatcher.onKeyUp(bkspDelSpec)
        assertFalse("Pre-edit must be cleared by held Backspace", engine.snapshot.hasPreEdit)
        assertEquals(
            "Backspace hold started in pre-edit must brake at boundary (0 terminal bytes)",
            0,
            sink.takeBytes().size
        )
    }

    @Test
    fun `base letter symbol flicks circled numerals and Greek flicks emit cleanly in English and Chinese pre-edit`() {
        val sink = FakeSink()
        val entries = listOf("你", "尼", "泥", "逆", "拟", "妮", "腻", "匿", "溺", "睨", "怩", "霓")
            .mapIndexed { idx, word -> "ni\t$word\t${1000 - idx}" }
            .joinToString("\n", postfix = "\n")
        val dict = PinyinDictionary.fromStream(entries.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }

        fun takeEffectiveString(): String {
            val raw = sink.takeString()
            val buf = StringBuilder()
            for (cp in raw.codePoints().toArray()) {
                if (cp == 0x7F) {
                    if (buf.isNotEmpty()) {
                        val lastIdx = buf.offsetByCodePoints(buf.length, -1)
                        buf.delete(lastIdx, buf.length)
                    }
                } else {
                    buf.appendCodePoint(cp)
                }
            }
            return buf.toString()
        }

        val keyH = KeySpec(label = "H", subLabel = "'", action = "CHAR:h", swipeUpLabel = "'", swipeUpAction = "RAW:'")
        val keyJ =
            KeySpec(label = "J", subLabel = "\"", action = "CHAR:j", swipeUpLabel = "\"", swipeUpAction = "RAW:\"")
        val keyS = KeySpec(label = "S", subLabel = "-", action = "CHAR:s", swipeUpLabel = "-", swipeUpAction = "RAW:-")
        val keyF = KeySpec(label = "F", subLabel = "=", action = "CHAR:f", swipeUpLabel = "=", swipeUpAction = "RAW:=")
        val key1 = KeySpec(label = "1", subLabel = "①", action = "RAW:1", swipeUpLabel = "①", swipeUpAction = "RAW:①")
        val key0 = KeySpec(label = "0", subLabel = "⑩", action = "RAW:0", swipeUpLabel = "⑩", swipeUpAction = "RAW:⑩")
        val keyAlpha =
            KeySpec(label = "~", subLabel = "α", action = "RAW:~", swipeUpLabel = "α", swipeUpAction = "RAW:α")
        val keyOmega =
            KeySpec(label = "\"", subLabel = "ω", action = "RAW:\"", swipeUpLabel = "ω", swipeUpAction = "RAW:ω")

        // 1. English mode: flicking H/J/1/0/~/" replaces primary char cleanly with ', ", ①, ⑩, α, ω
        flick(keyH)
        flick(keyJ)
        flick(key1)
        flick(key0)
        flick(keyAlpha)
        flick(keyOmega)
        assertEquals("'\"①⑩αω", takeEffectiveString())

        // 2. Chinese mode (idle pre-edit): flicking 1/0/~/" also emits ①, ⑩, α, ω cleanly
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)

        flick(key1)
        flick(key0)
        flick(keyAlpha)
        flick(keyOmega)
        assertEquals("①⑩αω", takeEffectiveString())

        // 3. Chinese mode (active pre-edit): typing "ni" then flicking S -> '-' or F -> '=' or H -> '\'' commits "你" + literal symbol
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        assertTrue(latestSnap.hasPreEdit)
        flick(keyS)
        assertFalse("Flicking S -> '-' must commit pre-edit instead of paging candidates", latestSnap.hasPreEdit)
        assertEquals("你-", takeEffectiveString())

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        flick(keyF)
        assertFalse("Flicking F -> '=' must commit pre-edit instead of paging candidates", latestSnap.hasPreEdit)
        assertEquals("你=", takeEffectiveString())

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        flick(keyH)
        assertTrue(
            "Flicking H -> ''' in Quanpin pre-edit must act as manual syllable separator",
            latestSnap.hasPreEdit
        )
        assertEquals("ni'", latestSnap.rawBuffer)
        assertEquals("", takeEffectiveString())

        // Continue typing "an" after manual separator and commit "你安" or clear cleanly
        dispatcher.onKeyDown(KeySpec(label = "A", action = "CHAR:a"))
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        assertEquals("ni'an", latestSnap.rawBuffer)
        dispatcher.onKeyDown(KeySpec(label = "Esc", action = "SPECIAL:ESCAPE"))
        dispatcher.onKeyUp(KeySpec(label = "Esc", action = "SPECIAL:ESCAPE"))
        assertFalse(latestSnap.hasPreEdit)

        // When pre-edit is empty in Chinese mode, flicking H -> ''' emits alternating Chinese single quotes
        flick(keyH)
        assertEquals("‘", takeEffectiveString())
        flick(keyH)
        assertEquals("’", takeEffectiveString())

        // Flicking Row 0 '~' -> 'α' during Chinese pre-edit commits primary candidate and replaces '~' with 'α'
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        flick(keyAlpha)
        assertEquals("你α", takeEffectiveString())

        // Tapping '1' (or cancelling flick back to deadzone) selects candidate #1 ("你");
        // explicit upward flick commits "你" + "①"
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        val tokenKey1 = Any()
        dispatcher.onKeyDown(key1, tokenKey1)
        dispatcher.onKeyFlickPreviewChanged(key1, dev.duoshell.app.ui.components.FlickDirection.UP, tokenKey1)
        dispatcher.onKeyFlickPreviewChanged(key1, null, tokenKey1)
        dispatcher.onKeyUp(key1, pressToken = tokenKey1)
        assertEquals("你", takeEffectiveString())

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        flick(key1)
        assertEquals("你①", takeEffectiveString())

        // Direct tap on Row 0 '=' still pages candidates when pre-edit has > 5 items!
        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        dispatcher.onKeyDown(KeySpec(label = "I", action = "CHAR:i"))
        assertEquals(0, latestSnap.candidatePage)
        val row0Eq = KeySpec(label = "=", subLabel = "θ", action = "RAW:=", swipeUpLabel = "θ", swipeUpAction = "RAW:θ")
        dispatcher.onKeyDown(row0Eq)
        dispatcher.onKeyUp(row0Eq)
        assertEquals("Direct tap on Row 0 '=' must still flip candidate page", 1, latestSnap.candidatePage)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `one-handed T9 9-grid typing digit upward flicks syllable separator punctuation and language toggle work seamlessly`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("ni hao\t你好\t950000")
            appendLine("ni hao\t泥嚎\t810000")
            appendLine("ni\t你\t900000")
            appendLine("mi\t米\t400000")
            appendLine("xi an\t西安\t800000")
            appendLine("xian\t先\t850000")
            appendLine("gong\t工\t820000")
            appendLine("hong\t红\t790000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()

        var swipeUpOn = true

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { swipeUpOn },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()
        assertEquals("九宫", latestMods.chineseBadge)

        val grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val keyComma = grid[0][0] // ， / ； / ：
        val key1 = grid[0][1] // / (分词) / 1 / ？
        val key2 = grid[0][2] // ABC / 2
        val key4 = grid[1][1] // GHI / 4
        val key6 = grid[1][3] // MNO / 6
        val key9 = grid[2][3] // WXYZ / 9
        val keyQuotes = grid[1][4] // " / ' / ` (half-width ASCII quotes)
        val keyBksp = grid[0][4] // ⌫ / Del
        val keyClear = KeySpec(
            label = "重输",
            subLabel = "^U",
            action = "CLEAR_PREEDIT",
            swipeUpLabel = "^U",
            swipeUpAction = "CTRL_CHAR:u",
            style = "function"
        )
        val keySpace0 = grid[3][2] // ␣ / 0
        val keyFn = KeySpec(label = "Fn", action = "TOGGLE_FN", style = "layer")
        val keyEnter = grid[2][4] // ⏎ / NL (rowSpan = 2)
        // Upper 2x6 mergedAux 中/英 key
        val keyLang = KeySpec(
            label = "中/英",
            subLabel = "全/雙",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME",
            style = "function"
        )

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flickDown(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyFlick(spec, FlickDirection.DOWN)
            dispatcher.onKeyUp(spec)
        }

        // 1. Toggle into T9 Chinese mode ("九宫")
        tap(keyLang)
        assertTrue(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)
        assertEquals("九宫", latestMods.chineseBadge)

        // 2. Tap 6-4-4-2-6 -> "ni'hao" -> 你好, commit with ␣ (Space/0)
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        assertEquals("64426", latestSnap.rawBuffer)
        assertEquals("ni'hao", latestSnap.formattedPreEdit)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        assertTrue(latestMods.hasChinesePreEdit)
        tap(keySpace0)
        assertEquals("你好", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertFalse(latestMods.hasChinesePreEdit)

        // 3. Upward flick on T9 keys (idle and mid-composition) emits literal ASCII digits cleanly
        flick(key2)
        flick(keySpace0)
        flick(key1)
        assertEquals("201", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // Type "64426" (你好) then flick key9 upward -> commits "你好" + literal "9"!
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        flick(key9)
        assertEquals("你好9", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // 4. Key 1 emits half-width '/' when idle, '？' on down-flick, and acts as syllable separator when composing
        tap(key1)
        assertEquals("/", sink.takeString())
        flickDown(key1)
        assertEquals("？", sink.takeString())

        tap(key9)
        tap(key4)
        tap(key1)
        tap(key2)
        tap(key6)
        assertEquals("94'26", latestSnap.rawBuffer)
        assertEquals("西安", latestSnap.highlightedCandidate?.text)

        // Flicking comma upward commits active candidate + secondary Chinese punctuation without emitting "，"
        flick(keyComma)
        assertEquals("西安${keyComma.swipeUpLabel}", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // 4b. Row 1 Col 4 `"` / `'` / `` ` `` half-width ASCII quote key:
        //     emits clean single-byte ASCII without transient `"` + Backspace (`0x7F`), commits highlighted Chinese
        //     candidate mid-composition (never splitting Pinyin syllables on `'`), preserves pre-edit on cancelled
        //     touch, flushes FIFO on rollover, and stays immune to latched Shift.
        tap(keyQuotes)
        assertArrayEquals(byteArrayOf('"'.code.toByte()), sink.takeBytes())
        flick(keyQuotes)
        assertArrayEquals(byteArrayOf('\''.code.toByte()), sink.takeBytes())
        flickDown(keyQuotes)
        assertArrayEquals(byteArrayOf('`'.code.toByte()), sink.takeBytes())

        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        tap(keyQuotes)
        assertEquals("你好\"", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // Highlighting candidate #2 ("泥嚎") then flicking upward commits "泥嚎'" cleanly (no syllable split, no 0x7F)
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        dispatcher.onTrackpadHorizontal(moveRight = true)
        assertEquals("泥嚎", latestSnap.highlightedCandidate?.text)
        flick(keyQuotes)
        assertArrayEquals("泥嚎'".toByteArray(Charsets.UTF_8), sink.takeBytes())
        assertFalse(latestSnap.hasPreEdit)

        // Cancelled touch mid-composition must neither commit pre-edit nor emit any quote
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        dispatcher.onKeyDown(keyQuotes)
        dispatcher.onKeyUp(keyQuotes, cancelled = true)
        assertEquals("", sink.takeString())
        assertTrue(latestSnap.hasPreEdit)
        assertEquals("64426", latestSnap.rawBuffer)
        tap(keyClear)
        assertFalse(latestSnap.hasPreEdit)

        // Rollover: pressing `key2` while `keyQuotes` is still held flushes `"` before `key2` opens new pre-edit
        dispatcher.onKeyDown(keyQuotes)
        dispatcher.onKeyDown(key2)
        dispatcher.onKeySwipeUpAdjust(keyQuotes) // late upward drift after rollover must be ignored
        dispatcher.onKeyUp(keyQuotes)
        dispatcher.onKeyUp(key2)
        assertEquals("\"", sink.takeString())
        assertEquals("2", latestSnap.rawBuffer)
        tap(keyClear)
        assertFalse(latestSnap.hasPreEdit)

        // Even if Shift is latched, tap emits `"` and upward flick still emits `'` (consuming one-shot Shift)
        tap(KeySpec(label = "⇧", action = "MOD_SHIFT"))
        assertTrue(latestMods.shiftActive)
        tap(keyQuotes)
        assertEquals("\"", sink.takeString())
        assertFalse(latestMods.shiftActive)

        tap(KeySpec(label = "⇧", action = "MOD_SHIFT"))
        assertTrue(latestMods.shiftActive)
        flick(keyQuotes)
        assertEquals("'", sink.takeString())
        assertFalse(latestMods.shiftActive)

        // Alt modifier combo sends ESC + ASCII quote (note: latching Alt auto-switches IME to English)
        tap(KeySpec(label = "⌥", action = "MOD_ALT"))
        assertTrue(latestMods.altActive)
        tap(keyQuotes)
        assertArrayEquals(byteArrayOf(0x1B, '"'.code.toByte()), sink.takeBytes())
        assertFalse(latestMods.altActive)

        tap(KeySpec(label = "⌥", action = "MOD_ALT"))
        flick(keyQuotes)
        assertArrayEquals(byteArrayOf(0x1B, '\''.code.toByte()), sink.takeBytes())
        assertFalse(latestMods.altActive)

        // Re-enter T9 Chinese mode after Alt auto-switched IME to English
        tap(keyLang)
        assertTrue(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)

        // 4c. Bottom-right `⏎` / `NL` (`grid[2][4]`, rowSpan = 2): commits candidate when pre-edit open, CR when idle, LF on flick
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        tap(keyEnter)
        assertEquals("你好", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        tap(keyEnter)
        assertEquals("\r", sink.takeString())

        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        flick(keyEnter)
        assertEquals("你好\n", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        flick(keyEnter)
        assertEquals("\n", sink.takeString())

        // 5. Syllable filter chip selection + 重输 (`CLEAR_PREEDIT`) & `^U` upward flick
        tap(key4)
        tap(key6)
        tap(key6)
        tap(key4)
        assertTrue("hong" in latestSnap.t9SyllableOptions)
        assertTrue(dispatcher.selectImeSyllableFilter("hong"))
        assertEquals("红", latestSnap.highlightedCandidate?.text)

        tap(keyClear)
        assertFalse("Tapping 重输 must clear entire T9 pre-edit", latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())
        flick(keyClear)
        assertArrayEquals(byteArrayOf(0x15), sink.takeBytes())
        assertFalse("CTRL_CHAR:u flick switches IME to English for terminal control", latestMods.isChineseMode)
        tap(keyLang)
        assertTrue(latestMods.isChineseMode)

        // 6. Fn/123 layer RAW:0..9 keys while in T9_PINYIN emit literal ASCII digits (not T9 Pinyin!)
        tap(keyFn)
        assertTrue(latestMods.fnActive)
        tap(KeySpec(label = "8", action = "RAW:8"))
        tap(KeySpec(label = "0", action = "RAW:0"))
        assertFalse("Fn/123 RAW digits must not open T9 pre-edit", latestSnap.hasPreEdit)
        assertEquals("80", sink.takeString())
        tap(keyFn)
        assertFalse(latestMods.fnActive)

        // 7. When swipeUpEnabled = false, `"` (`[1][4]`) and `⏎` (`[2][4]`) fire immediately on frame-0 key-down without double-emitting on key-up
        swipeUpOn = false
        dispatcher.onKeyDown(keyQuotes)
        assertEquals("\"", sink.takeString())
        dispatcher.onKeyUp(keyQuotes)
        assertEquals("", sink.takeString())

        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        dispatcher.onKeyDown(keyQuotes)
        assertEquals("你好\"", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        dispatcher.onKeyUp(keyQuotes)
        assertEquals("", sink.takeString())

        dispatcher.onKeyDown(keyEnter)
        assertEquals("\r", sink.takeString())
        dispatcher.onKeyUp(keyEnter)
        assertEquals("", sink.takeString())
        swipeUpOn = true

        // 8. Tapping 中/英 returns immediately to English mode for full-keyboard terminal commands
        tap(keyLang)
        assertFalse(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.ENGLISH, latestSnap.mode)
    }

    @Test
    fun `one-handed side rail symbols auto-commit highlighted Chinese candidate and always output half-width ASCII`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("mu lu\t目录\t960000")
            appendLine("mu lu\t木露\t820000")
            appendLine("zi\t子\t910000")
            appendLine("jian cha\t检查\t930000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        var preferredScheme = LiteSchemaMode.T9_PINYIN
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var pasteCount = 0

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { preferredScheme },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = { pasteCount++ },
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val topKeys = dev.duoshell.app.deck.DeckLayoutConfig.buildOneHandedSideRailTopKeys()
        val symbolMap = dev.duoshell.app.deck.DeckLayoutConfig.buildOneHandedSideRailSymbolKeys()
            .associateBy { it.label }
        val bottomKey = dev.duoshell.app.deck.DeckLayoutConfig.buildOneHandedSideRailBottomUtilityKey()
        val pasteKey = KeySpec(label = "粘贴", action = "PASTE_CLIPBOARD", style = "function")
        val t9Grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val t9Key4 = t9Grid[1][1] // GHI / 4
        val t9Key5 = t9Grid[1][2] // JKL / 5
        val t9Key6 = t9Grid[1][3] // MNO / 6
        val t9Key8 = t9Grid[2][2] // TUV / 8
        val t9Key9 = t9Grid[2][3] // WXYZ / 9
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG", swipeUpAction = "CYCLE_CN_SCHEME")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. Enter T9 Chinese mode: type 6-8-5-8 ("目录") then tap Side Rail '/' -> commits "目录/"
        tap(langKey)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)
        tap(t9Key6)
        tap(t9Key8)
        tap(t9Key5)
        tap(t9Key8)
        assertEquals("目录", latestSnap.highlightedCandidate?.text)

        tap(symbolMap.getValue("/"))
        assertFalse("Side rail '/' must commit T9 pre-edit immediately", latestSnap.hasPreEdit)
        assertEquals("目录/", sink.takeString())
        assertEquals("九宫", latestMods.chineseBadge)

        // Immediately typing T9 digits 9-4 ("子") after '/' must still compose Chinese (never clobbered by /@ bypass!)
        tap(t9Key9)
        tap(t9Key4)
        assertTrue("Subsequent T9 digits must open Chinese pre-edit cleanly", latestSnap.hasPreEdit)
        assertEquals("子", latestSnap.highlightedCandidate?.text)
        tap(symbolMap.getValue("/"))
        assertEquals("子/", sink.takeString())

        // 2. Highlighting candidate #2 ("木露") then tapping Side Rail '-' commits the highlighted candidate + '-'
        tap(t9Key6)
        tap(t9Key8)
        tap(t9Key5)
        tap(t9Key8)
        dispatcher.onTrackpadHorizontal(moveRight = true)
        assertEquals("木露", latestSnap.highlightedCandidate?.text)
        tap(symbolMap.getValue("-"))
        assertEquals("木露-", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // 3. Every punctuation symbol on the Side Rail emits exact half-width ASCII in Chinese mode (both idle & pre-edit),
        //    never fullwidth Chinese punctuation (。：、（）》) and never candidate paging (-/=) or syllable split (')
        val trickySymbols =
            listOf(".", ":", "\\", "(", ")", ">", "-", "=", "'", "\"", "`", "|", "~", "@", "$", "*", "&", "[", "]", "{", "}", "_")
        for (sym in trickySymbols) {
            tap(symbolMap.getValue(sym))
        }
        assertEquals(trickySymbols.joinToString(""), sink.takeString())

        // Mid-pre-edit check for '.', '=', and '\'' specifically
        for (sym in listOf(".", "=", "'")) {
            tap(t9Key9)
            tap(t9Key4)
            assertEquals("子", latestSnap.highlightedCandidate?.text)
            tap(symbolMap.getValue(sym))
            assertFalse(latestSnap.hasPreEdit)
            assertEquals("子$sym", sink.takeString())
        }

        // 4. Quanpin 10x6 Chinese mode: typing "mulu" + Side Rail '/' commits "目录/" WITHOUT '/@' bypass,
        //    whereas line-start Side Rail '/' triggers '/command' and post-space '@' triggers '@Main.kt:42'
        preferredScheme = LiteSchemaMode.QUANPIN
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()
        for (ch in "mulu") {
            tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertEquals("目录", latestSnap.highlightedCandidate?.text)
        tap(symbolMap.getValue("/"))
        assertEquals("全拼", latestMods.chineseBadge)
        for (ch in "mulu") {
            tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue("Letters after mid-sentence Side Rail '/' must compose Chinese Pinyin", latestSnap.hasPreEdit)
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("目录/目录", sink.takeString())

        // Line-start Side Rail '/' enters '/@' ASCII command token bypass
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        tap(enterKey)
        sink.takeString()
        tap(symbolMap.getValue("/"))
        assertEquals("/@", latestMods.chineseBadge)
        for (ch in "src") {
            tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertEquals("/src", sink.takeString())
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        sink.takeString()

        // Side Rail '@' + letters + Side Rail '.' + letters + Side Rail ':' + digits keeps '/@' token intact
        tap(symbolMap.getValue("@"))
        for (ch in "Main") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        tap(symbolMap.getValue("."))
        for (ch in "kt") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        tap(symbolMap.getValue(":"))
        for (ch in "42") tap(KeySpec(label = ch.toString(), action = "RAW:$ch"))
        assertEquals("@Main.kt:42", sink.takeString())
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        sink.takeString()

        // 5. Top fixed ESC (stage-1 pre-edit cancel, stage-2 terminal ESC), ^C (immediate on down), bottom ^A, Paste, and Alt+.
        val escKey = topKeys[0]
        val ctrlCKey = topKeys[1]
        assertEquals("CTRL_CHAR:c", ctrlCKey.action)
        assertEquals("CTRL_CHAR:a", bottomKey.action)
        tap(KeySpec(label = "Z", action = "CHAR:z"))
        tap(KeySpec(label = "I", action = "CHAR:i"))
        assertTrue(latestSnap.hasPreEdit)
        tap(escKey)
        assertFalse("Stage 1 Side Rail ESC must cancel pre-edit without sending ESC to terminal", latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())
        tap(escKey)
        assertEquals("\u001B", sink.takeString())

        // ^C on Side Rail has no swipeUpAction, so it dispatches immediately on key-down without deferral
        dispatcher.onKeyDown(ctrlCKey)
        assertArrayEquals(byteArrayOf(0x03), sink.takeBytes())
        dispatcher.onKeyUp(ctrlCKey)
        assertEquals("", sink.takeString())

        // Bottom ^A dispatches Ctrl+A (0x01) directly
        tap(bottomKey)
        assertArrayEquals(byteArrayOf(0x01), sink.takeBytes())

        // Idle paste invokes clipboard callback directly
        tap(pasteKey)
        assertEquals(1, pasteCount)

        // Tapping Paste while Chinese pre-edit is active commits the highlighted candidate BEFORE pasting
        val dispatcherWithPastePayload = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = { sink.sendText("/tmp/demo.txt") },
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        engine.setMode(LiteSchemaMode.T9_PINYIN)
        dispatcherWithPastePayload.syncState()
        for (k in listOf(t9Key6, t9Key8, t9Key5, t9Key8)) {
            dispatcherWithPastePayload.onKeyDown(k)
            dispatcherWithPastePayload.onKeyUp(k)
        }
        assertEquals("目录", latestSnap.highlightedCandidate?.text)
        dispatcherWithPastePayload.onKeyDown(pasteKey)
        dispatcherWithPastePayload.onKeyUp(pasteKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("目录/tmp/demo.txt", sink.takeString())
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()

        // Latching Alt on main deck + tapping '.' on Side Rail emits readline Alt+. (\u001B.)
        tap(KeySpec(label = "Alt", action = "MOD_ALT"))
        tap(symbolMap.getValue("."))
        assertEquals("\u001B.", sink.takeString())
        assertFalse(latestMods.altActive)
    }

    @Test
    fun `TOGGLE_LANG and CYCLE_CN_SCHEME automatically exit Fn layer lock on tap and upward flick`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t950000\n".byteInputStream(Charsets.UTF_8))
        var preferredScheme = LiteSchemaMode.T9_PINYIN
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var swipeUpOn = true
        var toggleSchemeCalls = 0
        var syncInsideCallback = true

        lateinit var dispatcher: DeckKeyActionDispatcher
        dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { preferredScheme },
            swipeUpEnabledProvider = { swipeUpOn },
            onToggleChineseScheme = {
                toggleSchemeCalls++
                preferredScheme = if (preferredScheme == LiteSchemaMode.T9_PINYIN) {
                    LiteSchemaMode.QUANPIN
                } else {
                    LiteSchemaMode.T9_PINYIN
                }
                engine.setMode(preferredScheme)
                if (syncInsideCallback) {
                    dispatcher.syncState()
                }
            },
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        val plainFnKey = KeySpec(label = "Fn", subLabel = "F/符", action = "TOGGLE_FN", style = "layer")
        val langKey = KeySpec(
            label = "中/英",
            subLabel = "全/雙",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME",
            style = "function"
        )
        val directCycleKey = KeySpec(label = "全/雙", action = "CYCLE_CN_SCHEME", style = "function")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. From English + Fn active, tapping 中/英 enters T9 Chinese AND exits Fn layer
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        assertTrue(latestMods.fnLocked)
        tap(langKey)
        assertFalse("Tapping TOGGLE_LANG must reset fnActive", latestMods.fnActive)
        assertFalse("Tapping TOGGLE_LANG must reset fnLocked", latestMods.fnLocked)
        assertTrue(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)

        // 2. From T9 Chinese + Fn active (mergedFn), tapping 中/英 switches to English QWERTY AND exits Fn layer
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        tap(langKey)
        assertFalse("Tapping TOGGLE_LANG from Chinese Fn layer must reset fnActive", latestMods.fnActive)
        assertFalse(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.ENGLISH, latestSnap.mode)

        // 3. Flicking 中/英 upward (CYCLE_CN_SCHEME) while inside Fn layer exits Fn BEFORE/DURING scheme switch
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        flick(langKey)
        assertEquals(1, toggleSchemeCalls)
        assertFalse("Flicking CYCLE_CN_SCHEME must reset fnActive", latestMods.fnActive)
        assertEquals(LiteSchemaMode.QUANPIN, latestSnap.mode)

        // 4. Even if onToggleChineseScheme callback does not invoke syncState(), dispatcher publishes fnActive == false
        syncInsideCallback = false
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        flick(langKey)
        assertEquals(2, toggleSchemeCalls)
        assertFalse(
            "CYCLE_CN_SCHEME must publish fnActive == false even without external syncState()",
            latestMods.fnActive
        )
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)

        // 5. Direct CYCLE_CN_SCHEME primary action and swipeUpEnabled == false TOGGLE_LANG also clear fnActive
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        tap(directCycleKey)
        assertEquals(3, toggleSchemeCalls)
        assertFalse(latestMods.fnActive)

        swipeUpOn = false
        tap(plainFnKey)
        assertTrue(latestMods.fnActive)
        dispatcher.onKeyDown(langKey)
        assertFalse(latestMods.fnActive)
        dispatcher.onKeyUp(langKey)
        assertFalse(latestMods.fnActive)
    }

    @Test
    fun `T9 Fn key with colon swipeUpAction defers primary toggle to tap release and emits fullwidth colon on flick`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("ni hao\t你好\t950000")
            appendLine("ni hao\t泥嚎\t810000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var swipeUpOn = true

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { swipeUpOn },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        val t9FnColonKey = KeySpec(
            label = "Fn",
            subLabel = "123/：",
            action = "TOGGLE_FN",
            swipeUpLabel = "：",
            swipeUpAction = "T9_PUNCT::",
            style = "layer"
        )
        val plainFnKey = KeySpec(label = "Fn", subLabel = "F/符", action = "TOGGLE_FN", style = "layer")
        val key2 =
            KeySpec(
                label = "ABC",
                subLabel = "2",
                action = "T9_DIGIT:2",
                swipeUpLabel = "2",
                swipeUpAction = "T9_LITERAL:2"
            )
        val key4 =
            KeySpec(
                label = "GHI",
                subLabel = "4",
                action = "T9_DIGIT:4",
                swipeUpLabel = "4",
                swipeUpAction = "T9_LITERAL:4"
            )
        val key6 =
            KeySpec(
                label = "MNO",
                subLabel = "6",
                action = "T9_DIGIT:6",
                swipeUpLabel = "6",
                swipeUpAction = "T9_LITERAL:6"
            )

        // 1. Verify defersPrimaryToTapRelease(true/false) contract
        assertTrue(t9FnColonKey.defersPrimaryToTapRelease(swipeUpEnabled = true))
        assertFalse(t9FnColonKey.defersPrimaryToTapRelease(swipeUpEnabled = false))
        assertFalse(plainFnKey.defersPrimaryToTapRelease(swipeUpEnabled = true))

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }

        // 2. Tap on T9 Fn key defers on key-down and toggles Fn on key-up without emitting ':'
        dispatcher.onKeyDown(t9FnColonKey)
        assertFalse("Deferred T9 Fn key must not toggle Fn on frame-0 key-down", latestMods.fnActive)
        dispatcher.onKeyUp(t9FnColonKey)
        assertTrue("Releasing T9 Fn tap must toggle Fn active", latestMods.fnActive)
        assertEquals("", sink.takeString())
        tap(t9FnColonKey)
        assertFalse(latestMods.fnActive)

        // 3. Upward flick while idle emits fullwidth '：' WITHOUT toggling Fn
        flick(t9FnColonKey)
        assertEquals("：", sink.takeString())
        assertFalse("Flicking T9 Fn upward for colon must NOT toggle fnActive", latestMods.fnActive)

        // 4. Upward flick mid-T9 pre-edit ("你好") commits active candidate + '：' ("你好：") with fnActive == false
        for (k in listOf(key6, key4, key4, key2, key6)) tap(k)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        flick(t9FnColonKey)
        assertEquals("你好：", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertFalse(latestMods.fnActive)

        // Highlighting candidate #2 ("泥嚎") then flicking T9 Fn upward commits "泥嚎：" cleanly
        for (k in listOf(key6, key4, key4, key2, key6)) tap(k)
        dispatcher.onTrackpadHorizontal(moveRight = true)
        assertEquals("泥嚎", latestSnap.highlightedCandidate?.text)
        flick(t9FnColonKey)
        assertEquals("泥嚎：", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertFalse(latestMods.fnActive)

        // 5. Cancelled touch does neither (keeps fnActive == false and leaves active pre-edit untouched)
        for (k in listOf(key6, key4, key4, key2, key6)) tap(k)
        dispatcher.onKeyDown(t9FnColonKey)
        dispatcher.onKeyUp(t9FnColonKey, cancelled = true)
        assertFalse(latestMods.fnActive)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals("64426", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())
        dispatcher.clearPreEdit()

        // 6. When swipeUpEnabled == false, T9 Fn fires immediately on key-down with zero double-toggle on key-up
        swipeUpOn = false
        dispatcher.onKeyDown(t9FnColonKey)
        assertTrue("With swipeUpEnabled = false, T9 Fn must toggle immediately on key-down", latestMods.fnActive)
        dispatcher.onKeyUp(t9FnColonKey)
        assertTrue("Releasing T9 Fn with swipeUpEnabled = false must not double-toggle", latestMods.fnActive)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `T9 comma upward flick emits fullwidth semicolon and Side Rail semicolon emits halfwidth ASCII semicolon`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t950000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )
        dispatcher.syncState()

        val t9CommaSemiKey = KeySpec(
            label = "，",
            subLabel = "；",
            action = "T9_PUNCT:,",
            swipeUpLabel = "；",
            swipeUpAction = "T9_PUNCT:;",
            style = "t9_punct"
        )
        val sideRailSemiKey = KeySpec(label = ";", action = "ASCII_SYMBOL:;", style = "alpha")
        val key2 = KeySpec(label = "ABC", action = "T9_DIGIT:2")
        val key4 = KeySpec(label = "GHI", action = "T9_DIGIT:4")
        val key6 = KeySpec(label = "MNO", action = "T9_DIGIT:6")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }

        // Idle tap vs flick on T9 comma/semicolon and tap on Side Rail semicolon
        tap(t9CommaSemiKey)
        assertEquals("，", sink.takeString())
        flick(t9CommaSemiKey)
        assertEquals("；", sink.takeString())
        tap(sideRailSemiKey)
        assertArrayEquals(byteArrayOf(';'.code.toByte()), sink.takeBytes())

        // Mid-pre-edit ("你好"): T9 comma upward flick -> "你好；" (no transient '，' or backspace)
        for (k in listOf(key6, key4, key4, key2, key6)) tap(k)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        flick(t9CommaSemiKey)
        assertArrayEquals("你好；".toByteArray(Charsets.UTF_8), sink.takeBytes())
        assertFalse(latestSnap.hasPreEdit)

        // Mid-pre-edit ("你好"): Side Rail ASCII_SYMBOL:; -> "你好;"
        for (k in listOf(key6, key4, key4, key2, key6)) tap(k)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        tap(sideRailSemiKey)
        assertArrayEquals("你好;".toByteArray(Charsets.UTF_8), sink.takeBytes())
        assertFalse(latestSnap.hasPreEdit)
    }

    @Test
    fun `active multi-page Chinese pre-edit upward flicks on minus equals and trailing apostrophe commit candidate and emit flick symbols`() {
        val sink = FakeSink()
        val dictText = buildString {
            for (i in 1..25) {
                appendLine("shi\t詞$i\t${1000 - i}")
            }
            appendLine("ni\t你\t950000")
            appendLine("mi\t米\t800000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var activeSink: DeckTerminalSink? = sink

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { activeSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        val fnMinusCornerQuote = KeySpec(
            label = "-",
            subLabel = "「",
            action = "RAW:-",
            swipeUpLabel = "「",
            swipeUpAction = "RAW:「"
        )
        val fnEqualsPlusMinus = KeySpec(
            label = "=",
            subLabel = "±",
            action = "RAW:=",
            swipeUpLabel = "±",
            swipeUpAction = "RAW:±"
        )
        val baseMinusDelta = KeySpec(
            label = "-",
            subLabel = "δ",
            action = "RAW:-",
            swipeUpLabel = "δ",
            swipeUpAction = "RAW:δ"
        )
        val baseEqualsTheta = KeySpec(
            label = "=",
            subLabel = "θ",
            action = "RAW:=",
            swipeUpLabel = "θ",
            swipeUpAction = "RAW:θ"
        )
        val fnApostropheColon = KeySpec(
            label = "'",
            subLabel = ":",
            action = "RAW:'",
            swipeUpLabel = ":",
            swipeUpAction = "RAW::"
        )

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }
        fun typeQuanpinShi() {
            for (ch in "shi") {
                tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
            }
            assertEquals(0, latestSnap.candidatePage)
            assertEquals("詞1", latestSnap.highlightedCandidate?.text)
        }

        // 1. QUANPIN multi-page: '=' is deferred so tap advances page 0 -> page 1 on key-up,
        //    while upward flick directly commits page 0 candidate "詞1" + "±" without flipping page
        typeQuanpinShi()
        dispatcher.onKeyDown(fnEqualsPlusMinus)
        assertEquals("Deferred RAW:= must wait until release to flip page", 0, latestSnap.candidatePage)
        dispatcher.onKeySwipeUpAdjust(fnEqualsPlusMinus)
        dispatcher.onKeyUp(fnEqualsPlusMinus)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞1±", sink.takeString())

        // Preserves custom intra-page highlight (e.g. index 2 -> "詞3") on page 0 when '=' is flicked upward
        typeQuanpinShi()
        tap(KeySpec(label = "→", action = "SPECIAL:RIGHT"))
        tap(KeySpec(label = "→", action = "SPECIAL:RIGHT"))
        assertEquals(2, latestSnap.highlightedIndex)
        assertEquals("詞3", latestSnap.highlightedCandidate?.text)
        flick(fnEqualsPlusMinus)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞3±", sink.takeString())

        // Flicking RAW:- -> RAW:「 on page 0 commits "詞1" + "「"
        typeQuanpinShi()
        flick(fnMinusCornerQuote)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞1「", sink.takeString())

        // Base-layer Greek flicks (- -> δ and = -> θ) during multi-page pre-edit also commit page-0 candidate + symbol
        typeQuanpinShi()
        flick(baseMinusDelta)
        assertEquals("詞1δ", sink.takeString())
        typeQuanpinShi()
        flick(baseEqualsTheta)
        assertEquals("詞1θ", sink.takeString())

        // Plain tap on RAW:= and RAW:- still flips candidate pages normally!
        typeQuanpinShi()
        tap(fnEqualsPlusMinus)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals("詞6", latestSnap.highlightedCandidate?.text)
        assertEquals("", sink.takeString())
        tap(fnMinusCornerQuote)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals("詞1", latestSnap.highlightedCandidate?.text)
        assertEquals("", sink.takeString())

        // On page 1 ("詞6"), flicking RAW:- -> RAW:「 commits "詞6" directly without flipping back to page 0
        tap(fnEqualsPlusMinus)
        assertEquals(1, latestSnap.candidatePage)
        dispatcher.onKeyDown(fnMinusCornerQuote)
        assertEquals("Deferred RAW:- must stay on page 1 until release or flick", 1, latestSnap.candidatePage)
        dispatcher.onKeySwipeUpAdjust(fnMinusCornerQuote)
        dispatcher.onKeyUp(fnMinusCornerQuote)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞6「", sink.takeString())

        // 2. XIAOHE_SHUANGPIN ("ui" == "shi"): multi-page '=' -> '±' and '-' -> '「' work identically
        engine.setMode(LiteSchemaMode.XIAOHE_SHUANGPIN)
        dispatcher.syncState()
        tap(KeySpec(label = "U", action = "CHAR:u"))
        tap(KeySpec(label = "I", action = "CHAR:i"))
        assertEquals(0, latestSnap.candidatePage)
        assertEquals("詞1", latestSnap.highlightedCandidate?.text)
        flick(fnEqualsPlusMinus)
        assertEquals("詞1±", sink.takeString())

        // 3. T9_PINYIN ("744" == "shi", multi-page): plain tap pages, upward flick on '=' / '-' commits restored page candidate + symbol
        engine.setMode(LiteSchemaMode.T9_PINYIN)
        dispatcher.syncState()
        val t9Key4 = KeySpec(label = "GHI", action = "T9_DIGIT:4")
        val t9Key6 = KeySpec(label = "MNO", action = "T9_DIGIT:6")
        val t9Key7 = KeySpec(label = "PQRS", action = "T9_DIGIT:7")
        val t9Key1Sep = KeySpec(label = "分词", action = "T9_KEY_1", swipeUpAction = "T9_LITERAL:1")

        fun typeT9Shi() {
            tap(t9Key7)
            tap(t9Key4)
            tap(t9Key4)
            assertEquals("744", latestSnap.rawBuffer)
            assertEquals(0, latestSnap.candidatePage)
            assertEquals("詞1", latestSnap.highlightedCandidate?.text)
        }

        typeT9Shi()
        dispatcher.onKeyDown(fnEqualsPlusMinus)
        assertEquals(0, latestSnap.candidatePage)
        dispatcher.onKeySwipeUpAdjust(fnEqualsPlusMinus)
        dispatcher.onKeyUp(fnEqualsPlusMinus)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞1±", sink.takeString())

        typeT9Shi()
        tap(fnEqualsPlusMinus)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals("詞6", latestSnap.highlightedCandidate?.text)
        flick(fnMinusCornerQuote)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞6「", sink.takeString())

        // 4. T9_PINYIN rawBuffer ending with "'" ("64'") followed by upward flick RAW:' -> RAW:: emits "你："
        tap(t9Key6)
        tap(t9Key4)
        tap(t9Key1Sep)
        assertEquals("64'", latestSnap.rawBuffer)
        assertEquals("你", latestSnap.highlightedCandidate?.text)
        flick(fnApostropheColon)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("你：", sink.takeString())

        // Also verify CHAR: replacement on trailing "'" ("64'") never deletes valid T9 digit '4' via onReplaceLastCharacter
        val apostropheCharFlick = KeySpec(
            label = "'",
            subLabel = "A",
            action = "RAW:'",
            swipeUpLabel = "A",
            swipeUpAction = "CHAR:A"
        )
        tap(t9Key6)
        tap(t9Key4)
        tap(t9Key1Sep)
        assertEquals("64'", latestSnap.rawBuffer)
        flick(apostropheCharFlick)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("你A", sink.takeString())

        // Lowercase CHAR:a on trailing "'" ("64'") appends mapped T9 digit '2' ("64'2") without prematurely committing "你" or deleting '4'
        val apostropheLowerCharFlick = KeySpec(
            label = "'",
            subLabel = "a",
            action = "RAW:'",
            swipeUpLabel = "a",
            swipeUpAction = "CHAR:a"
        )
        tap(t9Key6)
        tap(t9Key4)
        tap(t9Key1Sep)
        assertEquals("64'", latestSnap.rawBuffer)
        flick(apostropheLowerCharFlick)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals("64'2", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())
        dispatcher.clearPreEdit()

        // 5. Non-committing & edge-case swipeUpActions on RAW:= / RAW:- in multi-page Quanpin pre-edit:
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()

        // 5a. RAW:= -> SPECIAL:ESCAPE triggers Stage-1 ESC pre-edit cancel (0 committed text, 0 ESC bytes, stays in Chinese mode)
        val eqEscFlick = KeySpec(
            label = "=",
            subLabel = "ESC",
            action = "RAW:=",
            swipeUpLabel = "ESC",
            swipeUpAction = "SPECIAL:ESCAPE"
        )
        typeQuanpinShi()
        flick(eqEscFlick)
        assertFalse("RAW:= -> SPECIAL:ESCAPE must cancel active pre-edit", latestSnap.hasPreEdit)
        assertTrue("Stage-1 ESC flick must keep Chinese mode active", latestMods.isChineseMode)
        assertEquals("Stage-1 ESC flick must neither commit candidate nor leak ESC to PTY", "", sink.takeString())

        // 5b. RAW:- -> CTRL_CHAR:c discards pre-edit without committing "詞1" and sends pure 0x03 (SIGINT)
        val minusCtrlCFlick = KeySpec(
            label = "-",
            subLabel = "^C",
            action = "RAW:-",
            swipeUpLabel = "^C",
            swipeUpAction = "CTRL_CHAR:c"
        )
        typeQuanpinShi()
        tap(fnEqualsPlusMinus)
        assertEquals(1, latestSnap.candidatePage)
        flick(minusCtrlCFlick)
        assertFalse(latestSnap.hasPreEdit)
        assertFalse("CTRL_CHAR:c flick must switch to English", latestMods.isChineseMode)
        assertArrayEquals(byteArrayOf(0x03), sink.takeBytes())

        // 5c. Surrogate-pair multi-UTF16 RAW: symbol and literal RAW:0..9 upward flicks in Quanpin still commit restored candidate first
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()
        val eqSurrogateFlick = KeySpec(
            label = "=",
            subLabel = "😀",
            action = "RAW:=",
            swipeUpLabel = "😀",
            swipeUpAction = "RAW:😀"
        )
        typeQuanpinShi()
        flick(eqSurrogateFlick)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞1😀", sink.takeString())

        val eqDigitFlick = KeySpec(
            label = "=",
            subLabel = "1",
            action = "RAW:=",
            swipeUpLabel = "1",
            swipeUpAction = "RAW:1"
        )
        typeQuanpinShi()
        flick(eqDigitFlick)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("詞11", sink.takeString())

        // 5d. When activeSinkProvider returns null, flicking RAW:= restores page 0 without wiping active pre-edit
        typeQuanpinShi()
        activeSink = null
        flick(fnEqualsPlusMinus)
        assertTrue("Null sink must not wipe active pre-edit on upward flick", latestSnap.hasPreEdit)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals("詞1", latestSnap.highlightedCandidate?.text)
    }

    @Test
    fun `injectExternalPaste resets at and slash ASCII token bypass and clears preEdit`() {
        val sinkTabA = FakeSink()
        val sinkTabB = FakeSink()
        var currentSink: DeckTerminalSink = sinkTabA
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = engine.snapshot
        var latestMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { currentSink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        // Activate ASCII pass-through via `@` in Chinese mode (simulating mentioning a file before sketch upload)
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        assertEquals("@", sinkTabA.takeString())
        assertEquals("/@", latestMods.chineseBadge)

        dispatcher.injectExternalPaste(sinkTabA, "/tmp/duoshell_1000/sketch_01.png ")
        assertEquals("/tmp/duoshell_1000/sketch_01.png ", sinkTabA.takeString())
        assertEquals("全拼", latestMods.chineseBadge)
        assertFalse(latestSnap.hasPreEdit)

        // Subsequent letters must open Chinese pre-edit instead of passing through as ASCII
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sinkTabA.takeString())

        // Repeat with `/` prefix at line start + open pre-edit cleared cleanly
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sinkTabA.takeString()
        dispatcher.onKeyDown(KeySpec(label = "/", action = "RAW:/"))
        assertEquals("/", sinkTabA.takeString())
        assertEquals("/@", latestMods.chineseBadge)

        dispatcher.injectExternalPaste(sinkTabA, "/tmp/duoshell_1000/sketch_02.png ")
        assertEquals("/tmp/duoshell_1000/sketch_02.png ", sinkTabA.takeString())
        assertEquals("全拼", latestMods.chineseBadge)

        // Switch active tab to Tab B and start typing Chinese pre-edit; background upload finishing
        // on Tab A must inject ONLY into Tab A without wiping Tab B's pre-edit or IME state.
        currentSink = sinkTabB
        dispatcher.onActiveSessionChanged()
        for (ch in "nihao") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)

        dispatcher.injectExternalPaste(sinkTabA, "/tmp/duoshell_1000/sketch_tabA_bg.png ")
        assertEquals("/tmp/duoshell_1000/sketch_tabA_bg.png ", sinkTabA.takeString())
        assertTrue("Background tab upload must preserve active tab pre-edit", latestSnap.hasPreEdit)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("你好", sinkTabB.takeString())

        // Same isolation when active Tab B has active `@` bypass (after Space)
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        sinkTabB.takeString()
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        assertEquals("@", sinkTabB.takeString())
        assertEquals("/@", latestMods.chineseBadge)
        dispatcher.injectExternalPaste(sinkTabA, "/tmp/duoshell_1000/sketch_tabA_bg2.png ")
        assertEquals("/tmp/duoshell_1000/sketch_tabA_bg2.png ", sinkTabA.takeString())
        assertEquals("Background tab upload must preserve active tab /@ bypass", "/@", latestMods.chineseBadge)
    }

    @Test
    fun `spacebar scrub defers space, cancels cleanly without emitting space, and prevents rollover misfire`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var spaceScrubEnabled = true
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            spacebarScrubEnabledProvider = { spaceScrubEnabled }
        )

        val spaceSpec = KeySpec(label = "SPACE", action = "SPACE", span = 2, repeatable = true)
        val aSpec = KeySpec(label = "A", action = "CHAR:a")
        val t9SpaceSpec = KeySpec(label = "␣", action = "SPACE", swipeUpAction = "T9_LITERAL:0")

        // 1. Defer behavior respects both swipeUpEnabled and spacebarScrubEnabled
        assertFalse(spaceSpec.defersPrimaryToTapRelease(swipeUpEnabled = true, spacebarScrubEnabled = false))
        assertTrue(spaceSpec.defersPrimaryToTapRelease(swipeUpEnabled = false, spacebarScrubEnabled = true))
        assertTrue(t9SpaceSpec.defersPrimaryToTapRelease(swipeUpEnabled = true, spacebarScrubEnabled = false))
        assertTrue(t9SpaceSpec.defersPrimaryToTapRelease(swipeUpEnabled = false, spacebarScrubEnabled = true))

        // 2. Scrubbing SPACE cancels deferred tap, never emits ' ', and moves cursor right/left
        dispatcher.onKeyDown(spaceSpec)
        assertEquals("", sink.takeString())
        assertTrue(dispatcher.cancelPendingDeferredKey(spaceSpec))
        dispatcher.onTrackpadHorizontal(moveRight = false)
        dispatcher.onTrackpadHorizontal(moveRight = true)
        dispatcher.onKeyUp(spaceSpec, cancelled = true)
        assertEquals("\u001B[D\u001B[C", sink.takeString())

        // 3. Normal tap when scrubbed is NOT triggered commits single SPACE on release
        dispatcher.onKeyDown(spaceSpec)
        assertEquals("", sink.takeString())
        dispatcher.onKeyUp(spaceSpec, cancelled = false)
        assertEquals(" ", sink.takeString())

        // 4. Fast-typing rollover: new key down flushes SPACE before 'a', and late scrub cancel returns false
        dispatcher.onKeyDown(spaceSpec)
        dispatcher.onKeyDown(aSpec)
        assertEquals(" a", sink.takeString())
        assertFalse(dispatcher.cancelPendingDeferredKey(spaceSpec))
        dispatcher.onKeyUp(aSpec, cancelled = false)
        dispatcher.onKeyUp(spaceSpec, cancelled = false)
        assertEquals("", sink.takeString())

        // 5. Identity-first removal avoids cancelling wrong duplicate KeySpec
        val copyOne = KeySpec(label = "SPACE", action = "SPACE")
        val copyTwo = KeySpec(label = "SPACE", action = "SPACE")
        dispatcher.onKeyDown(copyOne)
        dispatcher.onKeyDown(copyTwo) // flushes copyOne first -> emits one space!
        assertEquals(" ", sink.takeString())
        assertTrue(dispatcher.cancelPendingDeferredKey(copyTwo))
        assertFalse(dispatcher.cancelPendingDeferredKey(copyTwo))

        // 6. Disabling spacebarScrubEnabled emits SPACE immediately on keyDown
        spaceScrubEnabled = false
        dispatcher.onKeyDown(spaceSpec)
        assertEquals(" ", sink.takeString())
        dispatcher.onKeyUp(spaceSpec, cancelled = false)
        assertEquals("", sink.takeString())

        // 7. Quick shelf text/control/clear helpers clear active pre-edit & /@ bypass before emitting
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        assertEquals("@", sink.takeString())
        assertEquals("/@", latestMods.chineseBadge)

        sink.emulator.processText("\u001B[?2004h")
        dispatcher.injectQuickCommand(sink, "/compact", pressEnter = false)
        assertEquals("\u001B[200~/compact\u001B[201~", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("全拼", latestMods.chineseBadge)

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.injectQuickCommand(sink, "git status", pressEnter = true)
        assertEquals("\u001B[200~git status\u001B[201~\r", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.sendQuickControlBytes(sink, "\u001B[Z".toByteArray(Charsets.US_ASCII))
        assertEquals("\u001B[Z", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        dispatcher.onKeyDown(KeySpec(label = "N", action = "CHAR:n"))
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.clearActiveTerminalScreen()
        assertEquals(1, sink.clearCount)
        assertFalse(latestSnap.hasPreEdit)
    }

    @Test
    fun splitDualSpaceScrubbingAndRolloverIsolatePhysicalPressSessions() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> },
            spacebarScrubEnabledProvider = { true }
        )

        val leftSpace = KeySpec(label = "SPACE", action = "SPACE", span = 2, repeatable = true)
        val rightSpace = KeySpec(label = "SPACE", action = "SPACE", span = 2, repeatable = true)
        assertEquals(leftSpace, rightSpace)

        // 1. Tokenless API compatibility: scrubbed left SPACE cancelled up must not delete pending right SPACE
        dispatcher.onKeyDown(leftSpace)
        assertTrue(dispatcher.cancelPendingDeferredKey(leftSpace))
        dispatcher.onKeyDown(rightSpace)
        dispatcher.onKeyUp(leftSpace, cancelled = true)
        dispatcher.onKeyUp(rightSpace, cancelled = false)
        assertEquals(" ", sink.takeString())

        // 2. Press-token isolation works even when identical KeySpec reference is shared by two touches:
        //    (a) left scrubs, then right presses and releases after left lifts
        val leftToken = Any()
        val rightToken = Any()
        dispatcher.onKeyDown(leftSpace, leftToken)
        assertTrue(dispatcher.cancelPendingDeferredKey(leftSpace, leftToken))
        dispatcher.onTrackpadHorizontal(moveRight = true)
        dispatcher.onKeyDown(leftSpace, rightToken)
        dispatcher.onKeyUp(leftSpace, cancelled = true, pressToken = leftToken)
        dispatcher.onKeyUp(leftSpace, cancelled = false, pressToken = rightToken)
        assertEquals("\u001B[C ", sink.takeString())

        //    (b) left cancels scrub before right presses, no horizontal tick occurs while right is down -> right still emits on release
        val leftTokenB = Any()
        val rightTokenB = Any()
        dispatcher.onKeyDown(leftSpace, leftTokenB)
        assertTrue(dispatcher.cancelPendingDeferredKey(leftSpace, leftTokenB))
        dispatcher.onKeyDown(leftSpace, rightTokenB)
        dispatcher.onKeyUp(leftSpace, cancelled = true, pressToken = leftTokenB)
        assertEquals("", sink.takeString())
        dispatcher.onKeyUp(leftSpace, cancelled = false, pressToken = rightTokenB)
        assertEquals(" ", sink.takeString())

        // 3. Cross-grid rollover flush before late scrub attempt rejects late cancel and preserves right tap
        val t1 = Any()
        val t2 = Any()
        dispatcher.onKeyDown(leftSpace, t1)
        dispatcher.onKeyDown(rightSpace, t2) // flushes leftSpace immediately
        assertEquals(" ", sink.takeString())
        assertFalse(dispatcher.cancelPendingDeferredKey(leftSpace, t1))
        dispatcher.onKeyUp(leftSpace, cancelled = true, pressToken = t1)
        dispatcher.onKeyUp(rightSpace, cancelled = false, pressToken = t2)
        assertEquals(" ", sink.takeString())

        // 4. Cross-grid rollover flush followed by clean left lift does not steal right's pending tap (allowing right to scrub)
        val p1 = Any()
        val p2 = Any()
        dispatcher.onKeyDown(leftSpace, p1)
        dispatcher.onKeyDown(rightSpace, p2)
        assertEquals(" ", sink.takeString())
        dispatcher.onKeyUp(leftSpace, cancelled = false, pressToken = p1)
        assertEquals("", sink.takeString())
        assertTrue(dispatcher.cancelPendingDeferredKey(rightSpace, p2))
        dispatcher.onKeyUp(rightSpace, cancelled = true, pressToken = p2)
        assertEquals("", sink.takeString())

        // 5. Equal swipe-up deferred keys across split wings isolate by pressToken as well
        val leftTab = KeySpec(label = "Tab", action = "SPECIAL:TAB", swipeUpAction = "CLEAR_PREEDIT")
        val rightTab = KeySpec(label = "Tab", action = "SPECIAL:TAB", swipeUpAction = "CLEAR_PREEDIT")
        val tab1 = Any()
        val tab2 = Any()
        dispatcher.onKeyDown(leftTab, tab1)
        dispatcher.onKeyDown(rightTab, tab2) // flushes leftTab
        assertEquals("\t", sink.takeString())
        dispatcher.onKeySwipeUpAdjust(leftTab, tab1) // stale drift on left must not consume rightTab
        dispatcher.onKeyUp(leftTab, cancelled = false, pressToken = tab1)
        dispatcher.onKeyUp(rightTab, cancelled = false, pressToken = tab2)
        assertEquals("\t", sink.takeString())
    }

    @Test
    fun `swapped home colon and top semicolon handle English Vim Shift flicks Chinese punctuation and at-path bypass`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(dict, ChineseConverter(), initialMode = LiteSchemaMode.ENGLISH)
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var nowMs = 3000L
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            clockMs = { nowMs }
        )

        val homeColon = KeySpec(
            label = ":",
            subLabel = ";",
            action = "RAW::",
            swipeUpLabel = ";",
            swipeUpAction = "RAW:;"
        )
        val topSemi = KeySpec(
            label = ";",
            subLabel = "μ",
            action = "RAW:;",
            swipeUpLabel = "μ",
            swipeUpAction = "RAW:μ"
        )
        val shiftKey = KeySpec(label = "Shift", subLabel = "⇧", action = "MOD_SHIFT")
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flick(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeySwipeUpAdjust(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flickRaw(spec: KeySpec): String {
            flick(spec)
            return sink.takeString()
        }
        fun applyBksp(raw: String): String = buildString {
            for (cp in raw.codePoints().toArray()) {
                if (cp == 0x7F && isNotEmpty()) {
                    delete(offsetByCodePoints(length, -1), length)
                } else if (cp != 0x7F) {
                    appendCodePoint(cp)
                }
            }
        }

        // 1. English / Vim mode: direct ':', Shift swap ':'<->';', CapsLock, and upward flicks (ignoring Shift)
        tap(homeColon)
        tap(KeySpec(label = "W", action = "CHAR:w"))
        tap(KeySpec(label = "Q", action = "CHAR:q"))
        assertEquals(":wq", sink.takeString())

        tap(shiftKey)
        tap(homeColon)
        assertEquals(";", sink.takeString())
        assertFalse(latestMods.shiftActive)

        nowMs += 1000L
        tap(shiftKey)
        nowMs += 150L
        tap(shiftKey)
        assertTrue(latestMods.shiftLocked)
        tap(homeColon)
        tap(topSemi)
        assertEquals(";:", sink.takeString())
        flick(homeColon)
        assertEquals(";", applyBksp(sink.takeString()))
        tap(shiftKey)
        assertFalse(latestMods.shiftActive)

        assertEquals(";", flickRaw(homeColon))
        tap(topSemi)
        assertEquals(";", sink.takeString())
        tap(shiftKey)
        tap(topSemi)
        assertEquals(":", sink.takeString())
        assertEquals("μ", flickRaw(topSemi))

        // 2. Chinese mode (Quanpin & Xiaohe): fullwidth ：/；, Shift swap, pre-edit commit + zero-0x7F flick, and /@ bypass
        tap(langKey)
        assertTrue(latestMods.isChineseMode)
        tap(homeColon)
        assertEquals("：", sink.takeString())
        tap(shiftKey)
        tap(homeColon)
        assertEquals("；", sink.takeString())
        assertEquals("；", flickRaw(homeColon))

        tap(topSemi)
        assertEquals("；", sink.takeString())
        tap(shiftKey)
        tap(topSemi)
        assertEquals("：", sink.takeString())
        assertEquals("μ", flickRaw(topSemi))

        for (ch in "nihao") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        tap(homeColon)
        assertEquals("你好：", sink.takeString())
        for (ch in "nihao") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        flick(homeColon)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("你好；", applyBksp(sink.takeString()))

        engine.setMode(LiteSchemaMode.XIAOHE_SHUANGPIN)
        dispatcher.syncState()
        tap(homeColon)
        assertEquals("：", sink.takeString())
        tap(shiftKey)
        tap(homeColon)
        assertEquals("；", sink.takeString())
        engine.setMode(LiteSchemaMode.QUANPIN)
        dispatcher.syncState()

        // 3. Chinese `/@` bypass: ':' tap keeps bypass alive; flick ';' or Shift+':' exits bypass
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        tap(enterKey)
        sink.takeString()
        tap(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "file") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        tap(homeColon)
        assertEquals("/@", latestMods.chineseBadge)
        for (ch in "42") tap(KeySpec(label = ch.toString(), action = "RAW:$ch"))
        assertEquals("@file:42", sink.takeString())
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("全拼", latestMods.chineseBadge)
        sink.takeString()

        tap(enterKey)
        sink.takeString()
        tap(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "file") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        flick(homeColon)
        assertEquals("全拼", latestMods.chineseBadge)
        assertEquals("@file；", applyBksp(sink.takeString()))

        tap(enterKey)
        sink.takeString()
        tap(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "file") tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        tap(shiftKey)
        tap(homeColon)
        assertEquals("全拼", latestMods.chineseBadge)
        assertEquals("@file；", sink.takeString())
    }

    @Test
    fun `progressive T9 syllable locking and unlockImeSyllablesFrom step back cleanly across dispatcher`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("fang an\t方案\t960000")
            appendLine("dan gao\t蛋糕\t940000")
            appendLine("dan\t但\t880000")
            appendLine("gao\t高\t870000")
            appendLine("fang\t方\t890000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )
        dispatcher.syncState()

        val grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val key2 = grid[0][2]
        val key3 = grid[0][3]
        val key4 = grid[1][1]
        val key6 = grid[1][3]
        val keyBksp = grid[0][4]
        val keySpace = grid[3][2]
        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        for (k in listOf(key3, key2, key6, key4, key2, key6)) {
            tap(k)
        }
        assertTrue(latestSnap.lockedT9Syllables.isEmpty())
        assertTrue("dan" in latestSnap.t9SyllableOptions)
        assertTrue("fang" in latestSnap.t9SyllableOptions)

        assertTrue(dispatcher.selectImeSyllableFilter("dan"))
        assertEquals(listOf("dan"), latestSnap.lockedT9Syllables)
        assertFalse("fang" in latestSnap.t9SyllableOptions)
        assertTrue("gao" in latestSnap.t9SyllableOptions)
        assertTrue(latestSnap.candidates.any { it.text == "蛋糕" })

        assertTrue(dispatcher.selectImeSyllableFilter("gao"))
        assertEquals(listOf("dan", "gao"), latestSnap.lockedT9Syllables)
        assertEquals("dan'gao", latestSnap.formattedPreEdit)
        assertEquals("蛋糕", latestSnap.highlightedCandidate?.text)

        assertTrue(dispatcher.unlockImeSyllablesFrom(1))
        assertEquals(listOf("dan"), latestSnap.lockedT9Syllables)
        assertTrue("gao" in latestSnap.t9SyllableOptions)

        assertTrue(dispatcher.unlockImeSyllablesFrom(0))
        assertTrue(latestSnap.lockedT9Syllables.isEmpty())
        assertTrue("fang" in latestSnap.t9SyllableOptions)

        assertTrue(dispatcher.selectImeSyllableFilter("dan"))
        assertTrue(dispatcher.selectImeSyllableFilter("gao"))
        tap(keyBksp)
        assertEquals("32642", latestSnap.rawBuffer)
        assertEquals(listOf("dan"), latestSnap.lockedT9Syllables)

        tap(key6)
        assertTrue(dispatcher.selectImeSyllableFilter("gao"))
        tap(keySpace)
        assertEquals("蛋糕", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
    }

    private fun buildSampleEnglishLexicon(): EnglishLexicon {
        val tsv = buildString {
            appendLine("the\t1000000")
            appendLine("there\t450000")
            appendLine("these\t320000")
            appendLine("then\t280000")
            appendLine("and\t900000")
            appendLine("that\t750000")
            appendLine("with\t680000")
            appendLine("what\t620000")
            appendLine("this\t600000")
            appendLine("python\t180000")
            appendLine("docker\t160000")
            appendLine("git\t300000")
            appendLine("commit\t210000")
            appendLine("status\t190000")
            appendLine("did\t250000")
            appendLine("add\t240000")
        }
        return EnglishLexicon.fromStream(tsv.byteInputStream(Charsets.UTF_8))
    }

    @Test
    fun `english shadow tracking keycap preview suggestion tap and optional autocorrect with backspace undo`() {
        val sink = FakeSink(echoToEmulator = true)
        sink.emulator.processText("xxb@host:~$ ")
        val cnDict = PinyinDictionary.fromStream("ni\t你\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = cnDict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH
        )
        val lexicon = buildSampleEnglishLexicon()
        var bubbleEnabled = true
        var autocorrectEnabled = false
        var latestBubble = EnglishBubbleUiState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> },
            spacebarScrubEnabledProvider = { true }
        ).apply {
            englishLexiconProvider = { lexicon }
            englishKeyBubbleEnabledProvider = { bubbleEnabled }
            englishAutocorrectEnabledProvider = { autocorrectEnabled }
            isHiddenPromptActiveProvider = { false }
            onEnglishBubbleStateChanged = { latestBubble = it }
        }

        fun key(ch: Char) = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
        val spaceKey = KeySpec(label = "SPACE", action = "SPACE", repeatable = true)
        val bkspKey = KeySpec(label = "⌫", action = "BACKSPACE", repeatable = true)

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. Zero-latency PTY passthrough + rapid-typing letter streak accumulation
        dispatcher.onKeyDown(key('t'))
        assertEquals("t", sink.takeString())
        assertEquals("t", latestBubble.keycapPreview)
        assertEquals("t", latestBubble.shadowWord)
        dispatcher.onKeyUp(key('t'))

        tap(key('e'))
        assertEquals("e", sink.takeString())
        tap(key('h'))
        assertEquals("h", sink.takeString())
        assertEquals("teh", latestBubble.keycapPreview)
        assertEquals("teh", latestBubble.shadowWord)

        // 2. Default autocorrectEnabled = false NEVER rewrites on Space; Space clears streak
        tap(spaceKey)
        assertEquals(" ", sink.takeString())
        assertEquals("", latestBubble.keycapPreview)
        assertEquals("", latestBubble.shadowWord)
        assertFalse(latestBubble.isVisible)
        assertEquals("xxb@host:~$ teh", sink.emulator.textBeforeCursorOnCurrentLine().trimEnd())

        // 3. Enabling autocorrect rewrites 'teh' on Space, and immediate Backspace restores 'teh'
        autocorrectEnabled = true
        for (c in "teh") tap(key(c))
        assertEquals("teh", sink.takeString())
        tap(spaceKey)
        assertEquals("\u007F\u007F\u007Fthe ", sink.takeString())
        assertEquals("xxb@host:~$ teh the", sink.emulator.textBeforeCursorOnCurrentLine().trimEnd())

        // Backspace undoes autocorrect back to original 'teh' (suppressing duplicate rewrite on next Space)
        tap(bkspKey)
        assertEquals("\u007F\u007F\u007F\u007Fteh", sink.takeString())
        assertEquals("teh", latestBubble.shadowWord)
        tap(spaceKey)
        assertEquals(" ", sink.takeString())

        // 5. Punctuation delimiter autocorrect (',') also works when enabled, and bubble toggle hides UI
        for (c in "adn") tap(key(c))
        sink.takeString()
        tap(KeySpec(label = ",", action = "CHAR:,"))
        assertEquals("\u007F\u007F\u007Fand,", sink.takeString())

        bubbleEnabled = false
        dispatcher.syncState()
        for (c in "the") tap(key(c))
        sink.takeString()
        assertFalse(latestBubble.isVisible)
    }

    @Test
    fun `english terminal guardrails protect passwords modifiers cli tokens vim tui and cursor desyncs`() {
        var sink = FakeSink(echoToEmulator = true)
        sink.emulator.processText("xxb@host:~$ ")
        val lexicon = buildSampleEnglishLexicon()
        var hiddenPrompt = false
        var latestBubble = EnglishBubbleUiState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> },
            spacebarScrubEnabledProvider = { true }
        ).apply {
            englishLexiconProvider = { lexicon }
            englishKeyBubbleEnabledProvider = { true }
            englishAutocorrectEnabledProvider = { true }
            isHiddenPromptActiveProvider = { hiddenPrompt }
            onEnglishBubbleStateChanged = { latestBubble = it }
        }

        fun key(ch: Char, swipeUp: String = "") = KeySpec(
            label = ch.uppercase(),
            action = "CHAR:$ch",
            swipeUpAction = swipeUp
        )
        val spaceKey = KeySpec(label = "SPACE", action = "SPACE", repeatable = true)
        val ctrlKey = KeySpec(label = "Ctrl", action = "MOD_CTRL")
        val altKey = KeySpec(label = "Alt", action = "MOD_ALT")
        val superKey = KeySpec(label = "Win", action = "MOD_SUPER")
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        val leftKey = KeySpec(label = "←", action = "SPECIAL:LEFT")
        val escKey = KeySpec(label = "ESC", action = "SPECIAL:ESCAPE")
        val tabKey = KeySpec(label = "Tab", action = "SPECIAL:TAB")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. Explicit hidden prompt suppresses capture, bubble, and autocorrect completely
        hiddenPrompt = true
        for (c in "teh") tap(key(c))
        assertEquals("teh", sink.takeString())
        assertEquals("", latestBubble.shadowWord)
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        tap(spaceKey)
        assertEquals(" ", sink.takeString())
        hiddenPrompt = false

        // Remote sudo password prompt heuristic suppresses capture until Enter even when echo is off
        sink.emulator.processText("\r\n[sudo] password for xxb: ")
        sink.echoToEmulator = false
        for (c in "teh") tap(key(c))
        assertEquals("teh", sink.takeString())
        assertFalse(latestBubble.isVisible)
        tap(spaceKey)
        assertEquals(" ", sink.takeString())
        tap(enterKey)
        sink.takeString()
        sink.echoToEmulator = true
        sink.emulator.processText("\r\nxxb@host:~$ ")

        // 2. Modifiers (Ctrl/Alt/Super) and special keys (arrows/Esc/Tab) clear shadow with zero delay
        for (c in "teh") tap(key(c))
        assertEquals("teh", latestBubble.shadowWord)
        tap(ctrlKey)
        tap(key('c'))
        assertEquals("teh\u0003", sink.takeString())
        assertEquals("", latestBubble.shadowWord)

        for (c in "teh") tap(key(c))
        tap(altKey)
        tap(key('f'))
        assertEquals("teh\u001Bf", sink.takeString())
        assertEquals("", latestBubble.shadowWord)

        for (c in "teh") tap(key(c))
        tap(superKey)
        tap(key('a'))
        assertEquals("teh\u001B[97;9u", sink.takeString())
        assertEquals("", latestBubble.shadowWord)

        for (spec in listOf(leftKey, escKey, tabKey)) {
            for (c in "teh") tap(key(c))
            assertEquals("teh", latestBubble.shadowWord)
            tap(spec)
            sink.takeString()
            assertEquals("", latestBubble.shadowWord)
        }

        // 3. CLI flags, paths, snake_case, digits, and CamelCase/uppercase tokens stay completely exempt
        val exemptInputs = listOf("-rf", "--version", "./app/src", "foo.kt", "foo_bar", "sha256", "SSH")
        for (token in exemptInputs) {
            sink.emulator.processText("\r\nxxb@host:~$ ")
            for (ch in token) {
                tap(KeySpec(label = ch.toString(), action = "RAW:$ch"))
            }
            tap(spaceKey)
            assertEquals("$token ", sink.takeString())
        }
        // SideRail ASCII_SYMBOL:'-' + CHAR:r + CHAR:f is also exempt
        tap(KeySpec(label = "-", action = "ASCII_SYMBOL:-"))
        tap(key('r'))
        tap(key('f'))
        tap(spaceKey)
        assertEquals("-rf ", sink.takeString())

        // 4. Vim / alternate-screen TUI (\x1b[?1049h) blocks word capture and autocorrect
        //    while still rendering the rapid-typing letter streak safely
        sink.emulator.processText("\u001B[?1049h")
        assertTrue(sink.emulator.isAlternateScreenActive)
        tap(key('d'))
        tap(key('d'))
        assertEquals("dd", sink.takeString())
        assertEquals("", latestBubble.shadowWord)
        assertEquals("dd", latestBubble.keycapPreview)
        tap(spaceKey)
        assertEquals(" ", sink.takeString())
        assertEquals("", latestBubble.keycapPreview)
        sink.emulator.processText("\u001B[?1049l")
        sink.emulator.processText("\r\nxxb@host:~$ ")

        // 5a. Rendered-buffer mismatch guard aborts replacement when remote line diverges (e.g. non-echoing REPL)
        sink.echoToEmulator = false
        sink.emulator.processText("\r\n> ")
        for (c in "teh") tap(key(c))
        assertEquals("teh", sink.takeString())
        tap(spaceKey)
        assertEquals("Space sends plain space without backspaces on mismatch", " ", sink.takeString())

        // 5b. Swipe-up adjustment syncs shadow tracker cleanly
        sink.echoToEmulator = true
        sink.emulator.processText("\r\nxxb@host:~$ ")
        tap(key('t'))
        tap(key('e'))
        val gWithPlus = key('g', swipeUp = "RAW:+")
        dispatcher.onKeyDown(gWithPlus)
        assertEquals(
            "Deferred flick-bearing English key must not emit primary 'g' on key-down",
            "te",
            sink.takeString()
        )
        dispatcher.onKeySwipeUpAdjust(gWithPlus)
        dispatcher.onKeyUp(gWithPlus)
        assertEquals("+", sink.takeString())
        assertEquals("te+", latestBubble.shadowWord)
        assertEquals("", latestBubble.keycapPreview)
        tap(spaceKey)
        assertEquals(" ", sink.takeString())

        // 5c. Trackpad horizontal scrub & spacebar scrub cancel clear shadow cleanly
        for (c in "teh") tap(key(c))
        assertEquals("teh", latestBubble.shadowWord)
        dispatcher.onKeyDown(spaceKey)
        assertTrue(dispatcher.cancelPendingDeferredKey(spaceKey))
        dispatcher.onTrackpadHorizontal(moveRight = false)
        dispatcher.onKeyUp(spaceKey, cancelled = true)
        assertEquals("teh\u001B[D", sink.takeString())
        assertEquals("", latestBubble.shadowWord)

        // 5d. Active session switch resets English shadow & bubble cleanly
        for (c in "teh") tap(key(c))
        assertEquals("teh", latestBubble.shadowWord)
        sink = FakeSink(echoToEmulator = true)
        dispatcher.onActiveSessionChanged()
        assertEquals("", latestBubble.shadowWord)
        assertFalse(latestBubble.isVisible)

        // 5e. Filename period tokens (teh.txt) stay exempt and never autocorrect to the.txt
        sink.emulator.processText("xxb@host:~$ ")
        for (c in "teh") tap(key(c))
        tap(key('.'))
        for (c in "txt") tap(key(c))
        tap(spaceKey)
        assertEquals("teh.txt ", sink.takeString())
        assertEquals("xxb@host:~$ teh.txt ", sink.emulator.textBeforeCursorOnCurrentLine())

        // 5f. Boundary autocorrect rolls back original word cleanly on comma -> '<' upward flick
        for (c in "teh") tap(key(c))
        val commaWithLt = key(',', swipeUp = "RAW:<")
        dispatcher.onKeyDown(commaWithLt)
        dispatcher.onKeySwipeUpAdjust(commaWithLt)
        dispatcher.onKeyUp(commaWithLt)
        assertTrue(sink.emulator.textBeforeCursorOnCurrentLine().endsWith("teh<"))
        assertEquals("teh<", latestBubble.shadowWord)
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        sink.takeString()
        tap(spaceKey)
        assertEquals(" ", sink.takeString())

        // 5g. Unrecognized non-echoing secret prompt (Token: ) hides streak bubble;
        //     normal shell prompt shows rapid-typing letter streak immediately even before async echo;
        //     shell `echo password:` is never tainted; and new PTY prompt clears prior password taint.
        sink.emulator.processText("\r\nToken: ")
        sink.echoToEmulator = false
        for (c in "teh") tap(key(c))
        tap(KeySpec(label = "\"", action = "ASCII_SYMBOL:\"", swipeUpAction = "ASCII_SYMBOL:'"))
        assertFalse("Secret Token prompt must never expose streak previews", latestBubble.isVisible)
        assertEquals("", latestBubble.keycapPreview)
        assertEquals("", latestBubble.shadowWord)
        tap(spaceKey)
        assertEquals("teh\" ", sink.takeString())

        sink.emulator.processText("\r\n% ")
        sink.echoToEmulator = false
        for (c in "echo") tap(key(c))
        assertFalse("Un-echoed chars must wait for echo confirmation", latestBubble.isVisible)
        assertEquals("", latestBubble.keycapPreview)
        sink.emulator.processText("echo")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        assertEquals("echo", latestBubble.shadowWord)
        assertEquals("echo", latestBubble.keycapPreview)
        tap(spaceKey)
        sink.emulator.processText(" ")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        sink.echoToEmulator = true
        for (c in "password") tap(key(c))
        tap(KeySpec(label = ":", action = "RAW::"))
        tap(spaceKey)
        for (c in "teh") tap(key(c))
        assertEquals("teh", latestBubble.shadowWord)
        assertEquals("teh", latestBubble.keycapPreview)
        sink.takeString()
        tap(spaceKey)
        assertEquals("\u007F\u007F\u007Fthe ", sink.takeString())

        sink.emulator.processText("\r\nPassword: ")
        sink.echoToEmulator = false
        tap(key('t'))
        assertFalse(latestBubble.isVisible)
        sink.emulator.processText("*")
        tap(key('e'))
        assertFalse(latestBubble.isVisible)
        sink.echoToEmulator = true
        sink.emulator.processText("\r\nxxb@host:~$ ")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        for (c in "teh") tap(key(c))
        assertEquals("teh", latestBubble.shadowWord)
        assertEquals("teh", latestBubble.keycapPreview)
        sink.takeString()

        // 5h. Rightmost column with wrapPending=true still verifies word for boundary autocorrect
        val wrapEmu = TerminalEmulator(initialCols = 10, initialRows = 4)
        val wrapSink = object : DeckTerminalSink {
            override val emulator: TerminalEmulator = wrapEmu
            val out = ByteArrayOutputStream()
            override fun sendBytes(bytes: ByteArray) {
                out.write(bytes)
                val decoded = String(bytes, Charsets.UTF_8)
                for (ch in decoded) {
                    if (ch == '\u007F') emulator.processText("\b \b") else emulator.processText(ch.toString())
                }
            }
            override fun clearScreenAndScrollback() = Unit
        }
        sink = FakeSink(echoToEmulator = true)
        val wrapDispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { wrapSink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        ).apply {
            englishLexiconProvider = { lexicon }
            englishKeyBubbleEnabledProvider = { true }
            englishAutocorrectEnabledProvider = { true }
        }
        wrapEmu.processText("ab cd  ") // 7 cols; typing "teh" reaches col 9 with wrapPending=true
        for (c in "teh") {
            val spec = key(c)
            wrapDispatcher.onKeyDown(spec)
            wrapDispatcher.onKeyUp(spec)
        }
        assertEquals(9, wrapEmu.cursorCol)
        assertEquals("ab cd  teh", wrapEmu.textBeforeCursorOnCurrentLine())
        wrapSink.out.reset()
        wrapDispatcher.onKeyDown(spaceKey)
        wrapDispatcher.onKeyUp(spaceKey)
        assertEquals("\u007F\u007F\u007Fthe ", String(wrapSink.out.toByteArray(), Charsets.UTF_8))
    }

    @Test
    fun `english rapid typing letter streak accumulates letters and resets on pause backspace flick and delimiters`() {
        var nowMs = 1_000L
        var sink = FakeSink(echoToEmulator = true)
        sink.emulator.processText("xxb@host:~$ ")
        var hiddenPrompt = false
        var latestBubble = EnglishBubbleUiState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> },
            clockMs = { nowMs },
            spacebarScrubEnabledProvider = { true }
        ).apply {
            englishKeyBubbleEnabledProvider = { true }
            isHiddenPromptActiveProvider = { hiddenPrompt }
            onEnglishBubbleStateChanged = { latestBubble = it }
        }

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun key(ch: Char, swipeUp: String = "") = KeySpec(
            label = ch.uppercase(),
            action = "CHAR:$ch",
            swipeUpAction = swipeUp
        )

        val shiftKey = KeySpec(label = "⇧", action = "MOD_SHIFT")
        val bkspKey = KeySpec(label = "⌫", action = "BACKSPACE", repeatable = true)
        val spaceKey = KeySpec(label = "SPACE", action = "SPACE", repeatable = true)
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        val nlKey = KeySpec(label = "NL", action = "SOFT_NEWLINE")

        // 1. Rapid consecutive letters (including Shift-uppercase) accumulate cleanly
        tap(shiftKey)
        tap(key('g'))
        nowMs += 120L
        tap(key('i'))
        nowMs += 150L
        tap(key('t'))
        nowMs += 200L
        tap(shiftKey)
        tap(key('h'))
        nowMs += 1_400L // within 1500ms timeout
        tap(key('u'))
        tap(key('b'))
        assertEquals("GitHub", latestBubble.keycapPreview)
        assertTrue(latestBubble.isVisible)
        assertEquals("GitHub", sink.takeString())

        // 2. Idle pause > 1500ms resets prior letters cleanly before starting next streak
        nowMs += ENGLISH_STREAK_TIMEOUT_MS + 1L
        tap(key('c'))
        tap(key('l'))
        tap(key('a'))
        tap(key('u'))
        tap(key('d'))
        tap(key('w'))
        assertEquals("claudw", latestBubble.keycapPreview)
        sink.takeString()

        // 3. Backspace within timeout pops trailing typo letter, allowing seamless continuation
        nowMs += 200L
        tap(bkspKey)
        assertEquals("claud", latestBubble.keycapPreview)
        tap(key('e'))
        assertEquals("claude", latestBubble.keycapPreview)
        sink.takeString()

        // Popping all letters hides bubble cleanly
        repeat(6) { tap(bkspKey) }
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        sink.takeString()

        // 4. Upward flick on flick-bearing English letter commits flicked letter cleanly with zero 0x7F
        tap(key('g'))
        tap(key('i'))
        val tWithUpper = key('t', swipeUp = "CHAR:T")
        dispatcher.onKeyDown(tWithUpper)
        assertEquals("gi", latestBubble.keycapPreview)
        dispatcher.onKeySwipeUpAdjust(tWithUpper)
        dispatcher.onKeyUp(tWithUpper)
        assertEquals("giT", latestBubble.keycapPreview)

        val qWithDigit = key('q', swipeUp = "RAW:1")
        dispatcher.onKeyDown(qWithDigit)
        assertEquals("giT", latestBubble.keycapPreview)
        dispatcher.onKeySwipeUpAdjust(qWithDigit)
        dispatcher.onKeyUp(qWithDigit)
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        assertEquals("giT1", sink.takeString())

        // 5. Enter, Soft-Newline, Space, digits, punctuation, symbols, Tab/Esc/arrows, Ctrl break the streak
        val breakers = listOf(
            enterKey,
            nlKey,
            spaceKey,
            KeySpec(label = "5", action = "RAW:5"),
            KeySpec(label = "-", action = "ASCII_SYMBOL:-"),
            KeySpec(label = ".", action = "CHAR:."),
            KeySpec(label = ",", action = "CHAR:,"),
            KeySpec(label = ":", action = "T9_PUNCT::"),
            KeySpec(label = "Tab", action = "SPECIAL:TAB"),
            KeySpec(label = "Esc", action = "SPECIAL:ESCAPE"),
            KeySpec(label = "←", action = "SPECIAL:LEFT")
        )
        for (breaker in breakers) {
            for (c in "ssh") tap(key(c))
            assertEquals("ssh", latestBubble.keycapPreview)
            tap(breaker)
            assertEquals("Breaker ${breaker.action} must clear streak", "", latestBubble.keycapPreview)
            assertFalse(latestBubble.isVisible)
            sink.takeString()
        }

        // Ctrl+C breaks streak too
        for (c in "ssh") tap(key(c))
        assertEquals("ssh", latestBubble.keycapPreview)
        tap(KeySpec(label = "Ctrl", action = "MOD_CTRL"))
        tap(key('c'))
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        sink.takeString()

        // 6. Hidden password prompt never captures or shows letter streak
        hiddenPrompt = true
        for (c in "secret") tap(key(c))
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)
        hiddenPrompt = false
        sink.takeString()

        // 7. Session change clears streak immediately
        for (c in "cargo") tap(key(c))
        assertEquals("cargo", latestBubble.keycapPreview)
        sink = FakeSink(echoToEmulator = false)
        dispatcher.onActiveSessionChanged()
        assertEquals("", latestBubble.keycapPreview)
        assertFalse(latestBubble.isVisible)

        // 8. Async SSH echo confirmation protects unrecognized stty -echo prompts while building streaks on echo
        sink.emulator.processText("Database credential: ")
        sink.echoToEmulator = false
        for (c in "mySecret") tap(key(c))
        assertEquals("", latestBubble.keycapPreview)
        assertFalse("Unrecognized non-echoing prompt must never leak typed keys", latestBubble.isVisible)
        tap(enterKey)
        sink.takeString()

        sink.emulator.processText("\r\nxxb@host:~$ ")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        tap(key('g'))
        nowMs += 100L
        tap(key('i'))
        nowMs += 100L
        tap(key('t'))
        assertFalse("Pending un-echoed keys must wait for remote echo", latestBubble.isVisible)
        sink.emulator.processText("git")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        assertEquals("git", latestBubble.keycapPreview)
        assertTrue(latestBubble.isVisible)

        nowMs += ENGLISH_STREAK_TIMEOUT_MS + 1L
        tap(key('a'))
        tap(key('b'))
        sink.emulator.processText("ab")
        dispatcher.onActiveEmulatorRendered(sink.emulator)
        assertEquals("ab", latestBubble.keycapPreview)
    }

    @Test
    fun `bidirectional down flicks TOGGLE_CN_VARIANT punctuation clear-preedit and Ctrl-U work cleanly with zero 0x7F`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("ni\t你\t950000")
            appendLine("han yu\t汉语\t920000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val conv = ChineseConverter.fromStream("汉\t漢\n语\t語\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = conv,
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var persistedVariant = ChineseVariant.SIMPLIFIED

        lateinit var dispatcher: DeckKeyActionDispatcher
        dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            onToggleChineseVariant = {
                persistedVariant = engine.toggleChineseVariant()
            }
        )
        dispatcher.syncState()

        val langKey = KeySpec(
            label = "中/英",
            subLabel = "全/雙",
            action = "TOGGLE_LANG",
            swipeUpLabel = "全/雙",
            swipeUpAction = "CYCLE_CN_SCHEME",
            swipeDownLabel = "简/繁",
            swipeDownAction = "TOGGLE_CN_VARIANT",
            style = "function"
        )
        val dotKey = KeySpec(
            label = ".",
            subLabel = ">",
            action = "CHAR:.",
            swipeUpLabel = ">",
            swipeUpAction = "RAW:>",
            swipeDownLabel = ".",
            swipeDownAction = "ASCII_SYMBOL:."
        )
        val commaKey = KeySpec(
            label = ",",
            subLabel = "<",
            action = "CHAR:,",
            swipeUpLabel = "<",
            swipeUpAction = "RAW:<",
            swipeDownLabel = ":",
            swipeDownAction = "CHAR::"
        )
        val colonKey = KeySpec(
            label = ":",
            subLabel = ";",
            action = "RAW::",
            swipeUpLabel = ";",
            swipeUpAction = "RAW:;",
            swipeDownLabel = "、",
            swipeDownAction = "RAW:、"
        )
        val bkspKey = KeySpec(
            label = "⌫",
            subLabel = "Del",
            action = "BACKSPACE",
            swipeUpLabel = "Del",
            swipeUpAction = "SPECIAL:DELETE",
            swipeDownLabel = "重输",
            swipeDownAction = "CLEAR_PREEDIT",
            style = "function",
            repeatable = true
        )
        val ctrlAKey = KeySpec(
            label = "^A",
            subLabel = "^E",
            action = "CTRL_CHAR:a",
            swipeUpLabel = "^E",
            swipeUpAction = "CTRL_CHAR:e",
            swipeDownLabel = "^U",
            swipeDownAction = "CTRL_CHAR:u",
            style = "function"
        )
        val fnKey = KeySpec(label = "Fn", action = "TOGGLE_FN", style = "layer")

        fun flickDown(spec: KeySpec) {
            val tok = Any()
            dispatcher.onKeyDown(spec, tok)
            dispatcher.onKeyFlickPreviewChanged(spec, FlickDirection.DOWN, tok)
            dispatcher.onKeyFlick(spec, FlickDirection.DOWN, tok)
            dispatcher.onKeyUp(spec, false, tok)
        }

        // 1. KeySoundSynthesizer slot classification for TOGGLE_CN_VARIANT
        val directVariantSpec = KeySpec(label = "简/繁", action = "TOGGLE_CN_VARIANT", style = "function")
        assertEquals(KeyFeedbackProfile.MODIFIER, KeySoundSynthesizer.classifyKey(directVariantSpec))
        assertEquals(KeySoundSlot.MODIFIER, KeySoundSynthesizer.classifySoundSlot(directVariantSpec))

        // 2. English mode: comma down-flick emits ':', ctrlA down-flick emits 0x15 (^U) with zero ^A
        flickDown(commaKey)
        assertEquals(":", sink.takeString())
        flickDown(ctrlAKey)
        assertArrayEquals(byteArrayOf(0x15), sink.takeBytes())

        // 3. Switch to Chinese mode; flicking 中/英 down from Fn layer toggles Traditional & exits Fn
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)
        assertFalse(latestMods.isTraditionalChinese)
        assertEquals("全拼", latestMods.chineseBadge)

        dispatcher.onKeyDown(fnKey)
        dispatcher.onKeyUp(fnKey)
        assertTrue(latestMods.fnActive)

        flickDown(langKey)
        assertFalse("TOGGLE_CN_VARIANT must exit Fn layer", latestMods.fnActive)
        assertEquals(ChineseVariant.TRADITIONAL, persistedVariant)
        assertEquals(ChineseVariant.TRADITIONAL, latestSnap.variant)
        assertTrue(latestMods.isTraditionalChinese)
        assertEquals("全拼·繁", latestMods.chineseBadge)

        // Traditional output check ("汉语" -> "漢語") + down-flick '.' outputs half-width '.'
        for (ch in "hanyu") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)
        flickDown(dotKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("漢語.", sink.takeString())

        // Toggle back to Simplified
        flickDown(langKey)
        assertEquals(ChineseVariant.SIMPLIFIED, persistedVariant)
        assertFalse(latestMods.isTraditionalChinese)
        assertEquals("全拼", latestMods.chineseBadge)

        // 4. Chinese mode: ',' tap -> '，', ',' down-flick -> '：', ':' down-flick -> '、' (committing pre-edit first!)
        dispatcher.onKeyDown(commaKey)
        dispatcher.onKeyUp(commaKey)
        assertEquals("，", sink.takeString())

        for (ch in "hanyu") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        flickDown(commaKey)
        assertEquals("汉语：", sink.takeString())

        flickDown(colonKey)
        assertEquals("、", sink.takeString())

        for (ch in "hanyu") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        flickDown(colonKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("汉语、", sink.takeString())

        // 5. Chinese `/@` bypass: ',' down-flick keeps half-width ':' and preserves bypass
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        dispatcher.onKeyUp(KeySpec(label = "SPACE", action = "SPACE"))
        sink.takeString()
        dispatcher.onKeyDown(KeySpec(label = "@", action = "RAW:@"))
        dispatcher.onKeyUp(KeySpec(label = "@", action = "RAW:@"))
        for (ch in "foo") {
            val k = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
            dispatcher.onKeyDown(k)
            dispatcher.onKeyUp(k)
        }
        flickDown(commaKey)
        assertEquals("/@", latestMods.chineseBadge)
        for (ch in "12") {
            val k = KeySpec(label = ch.toString(), action = "RAW:$ch")
            dispatcher.onKeyDown(k)
            dispatcher.onKeyUp(k)
        }
        assertEquals("@foo:12", sink.takeString())
        dispatcher.onKeyDown(KeySpec(label = "SPACE", action = "SPACE"))
        dispatcher.onKeyUp(KeySpec(label = "SPACE", action = "SPACE"))
        sink.takeString()

        // 6. Backspace down-flick CLEAR_PREEDIT clears pre-edit without sending 0x7F and consumes one-shot modifiers
        val modShift = KeySpec(label = "Shift", action = "MOD_SHIFT", style = "modifier")
        for (ch in "hanyu") {
            dispatcher.onKeyDown(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(modShift)
        dispatcher.onKeyUp(modShift)
        assertTrue(latestMods.shiftActive)
        flickDown(bkspKey)
        assertFalse(latestSnap.hasPreEdit)
        assertFalse(latestMods.shiftActive)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `queued CLEAR_PREEDIT flick preserves FIFO rollover ordering and exposes asciiBypassActive`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("qi\t起\t1000\nwo\t我\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val keyQ = KeySpec(label = "Q", action = "CHAR:q", swipeUpLabel = "!", swipeUpAction = "RAW:!")
        val keyW = KeySpec(label = "W", action = "CHAR:w", swipeUpLabel = "@", swipeUpAction = "RAW:@")
        val bkspKey = KeySpec(
            label = "⌫",
            action = "BACKSPACE",
            swipeDownLabel = "重输",
            swipeDownAction = "CLEAR_PREEDIT",
            repeatable = true
        )

        // 1. Queued deferred CLEAR_PREEDIT flick on '⌫' flushes FIFO ahead of rolled-over 'w'
        dispatcher.onKeyDown(keyQ)
        dispatcher.onKeyUp(keyQ)
        assertEquals("q", latestSnap.rawBuffer)

        val tBksp = Any()
        val tW = Any()
        dispatcher.onKeyDown(bkspKey, tBksp)
        dispatcher.onKeyFlickPreviewChanged(bkspKey, FlickDirection.DOWN, tBksp)
        dispatcher.onKeyDown(keyW, tW)
        assertEquals("FIFO flush must clear 'q' before appending rolled-over 'w'", "w", latestSnap.rawBuffer)
        dispatcher.onKeyFlick(bkspKey, FlickDirection.DOWN, tBksp)
        dispatcher.onKeyUp(bkspKey, false, tBksp)
        dispatcher.onKeyUp(keyW, false, tW)
        assertEquals("w", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())

        // 2. Non-deferred CLEAR_PREEDIT flick flushed via lastKeyDownLockedFlick also runs FIFO ahead of next key
        val keyQClear = KeySpec(
            label = "Q",
            action = "CHAR:q",
            swipeDownLabel = "重输",
            swipeDownAction = "CLEAR_PREEDIT"
        )
        val tQClear = Any()
        val tW2 = Any()
        dispatcher.onKeyDown(keyQClear, tQClear)
        assertEquals("wq", latestSnap.rawBuffer)
        dispatcher.onKeyFlickPreviewChanged(keyQClear, FlickDirection.DOWN, tQClear)
        dispatcher.onKeyDown(keyW, tW2)
        assertEquals("w", latestSnap.rawBuffer)
        dispatcher.onKeyFlick(keyQClear, FlickDirection.DOWN, tQClear)
        dispatcher.onKeyUp(keyQClear, false, tQClear)
        dispatcher.onKeyUp(keyW, false, tW2)
        assertEquals("w", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())

        // 3. Explicit ModifierIndicatorState.asciiBypassActive mirrors /@ bypass without parsing chineseBadge
        dispatcher.clearPreEdit()
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeString()
        assertFalse(latestMods.asciiBypassActive)
        val slashKey = KeySpec(label = "/", action = "RAW:/")
        val keyA = KeySpec(label = "A", action = "CHAR:a", swipeUpLabel = "~", swipeUpAction = "RAW:~")
        dispatcher.onKeyDown(slashKey)
        dispatcher.onKeyUp(slashKey)
        assertTrue(latestMods.asciiBypassActive)
        assertEquals("/@", latestMods.chineseBadge)

        val tA = Any()
        dispatcher.onKeyDown(keyA, tA)
        dispatcher.onKeyUp(keyA, false, tA)
        assertTrue(latestMods.asciiBypassActive)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("/a", sink.takeString())

        val spaceKey = KeySpec(label = "SPACE", action = "SPACE")
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        assertFalse(latestMods.asciiBypassActive)
        assertEquals(" ", sink.takeString())
    }

    @Test
    fun `release-confirm flicks preserve rollover ordering slide-back cancellation and 0ms Chinese pre-edit`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("qi\t起\t1000\nwo\t我\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val keyQ = KeySpec(label = "Q", subLabel = "!", action = "CHAR:q", swipeUpLabel = "!", swipeUpAction = "RAW:!")
        val keyI = KeySpec(label = "I", subLabel = "*", action = "CHAR:i", swipeUpLabel = "*", swipeUpAction = "RAW:*")
        val keyW = KeySpec(label = "W", subLabel = "@", action = "CHAR:w", swipeUpLabel = "@", swipeUpAction = "RAW:@")
        val keyA = KeySpec(label = "A", subLabel = "~", action = "CHAR:a", swipeUpLabel = "~", swipeUpAction = "RAW:~")

        // 1. English mode: Q is deferred; rolling into W while Q has lockedFlick = UP flushes '!' before W!
        val tQ = Any()
        val tW = Any()
        dispatcher.onKeyDown(keyQ, tQ)
        assertEquals("", sink.takeString())
        dispatcher.onKeyFlickPreviewChanged(keyQ, FlickDirection.UP, tQ)
        dispatcher.onKeyDown(keyW, tW) // flushes Q's locked UP flick ('!')
        assertEquals("!", sink.takeString())
        dispatcher.onKeyFlick(keyQ, FlickDirection.UP, tQ) // already flushed on rollover -> no duplicate!
        dispatcher.onKeyUp(keyQ, false, tQ)
        dispatcher.onKeyUp(keyW, false, tW)
        assertEquals("w", sink.takeString())

        // 2. Slide-back cancellation on deferred English key restores primary tap with zero 0x7F
        val tA = Any()
        dispatcher.onKeyDown(keyA, tA)
        dispatcher.onKeyFlickPreviewChanged(keyA, FlickDirection.UP, tA)
        dispatcher.onKeyFlickPreviewChanged(keyA, null, tA)
        dispatcher.onKeyUp(keyA, false, tA)
        assertEquals("a", sink.takeString())

        // 3. Chinese mode: lowercase CHAR:a..z keeps 0ms frame-0 pre-edit, and cross-grid rollover flushes locked flick
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        assertTrue(latestMods.isChineseMode)

        val tCnQ = Any()
        dispatcher.onKeyDown(keyQ, tCnQ)
        assertEquals("0ms Chinese pre-edit must appear immediately on frame 0", "q", latestSnap.rawBuffer)
        // Slide to UP then back to deadzone before UP -> stays 'q' in pre-edit!
        dispatcher.onKeyFlickPreviewChanged(keyQ, FlickDirection.UP, tCnQ)
        dispatcher.onKeyFlickPreviewChanged(keyQ, null, tCnQ)
        dispatcher.onKeyUp(keyQ, false, tCnQ)
        assertEquals("q", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())

        // Cross-grid/rollover into 'i' while 'q' is held at locked UP flushes 'q's flick ('！') cleanly before 'i'
        dispatcher.clearPreEdit()
        val tCnQ2 = Any()
        val tCnI2 = Any()
        dispatcher.onKeyDown(keyQ, tCnQ2)
        assertEquals("q", latestSnap.rawBuffer)
        dispatcher.onKeyFlickPreviewChanged(keyQ, FlickDirection.UP, tCnQ2)
        dispatcher.onKeyDown(keyI, tCnI2)
        assertEquals("！", sink.takeString())
        assertEquals("i", latestSnap.rawBuffer)
        dispatcher.onKeyFlick(keyQ, FlickDirection.UP, tCnQ2) // already flushed on rollover -> ignored!
        dispatcher.onKeyUp(keyQ, false, tCnQ2)
        dispatcher.onKeyUp(keyI, false, tCnI2)
        assertEquals("i", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())

        // 4. T9 Chinese mode: T9_DIGIT:2 keeps 0ms frame-0 pre-edit and undoes cleanly on upward flick
        dispatcher.clearPreEdit()
        engine.setMode(LiteSchemaMode.T9_PINYIN)
        dispatcher.syncState()
        val t9Key2 = KeySpec(
            label = "ABC",
            subLabel = "2",
            action = "T9_DIGIT:2",
            swipeUpLabel = "2",
            swipeUpAction = "T9_LITERAL:2",
            style = "t9_digit"
        )
        val tT9 = Any()
        dispatcher.onKeyDown(t9Key2, tT9)
        assertEquals("0ms T9 pre-edit must appear immediately on frame 0", "2", latestSnap.rawBuffer)
        dispatcher.onKeyFlickPreviewChanged(t9Key2, FlickDirection.UP, tT9)
        dispatcher.onKeyFlick(t9Key2, FlickDirection.UP, tT9)
        dispatcher.onKeyUp(t9Key2, false, tT9)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("2", sink.takeString())
    }

    @Test
    fun `flick gesture physics deadzone cone inversion and spring back behave deterministically`() {
        val density = 3f
        val deadzone = FlickGesturePhysics.DEADZONE_DP * density // 18px
        val threshold = FlickGesturePhysics.COMMIT_THRESHOLD_DP * density // 66px

        // 1. Inside +-6dp deadzone -> zero progress, no lock
        val dead = FlickGesturePhysics.evaluateMove(
            dxPx = 2f,
            dyPx = -deadzone,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = false,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(0f, dead.visualProgress, 0.001f)
        assertEquals(null, dead.previewDirection)
        assertEquals(null, dead.lockedDirection)

        // 2. Outside cone (horizontal drag) -> rejected
        val diag = FlickGesturePhysics.evaluateMove(
            dxPx = 70f,
            dyPx = -68f,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = false,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(0f, diag.visualProgress, 0.001f)
        assertEquals(null, diag.lockedDirection)

        // 3. Mid-drag preview & lock at 22dp, then slide-back within 6dp cancels lock
        val midUp = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = (deadzone + threshold) * -0.5f,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = false,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(FlickDirection.UP, midUp.previewDirection)
        assertEquals(null, midUp.lockedDirection)
        assertEquals(0.5f, midUp.visualProgress, 0.01f)

        val lockedUp = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = -threshold,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = false,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(FlickDirection.UP, lockedUp.lockedDirection)
        assertEquals(1.0f, lockedUp.visualProgress, 0.001f)
        assertTrue(lockedUp.didNewlyLock)
        assertTrue(lockedUp.flickEverLocked)

        val cancelledBack = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = -deadzone * 0.5f,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = false,
            currentLocked = FlickDirection.UP,
            flickEverLocked = true
        )
        assertEquals(null, cancelledBack.lockedDirection)
        assertEquals(0f, cancelledBack.visualProgress, 0.001f)
        assertTrue(cancelledBack.didUnlockFlick)

        val crossedOpposite = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = threshold * 0.5f,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = false,
            invertDirection = false,
            currentLocked = FlickDirection.UP,
            flickEverLocked = true
        )
        assertEquals(null, crossedOpposite.lockedDirection)
        assertEquals(0f, crossedOpposite.visualProgress, 0.001f)
        assertTrue(crossedOpposite.didUnlockFlick)
        assertTrue(crossedOpposite.flickEverLocked)

        // 4. invertFlickDirection == true: pulling DOWN (+threshold) locks UP with +1.0f visual progress
        val invertedPullDown = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = threshold,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = true,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(FlickDirection.UP, invertedPullDown.lockedDirection)
        assertEquals(1.0f, invertedPullDown.visualProgress, 0.001f)

        val invertedPushUp = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = -threshold,
            deadzonePx = deadzone,
            thresholdPx = threshold,
            hasUpAction = true,
            hasDownAction = true,
            invertDirection = true,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(FlickDirection.DOWN, invertedPushUp.lockedDirection)
        assertEquals(-1.0f, invertedPushUp.visualProgress, 0.001f)

        // 5. FlickSpringBack drains cleanly to 0 in 110ms
        val springs = mutableMapOf(7 to FlickSpringBack(startProgress = 1.0f))
        val progresses = mutableMapOf(7 to 1.0f)
        assertTrue(KeyStrikePulsePhysics.advanceFlickSprings(springs, progresses, 40_000_000L))
        assertTrue((progresses[7] ?: 0f) in 0.01f..0.99f)
        assertTrue(KeyStrikePulsePhysics.advanceFlickSprings(springs, progresses, 40_000_000L))
        assertFalse(KeyStrikePulsePhysics.advanceFlickSprings(springs, progresses, 40_000_000L))
        assertTrue(springs.isEmpty())
        assertTrue(progresses.isEmpty())
    }

    @Test
    fun `backspace suppresses idle CLEAR_PREEDIT down-flick and scales flick thresholds on tall low-DPI keys`() {
        val bkspKey = KeySpec(
            label = "⌫",
            subLabel = "Del",
            action = "BACKSPACE",
            swipeUpLabel = "Del",
            swipeUpAction = "SPECIAL:DELETE",
            swipeDownLabel = "重输",
            swipeDownAction = "CLEAR_PREEDIT",
            style = "function",
            repeatable = true
        )
        assertEquals(
            "",
            bkspKey.effectiveSwipeDownAction(
                isChineseQwertyMode = false,
                chineseSwipeDownEnglishEnabled = true,
                hasChinesePreEdit = false
            )
        )
        assertEquals(
            "",
            bkspKey.effectiveSwipeDownAction(
                isChineseQwertyMode = true,
                chineseSwipeDownEnglishEnabled = true,
                hasChinesePreEdit = false
            )
        )
        assertEquals(
            "CLEAR_PREEDIT",
            bkspKey.effectiveSwipeDownAction(
                isChineseQwertyMode = true,
                chineseSwipeDownEnglishEnabled = true,
                hasChinesePreEdit = true
            )
        )

        // S5 Pro Display 0: density=0.85, keyHeight=106px -> proportional floor prevents 2.7mm hair-trigger flicks.
        val s5BaseDeadzone = FlickGesturePhysics.DEADZONE_DP * 0.85f
        val s5BaseThreshold = FlickGesturePhysics.COMMIT_THRESHOLD_DP * 0.85f
        val s5Deadzone = FlickGesturePhysics.resolveEffectiveDeadzonePx(s5BaseDeadzone, keyHeightPx = 106f)
        val s5Threshold = FlickGesturePhysics.resolveEffectiveThresholdPx(s5BaseThreshold, keyHeightPx = 106f)
        assertEquals(106f * FlickGesturePhysics.KEY_HEIGHT_DEADZONE_RATIO, s5Deadzone, 0.01f)
        assertEquals(106f * FlickGesturePhysics.KEY_HEIGHT_COMMIT_RATIO, s5Threshold, 0.01f)

        val slightSlipUp = FlickGesturePhysics.evaluateMove(
            dxPx = 0f,
            dyPx = -20f,
            deadzonePx = s5Deadzone,
            thresholdPx = s5Threshold,
            hasUpAction = true,
            hasDownAction = false,
            invertDirection = false,
            currentLocked = null,
            flickEverLocked = false
        )
        assertEquals(null, slightSlipUp.lockedDirection)

        // Phone density=3.0, keyHeight=150px -> preserves standard 22dp commit threshold.
        assertEquals(
            66f,
            FlickGesturePhysics.resolveEffectiveThresholdPx(
                baseThresholdPx = FlickGesturePhysics.COMMIT_THRESHOLD_DP * 3f,
                keyHeightPx = 150f
            ),
            0.01f
        )
    }

    @Test
    fun `WeChat 5x4 T9 key_1 slash semantics left-column flicks and centralized sub-panel state transitions work seamlessly`() {
        val sink = FakeSink()
        val dictText = buildString {
            appendLine("ni hao\t你好\t950000")
            appendLine("ni hao\t泥嚎\t810000")
            appendLine("xi an\t西安\t800000")
            appendLine("mu lu\t目录\t920000")
        }
        val dict = PinyinDictionary.fromStream(dictText.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var oneHandedEligible = true

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            oneHandedT9EligibleProvider = { oneHandedEligible }
        )
        dispatcher.syncState()

        val grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val keyComma = grid[0][0]
        val keySlash = grid[0][1]
        val key2 = grid[0][2]
        val key4 = grid[1][1]
        val key5 = grid[1][2]
        val key6 = grid[1][3]
        val key8 = grid[2][2]
        val key9 = grid[2][3]
        val keyPeriod = grid[1][0]
        val keyDunhao = grid[2][0]
        val keyQuotes = grid[1][4]
        val keySymbolOpen = grid[3][0]
        val keyNumberOpen = grid[3][1]
        val keyFn = KeySpec(label = "Fn", action = "TOGGLE_FN", style = "layer")
        val numberGrid = DeckLayoutConfig.buildOneHandedT9NumberGrid()
        val keyNumberReturn = numberGrid[3][1]
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun flickUp(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyFlick(spec, FlickDirection.UP)
            dispatcher.onKeyUp(spec)
        }
        fun flickDown(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyFlick(spec, FlickDirection.DOWN)
            dispatcher.onKeyUp(spec)
        }

        // 1. T9_KEY_1 idle emits half-width '/' WITHOUT triggering /@ bypass, so 2..9 still compose Pinyin
        assertFalse(latestMods.hasChinesePreEdit)
        tap(keySlash)
        assertEquals("/", sink.takeString())
        assertFalse(latestMods.asciiBypassActive)
        tap(key6)
        tap(key8)
        tap(key5)
        tap(key8)
        assertTrue(latestSnap.hasPreEdit)
        assertTrue(latestMods.hasChinesePreEdit)
        assertEquals("目录", latestSnap.highlightedCandidate?.text)

        // Down-flick on T9_KEY_1 commits active candidate first and emits fullwidth '？'
        flickDown(keySlash)
        assertEquals("目录？", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertFalse(latestMods.hasChinesePreEdit)

        // During pre-edit "9426", tapping T9_KEY_1 inserts '\'' -> "94'26" (西安), up-flick emits '1'
        tap(key9)
        tap(key4)
        tap(keySlash)
        tap(key2)
        tap(key6)
        assertEquals("94'26", latestSnap.rawBuffer)
        assertEquals("西安", latestSnap.highlightedCandidate?.text)
        flickUp(keySlash)
        assertEquals("西安1", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // 2. Left symbol column & right quote column flicks commit active pre-edit cleanly
        //    `，` down -> `：`
        flickDown(keyComma)
        assertEquals("：", sink.takeString())

        //    `。` down -> half-width `.` after committing active candidate
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        flickDown(keyPeriod)
        assertEquals("你好.", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        //    `、` tap commits pre-edit + `、`, up -> `@` (no /@ bypass in T9), down -> `-` (no page flip)
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        tap(keyDunhao)
        assertEquals("你好、", sink.takeString())
        flickUp(keyDunhao)
        assertEquals("@", sink.takeString())
        assertFalse(latestMods.asciiBypassActive)
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        flickDown(keyDunhao)
        assertEquals("你好-", sink.takeString())

        //    `"` down -> `` ` `` after committing active candidate
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        flickDown(keyQuotes)
        assertEquals("你好`", sink.takeString())

        // 3. Centralized sub-panel transitions (SYMBOL <-> NUMBER -> NONE via 返回) + symbol emission during pre-edit
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
        tap(keySymbolOpen)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)
        assertEquals(T9SymbolCategory.COMMON, latestMods.t9SymbolCategory)

        dispatcher.selectT9SymbolCategory(T9SymbolCategory.ENGLISH_CLI)
        assertEquals(T9SymbolCategory.ENGLISH_CLI, latestMods.t9SymbolCategory)

        // Emitting symbol during active pre-edit commits highlighted candidate first and stays in SYMBOL panel
        tap(key6)
        tap(key4)
        tap(key4)
        tap(key2)
        tap(key6)
        assertTrue(latestSnap.hasPreEdit)
        tap(KeySpec(label = "【】", action = "ASCII_SYMBOL:【】"))
        assertEquals("你好【】", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)

        // Switch SYMBOL -> NUMBER, emit pure ASCII IP address digits without Pinyin, then 返回 -> NONE
        tap(keyNumberOpen)
        assertEquals(T9SubPanel.NUMBER, latestMods.t9SubPanel)
        tap(numberGrid[0][1]) // '1'
        tap(numberGrid[2][3]) // '9'
        tap(numberGrid[0][2]) // '2'
        tap(numberGrid[3][3]) // '.'
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("192.", sink.takeString())
        tap(keyNumberReturn)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)

        // 4. Auto-resets to NONE on: TOGGLE_LANG, TOGGLE_FN, handMode leaving one-handed T9, and onActiveSessionChanged
        tap(keySymbolOpen)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)
        tap(langKey)
        assertFalse(latestMods.isChineseMode)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
        tap(langKey)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)

        tap(keyNumberOpen)
        assertEquals(T9SubPanel.NUMBER, latestMods.t9SubPanel)
        tap(keyFn)
        assertTrue(latestMods.fnActive)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
        tap(keyFn)
        assertFalse(latestMods.fnActive)

        tap(keySymbolOpen)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)
        oneHandedEligible = false
        dispatcher.syncState()
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
        oneHandedEligible = true
        dispatcher.syncState()

        tap(keyNumberOpen)
        assertEquals(T9SubPanel.NUMBER, latestMods.t9SubPanel)
        dispatcher.onActiveSessionChanged()
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
    }

    @Test
    fun `Shift latch and lock reset cleanly when switching from English to T9_PINYIN and QUANPIN`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t950000\n".byteInputStream(Charsets.UTF_8))
        var preferredScheme = LiteSchemaMode.T9_PINYIN
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var nowMs = 5000L
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { preferredScheme },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            clockMs = { nowMs }
        )
        dispatcher.syncState()

        val shiftKey = KeySpec(label = "Shift", subLabel = "⇧", action = "MOD_SHIFT")
        val ctrlKey = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL")
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        val t9Grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val t9Key2 = t9Grid[0][2]
        val t9Key4 = t9Grid[1][1]
        val t9Key6 = t9Grid[1][3]
        val spaceKey = KeySpec(label = "␣", action = "SPACE")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. Latch Shift in English -> TOGGLE_LANG to T9_PINYIN clears Shift & lastShiftTapMs
        tap(shiftKey)
        assertTrue(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)
        tap(langKey)
        assertTrue(latestMods.isChineseMode)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)
        assertFalse(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)

        for (k in listOf(t9Key6, t9Key4, t9Key4, t9Key2, t9Key6)) {
            tap(k)
        }
        assertEquals("64426", latestSnap.rawBuffer)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        assertEquals("", sink.takeString())
        tap(spaceKey)
        assertEquals("你好", sink.takeString())

        // Returning to English within 100ms and tapping Shift once must latch, NOT lock
        nowMs += 100L
        tap(langKey)
        assertEquals(LiteSchemaMode.ENGLISH, latestSnap.mode)
        nowMs += 50L
        tap(shiftKey)
        assertTrue(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)

        // 2. Lock Shift (double-tap) in English -> TOGGLE_LANG to T9_PINYIN clears lock & preserves frame-0 pre-edit
        nowMs += 100L
        tap(shiftKey)
        assertTrue(latestMods.shiftLocked)
        tap(langKey)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)
        assertFalse(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)

        dispatcher.onKeyDown(t9Key2)
        assertEquals("2", latestSnap.rawBuffer)
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyUp(t9Key2)
        assertEquals("", sink.takeString())
        dispatcher.clearPreEdit()

        // 3. Latch & lock Shift in English -> TOGGLE_LANG to QUANPIN clears modifiers so Pinyin composes normally
        tap(langKey)
        preferredScheme = LiteSchemaMode.QUANPIN
        nowMs += 1000L
        tap(shiftKey)
        nowMs += 100L
        tap(shiftKey)
        assertTrue(latestMods.shiftLocked)
        tap(langKey)
        assertEquals(LiteSchemaMode.QUANPIN, latestSnap.mode)
        assertFalse(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)
        for (ch in "nihao") {
            tap(KeySpec(label = ch.uppercase(), action = "CHAR:$ch"))
        }
        assertEquals("nihao", latestSnap.rawBuffer)
        assertEquals("你好", latestSnap.highlightedCandidate?.text)
        dispatcher.clearPreEdit()

        // 4. Transitioning QUANPIN -> T9_PINYIN via sync/reset clears Shift/Ctrl and sub-panel
        nowMs += 1000L
        tap(shiftKey)
        nowMs += 100L
        tap(shiftKey)
        assertTrue(latestMods.shiftLocked)
        engine.setMode(LiteSchemaMode.T9_PINYIN)
        dispatcher.resetLanguageLayerState()
        assertFalse(latestMods.shiftActive)
        assertFalse(latestMods.shiftLocked)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
        tap(ctrlKey)
        assertTrue(latestMods.ctrlActive)
        engine.setMode(LiteSchemaMode.T9_PINYIN)
        dispatcher.syncState()
        assertFalse(latestMods.ctrlActive)
    }

    @Test
    fun `T9_DIGIT never maps digits to shifted US symbols without Ctrl Alt or Super`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t950000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var nowMs = 1000L
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            clockMs = { nowMs }
        )
        dispatcher.syncState()

        val shiftKey = KeySpec(label = "Shift", subLabel = "⇧", action = "MOD_SHIFT")
        val ctrlKey = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL")

        // Double-tap Shift while already in T9_PINYIN: T9_DIGIT:2..9 still enter pre-edit at frame 0 (never @#$%^&*()
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        nowMs += 100L
        dispatcher.onKeyDown(shiftKey)
        dispatcher.onKeyUp(shiftKey)
        assertTrue(latestMods.shiftLocked)

        for (digit in '2'..'9') {
            val key = KeySpec(
                label = digit.toString(),
                action = "T9_DIGIT:$digit",
                swipeUpLabel = digit.toString(),
                swipeUpAction = "T9_LITERAL:$digit",
                style = "t9_digit"
            )
            dispatcher.onKeyDown(key)
            assertTrue(
                "T9_DIGIT:$digit must stay frame-0 pre-edit without Ctrl/Alt/Super",
                latestSnap.rawBuffer.endsWith(digit)
            )
            dispatcher.onKeyUp(key)
        }
        assertEquals("23456789", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())
        dispatcher.clearPreEdit()

        // Ctrl + T9_DIGIT:2 still honors modified Ctrl+2 chord (0x00)
        dispatcher.onKeyDown(ctrlKey)
        dispatcher.onKeyUp(ctrlKey)
        val key2 = KeySpec(label = "ABC", action = "T9_DIGIT:2", style = "t9_digit")
        dispatcher.onKeyDown(key2)
        dispatcher.onKeyUp(key2)
        assertArrayEquals(byteArrayOf(0x00), sink.takeBytes())
    }

    @Test
    fun `T9 entry resets fnToggled and symbol panel ENGLISH category types a-z and A-Z continuously without closing`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni hao\t你好\t950000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.ENGLISH,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var oneHandedEligible = true
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            oneHandedT9EligibleProvider = { oneHandedEligible }
        )
        dispatcher.syncState()

        val fnKey = KeySpec(label = "Fn", action = "TOGGLE_FN", style = "layer")
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        val grid = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val key2 = grid[0][2]
        val key4 = grid[1][1]
        val key6 = grid[1][3]
        val keySymbolOpen = grid[3][0]
        val keyBack = KeySpec(label = "返回", action = "CLOSE_T9_SUBPANEL", style = "layer")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        // 1. Entering T9_PINYIN from English with Fn active resets fnToggled cleanly
        tap(fnKey)
        assertTrue(latestMods.fnActive)
        tap(langKey)
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)
        assertFalse("Entering T9_PINYIN must reset fnToggled", latestMods.fnActive)

        // Transitioning oneHandedEligible false -> true while in T9_PINYIN also resets fnToggled
        oneHandedEligible = false
        dispatcher.syncState()
        tap(fnKey)
        assertTrue(latestMods.fnActive)
        oneHandedEligible = true
        dispatcher.syncState()
        assertFalse("Becoming eligible for one-handed T9 must reset fnToggled", latestMods.fnActive)

        // 2. Open SYMBOL panel -> select ENGLISH category -> continuous a-z / A-Z typing keeps panel open
        tap(keySymbolOpen)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)
        dispatcher.selectT9SymbolCategory(T9SymbolCategory.ENGLISH)
        assertEquals(T9SymbolCategory.ENGLISH, latestMods.t9SymbolCategory)

        // Active T9 pre-edit ("你好") auto-commits before the tapped lowercase English letter
        for (k in listOf(key6, key4, key4, key2, key6)) {
            tap(k)
        }
        assertTrue(latestSnap.hasPreEdit)
        val lowercaseSpecs = resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, englishUppercase = false)
            .map(::buildT9PanelSymbolKeySpec)
        assertEquals(26, lowercaseSpecs.size)
        tap(lowercaseSpecs[0]) // 'a'
        assertFalse(latestSnap.hasPreEdit)
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)
        tap(lowercaseSpecs[1]) // 'b'
        tap(lowercaseSpecs[25]) // 'z'
        assertEquals("你好abz", sink.takeString())
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)

        // Toggle Shift inside ENGLISH category -> A-Z letters emit uppercase continuously and stay open
        val uppercaseSpecs = resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, englishUppercase = true)
            .map(::buildT9PanelSymbolKeySpec)
        assertEquals(26, uppercaseSpecs.size)
        tap(uppercaseSpecs[0]) // 'A'
        tap(uppercaseSpecs[12]) // 'M'
        tap(uppercaseSpecs[25]) // 'Z'
        assertEquals("AMZ", sink.takeString())
        assertEquals(T9SubPanel.SYMBOL, latestMods.t9SubPanel)

        // Tapping 返回 closes the sub-panel cleanly
        tap(keyBack)
        assertEquals(T9SubPanel.NONE, latestMods.t9SubPanel)
    }

    @Test
    fun `smart PgUp and PgDn scroll primary scrollback cleanly flip candidate pages in pre-edit and emit ANSI in TUI or modified combos`() {
        val sink = FakeSink()
        sink.emulator.resize(newCols = 80, newRows = 12)
        for (i in 1..60) {
            sink.emulator.processText("line $i\r\n")
        }

        val dictContent = (1..14).joinToString("\n") { i -> "shi\t字$i\t${1000 - i}" }
        val dict = PinyinDictionary.fromStream(dictContent.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.T9_PINYIN,
            defaultChineseMode = LiteSchemaMode.T9_PINYIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.T9_PINYIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )
        dispatcher.syncState()

        val pgUpKey =
            KeySpec(label = "PgUp", subLabel = "上翻", action = "SPECIAL:PAGE_UP", style = "function", repeatable = true)
        val pgDnKey =
            KeySpec(
                label = "PgDn",
                subLabel = "下翻",
                action = "SPECIAL:PAGE_DOWN",
                style = "function",
                repeatable = true
            )
        val shiftKey = KeySpec(label = "Shift", action = "MOD_SHIFT", style = "modifier")

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }

        val expectedStep = sink.emulator.rows - 2 // 10 lines

        // 1. Primary buffer (idle, no modifiers, T9 active): pages local scrollback without emitting ~ or leaving T9
        tap(pgUpKey)
        assertEquals(expectedStep, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())
        assertEquals(LiteSchemaMode.T9_PINYIN, latestSnap.mode)

        // Consecutive tap & repeat step deeper without resetting scrollOffset to 0 first
        dispatcher.onKeyRepeat(pgUpKey)
        assertEquals(expectedStep * 2, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())

        tap(pgDnKey)
        assertEquals(expectedStep, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())

        tap(pgDnKey)
        assertEquals(0, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())

        // 2. Trackpad fastPage in primary buffer also scrolls local scrollback cleanly without injecting stray bytes
        dispatcher.onTrackpadVertical(scrollUp = true, fastPage = true)
        assertEquals(expectedStep, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())
        dispatcher.onTrackpadVertical(scrollUp = false, fastPage = true)
        assertEquals(0, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())

        // 3. Active multi-page Chinese pre-edit: PgDn/PgUp flip candidate pages cleanly without scrolling terminal
        for (digit in listOf("7", "4", "4")) {
            tap(KeySpec(label = digit, action = "T9_DIGIT:$digit"))
        }
        assertTrue(latestSnap.hasPreEdit)
        assertEquals(0, latestSnap.candidatePage)
        assertTrue(latestSnap.candidates.size > 10)
        tap(pgDnKey)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals(0, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())
        tap(pgUpKey)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals(0, sink.emulator.scrollOffset)
        assertEquals("", sink.takeString())

        // 4. Modified Shift+PgUp in primary buffer sends CSI 5;2~ and snaps scrollback to live bottom
        dispatcher.clearPreEdit()
        tap(pgUpKey)
        assertEquals(expectedStep, sink.emulator.scrollOffset)
        tap(shiftKey)
        assertTrue(latestMods.shiftActive)
        tap(pgUpKey)
        assertEquals("\u001B[5;2~", sink.takeString())
        assertEquals(0, sink.emulator.scrollOffset)
        assertFalse(latestMods.shiftActive)

        // 5. Alternate screen / TUI mode sends standard ANSI PgUp/PgDn sequences (both key & trackpad fastPage)
        sink.emulator.processText("\u001B[?1049h")
        assertTrue(sink.emulator.isTuiModeActive)
        tap(pgUpKey)
        assertEquals("\u001B[5~", sink.takeString())
        tap(pgDnKey)
        assertEquals("\u001B[6~", sink.takeString())

        dispatcher.onTrackpadVertical(scrollUp = true, fastPage = true)
        assertEquals("\u001B[5~", sink.takeString())
        dispatcher.onTrackpadVertical(scrollUp = false, fastPage = true)
        assertEquals("\u001B[6~", sink.takeString())

        // 6. TUI mode + active Chinese pre-edit: key and fastPage trackpad converge on candidate paging
        val escKey = KeySpec(label = "ESC", action = "SPECIAL:ESCAPE", style = "function")
        for (digit in listOf("7", "4", "4")) {
            tap(KeySpec(label = digit, action = "T9_DIGIT:$digit"))
        }
        assertTrue(latestSnap.hasPreEdit)
        assertEquals(0, latestSnap.candidatePage)
        assertTrue(latestSnap.candidates.size > 10)

        tap(pgDnKey)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals("", sink.takeString())
        tap(pgUpKey)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals("", sink.takeString())

        dispatcher.onTrackpadVertical(scrollUp = false, fastPage = true)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals(1, latestSnap.candidatePage)
        assertEquals("", sink.takeString())
        dispatcher.onTrackpadVertical(scrollUp = true, fastPage = true)
        assertTrue(latestSnap.hasPreEdit)
        assertEquals(0, latestSnap.candidatePage)
        assertEquals("", sink.takeString())

        // ESC cancels pre-edit cleanly, after which both entry points resume sending CSI 5~/6~ to the TUI
        tap(escKey)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())
        tap(pgUpKey)
        assertEquals("\u001B[5~", sink.takeString())
        dispatcher.onTrackpadVertical(scrollUp = false, fastPage = true)
        assertEquals("\u001B[6~", sink.takeString())
    }

    @Test
    fun `mid-sentence slash stays Chinese while line-start slash and post-whitespace at keep ASCII bypass`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream(
            "shuang shou\t双手\t1000\nzuo shou\t左手\t1000\nyou shou\t右手\t1000\n".byteInputStream(Charsets.UTF_8)
        )
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val keyC = KeySpec(
            label = "C",
            action = "CHAR:c",
            swipeDownLabel = "/",
            swipeDownAction = "RAW:/"
        )
        val keyAt = KeySpec(label = "@", action = "RAW:@")
        val spaceKey = KeySpec(label = "SPACE", action = "SPACE")
        val enterKey = KeySpec(label = "⏎", action = "ENTER")
        val ctrlC = KeySpec(label = "^C", action = "CTRL_CHAR:c")
        val ctrlU = KeySpec(label = "^U", action = "CTRL_CHAR:u")
        fun typeLetters(word: String) {
            for (ch in word) {
                val spec = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
                dispatcher.onKeyDown(spec)
                dispatcher.onKeyUp(spec)
            }
        }
        fun flickDownC() {
            dispatcher.onKeyDown(keyC)
            dispatcher.onKeyFlick(keyC, FlickDirection.DOWN)
            dispatcher.onKeyUp(keyC)
        }

        // 1. "双手/左手/右手" via C down-flick stays Chinese throughout!
        typeLetters("shuangshou")
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        flickDownC()
        assertFalse("Mid-sentence '/' must NOT start ASCII bypass", latestMods.asciiBypassActive)
        typeLetters("zuoshou")
        assertTrue("Letters after '/' must compose Chinese Pinyin", latestSnap.hasPreEdit)
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        // Even if `/` is flicked directly while Pinyin pre-edit is still open, committing "双手" + "/" must NOT bypass
        typeLetters("shuangshou")
        flickDownC()
        assertFalse(latestMods.asciiBypassActive)
        typeLetters("youshou")
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        assertEquals("双手/左手双手/右手", sink.takeString())

        // 2. Spaced "双手 / 左手": `/` preceded by space is NOT line start, so must stay Chinese
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeString()
        typeLetters("shuangshou")
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        flickDownC()
        assertFalse("Spaced mid-sentence '/' must NOT start ASCII bypass", latestMods.asciiBypassActive)
        typeLetters("zuoshou")
        assertTrue(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        assertEquals("双手 /左手", sink.takeString())

        // 3. After Enter, C down-flick to '/' at true line start activates ASCII bypass for `/compact`
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeString()
        flickDownC()
        assertTrue("Line-start C down-flick '/' must activate ASCII bypass", latestMods.asciiBypassActive)
        assertEquals("/@", latestMods.chineseBadge)
        typeLetters("compact")
        assertFalse(latestSnap.hasPreEdit)
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        assertFalse(latestMods.asciiBypassActive)
        assertEquals("/compact ", sink.takeString())

        // 4. Ctrl+C and Ctrl+U reset line start so line-start '/' works cleanly afterward
        dispatcher.onKeyDown(ctrlC)
        dispatcher.onKeyUp(ctrlC)
        // CTRL_CHAR switches to ENGLISH; switch back to Chinese via TOGGLE_LANG
        val langKey = KeySpec(label = "中/英", action = "TOGGLE_LANG")
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        sink.takeBytes()
        flickDownC()
        assertTrue(latestMods.asciiBypassActive)
        typeLetters("plan")
        assertEquals("/plan", sink.takeString())

        dispatcher.onKeyDown(ctrlU)
        dispatcher.onKeyUp(ctrlU)
        dispatcher.onKeyDown(langKey)
        dispatcher.onKeyUp(langKey)
        sink.takeBytes()
        flickDownC()
        assertTrue(latestMods.asciiBypassActive)
        typeLetters("help")
        assertEquals("/help", sink.takeString())

        // 5. '@' triggers ASCII bypass after Space, NOT when glued after Chinese word
        dispatcher.onKeyDown(enterKey)
        dispatcher.onKeyUp(enterKey)
        sink.takeString()
        typeLetters("zuoshou")
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        // Glued '@' without space stays Chinese
        dispatcher.onKeyDown(keyAt)
        dispatcher.onKeyUp(keyAt)
        assertFalse(latestMods.asciiBypassActive)
        // Space then '@' activates ASCII bypass for @src
        dispatcher.onKeyDown(spaceKey)
        dispatcher.onKeyUp(spaceKey)
        dispatcher.onKeyDown(keyAt)
        dispatcher.onKeyUp(keyAt)
        assertTrue(latestMods.asciiBypassActive)
        typeLetters("src")
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("左手@ @src", sink.takeString())
    }

    @Test
    fun `gamepad D-pad and shoulder actions drive IME candidate navigation expansion and commit`() {
        val sink = FakeSink()
        val dictEntries = (1..25).joinToString("\n") { i -> "shi\t字$i\t${2000 - i}" }
        val dict = PinyinDictionary.fromStream(dictEntries.byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ -> latestSnap = snap }
        )

        // When no pre-edit is open, physical gamepad actions pass straight through (not intercepted)
        assertFalse(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.RIGHT)))

        for (ch in "shi") {
            val spec = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        assertTrue(latestSnap.hasPreEdit)
        assertEquals(0, latestSnap.highlightedIndex)
        assertEquals(1, latestSnap.windowRows)

        // D-pad Right / Down move highlight across 5-column rows
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.RIGHT)))
        assertEquals(1, latestSnap.highlightedIndex)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.DOWN)))
        assertEquals(6, latestSnap.highlightedIndex)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.UP)))
        assertEquals(1, latestSnap.highlightedIndex)

        // R1 (Tab) toggles temporary 4-row expansion; B (Escape) collapses 4-row first before clearing pre-edit
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.TAB)))
        assertEquals(4, latestSnap.windowRows)
        assertEquals(20, latestSnap.pageSize)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.PAGE_DOWN)))
        assertEquals(1, latestSnap.candidatePage)
        assertEquals(20, latestSnap.highlightedIndex)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE)))
        assertEquals(1, latestSnap.windowRows)
        assertTrue(latestSnap.hasPreEdit)

        // A (Enter) commits highlighted candidate and sends UTF-8 to terminal; B clears pre-edit when collapsed
        val expectedText = latestSnap.highlightedCandidate!!.text
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.ENTER)))
        assertEquals(expectedText, sink.takeString())
        assertFalse(latestSnap.hasPreEdit)

        // Backspace & clear via X / B
        val sKey = KeySpec(label = "S", action = "CHAR:s")
        val hKey = KeySpec(label = "H", action = "CHAR:h")
        dispatcher.onKeyDown(sKey)
        dispatcher.onKeyUp(sKey)
        dispatcher.onKeyDown(hKey)
        dispatcher.onKeyUp(hKey)
        assertEquals("sh", latestSnap.rawBuffer)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.BACKSPACE)))
        assertEquals("s", latestSnap.rawBuffer)
        assertTrue(dispatcher.handleGamepadImeAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE)))
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `hardware Ctrl trigger lights indicator preserves Chinese pre-edit until chord and stays held until release`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni\t你\t1000".byteInputStream(Charsets.UTF_8))
        val eng = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestMods = ModifierIndicatorState()
        var latestSnap = LiteEngineSnapshot()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { eng },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            }
        )

        val nKey = KeySpec(label = "N", action = "CHAR:n")
        val iKey = KeySpec(label = "I", action = "CHAR:i")
        dispatcher.onKeyDown(nKey)
        dispatcher.onKeyUp(nKey)
        dispatcher.onKeyDown(iKey)
        dispatcher.onKeyUp(iKey)
        assertEquals("ni", latestSnap.rawBuffer)

        // Pressing physical LT (Ctrl) lights Ctrl indicator without clearing pre-edit on press
        dispatcher.setHardwareCtrlHeld(true)
        assertTrue(latestMods.ctrlActive)
        assertEquals("ni", latestSnap.rawBuffer)

        // Pressing C and L while LT stays held sends Ctrl+C and Ctrl+L sequentially
        val cKey = KeySpec(label = "C", action = "CHAR:c")
        val lKey = KeySpec(label = "L", action = "CHAR:l")
        dispatcher.onKeyDown(cKey)
        dispatcher.onKeyUp(cKey)
        assertEquals("\u0003", sink.takeString())
        assertTrue(latestMods.ctrlActive)

        dispatcher.onKeyDown(lKey)
        dispatcher.onKeyUp(lKey)
        assertEquals("\u000C", sink.takeString())
        assertTrue(latestMods.ctrlActive)

        // Releasing LT turns off Ctrl cleanly and normal keys resume pre-edit
        dispatcher.setHardwareCtrlHeld(false)
        assertFalse(latestMods.ctrlActive)
        dispatcher.onKeyDown(nKey)
        dispatcher.onKeyUp(nKey)
        assertEquals("n", latestSnap.rawBuffer)
    }

    @Test
    fun `switchImeToEnglishFromGamepad clears Chinese pre-edit and switches mode to English`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni\t你\t1000".byteInputStream(Charsets.UTF_8))
        val eng = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { eng },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, _ ->
                latestSnap = snap
            }
        )

        val nKey = KeySpec(label = "N", action = "CHAR:n")
        val iKey = KeySpec(label = "I", action = "CHAR:i")
        dispatcher.onKeyDown(nKey)
        dispatcher.onKeyUp(nKey)
        dispatcher.onKeyDown(iKey)
        dispatcher.onKeyUp(iKey)
        assertEquals(LiteSchemaMode.QUANPIN, latestSnap.mode)
        assertEquals("ni", latestSnap.rawBuffer)

        dispatcher.switchImeToEnglishFromGamepad(clearPasswordPrompt = false)
        assertEquals(LiteSchemaMode.ENGLISH, latestSnap.mode)
        assertFalse(latestSnap.hasPreEdit)
        assertEquals("", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())
    }

    @Test
    fun `chinese qwerty flick-down on lowercase letters emits literal english without leaving chinese mode`() {
        val sink = FakeSink()
        val dict = PinyinDictionary.fromStream("ni\t你\t1000".byteInputStream(Charsets.UTF_8))
        val eng = LocalChineseInputEngine(
            dictionary = dict,
            converter = ChineseConverter(),
            initialMode = LiteSchemaMode.QUANPIN,
            defaultChineseMode = LiteSchemaMode.QUANPIN
        )
        var latestSnap = LiteEngineSnapshot()
        var latestMods = ModifierIndicatorState()
        var flickDownSetting = true
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { eng },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { snap, mods ->
                latestSnap = snap
                latestMods = mods
            },
            chineseQwertySwipeDownEnglishProvider = { flickDownSetting }
        )

        val keyG = KeySpec(label = "G", action = "CHAR:g", swipeUpLabel = "+", swipeUpAction = "RAW:+")
        val keyY = KeySpec(label = "Y", action = "CHAR:y", swipeUpLabel = "^", swipeUpAction = "RAW:^")
        val keyN = KeySpec(label = "N", action = "CHAR:n")
        val keyI = KeySpec(label = "I", action = "CHAR:i")

        // 1. Empty pre-edit: flick down on G rolls back frame-0 'g', emits literal "g", keeps Quanpin mode
        dispatcher.onKeyDown(keyG)
        assertEquals("g", latestSnap.rawBuffer)
        dispatcher.onKeyFlick(keyG, FlickDirection.DOWN)
        dispatcher.onKeyUp(keyG, false)
        assertEquals("g", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertEquals(LiteSchemaMode.QUANPIN, latestSnap.mode)
        assertTrue(latestMods.isChineseMode)

        // 2. Active pre-edit ("ni"): flick down on Y commits "你", emits literal "y", keeps Quanpin mode
        dispatcher.onKeyDown(keyN)
        dispatcher.onKeyUp(keyN)
        dispatcher.onKeyDown(keyI)
        dispatcher.onKeyUp(keyI)
        dispatcher.onKeyDown(keyY)
        dispatcher.onKeyFlick(keyY, FlickDirection.DOWN)
        dispatcher.onKeyUp(keyY, false)
        assertEquals("你y", sink.takeString())
        assertFalse(latestSnap.hasPreEdit)
        assertEquals(LiteSchemaMode.QUANPIN, latestSnap.mode)

        // 3. With setting off: flick down on G ignores dynamic ASCII literal fallback
        flickDownSetting = false
        dispatcher.onKeyDown(keyG)
        dispatcher.onKeyFlick(keyG, FlickDirection.DOWN)
        dispatcher.onKeyUp(keyG, false)
        assertEquals("g", latestSnap.rawBuffer)
        assertEquals("", sink.takeString())
    }
}
