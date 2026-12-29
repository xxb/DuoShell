/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.view.InputDevice
import android.view.KeyEvent
import dev.duoime.core.layout.KeyCodes
import dev.duoime.core.model.CandidateNavAction
import dev.duoime.core.model.KeyAction
import dev.duoime.core.model.KeyboardPanel
import dev.duoime.core.model.Language
import dev.duoime.core.sketch.SketchMode
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegratedHardwareKeyboardBridgeTest {

    private class FakeDuoTarget(
        var snapshot: IntegratedDuoUiSnapshot = IntegratedDuoUiSnapshot(),
        val lineTracker: SinkLineTracker = SinkLineTracker(),
        private val emulatorProvider: () -> TerminalEmulator?
    ) : IntegratedDuoHardwareTarget {
        val actions = mutableListOf<KeyAction>()
        val navActions = mutableListOf<CandidateNavAction>()
        val selectedCandidates = mutableListOf<Int>()
        val backspaceHoldEvents = mutableListOf<Pair<Long, Boolean>>()
        val revealedSnapshots = mutableListOf<IntegratedDuoUiSnapshot>()
        val guardedCalls = mutableListOf<Pair<Int, Int>>()
        val recordedPassThroughMeta = mutableListOf<Int>()
        var toggleLanguageCount = 0
        var attachSinkCount = 0
        var resetComposingCount = 0
        var deferGuardedPassThrough = false
        private val deferredPassThroughs = ArrayDeque<() -> Unit>()

        private val sink = DuoShellTerminalInputSink(
            emulatorProvider = emulatorProvider,
            sendBytes = {},
            lineTracker = lineTracker
        )

        override fun currentSnapshot(): IntegratedDuoUiSnapshot = snapshot

        override fun prepareForImeDispatch(revealHeaderFrom: IntegratedDuoUiSnapshot?) {
            attachSinkCount++
            if (revealHeaderFrom != null &&
                (
                    revealHeaderFrom.drawerOpen ||
                        (
                            revealHeaderFrom.panel == KeyboardPanel.SKETCH &&
                                revealHeaderFrom.sketchMode == SketchMode.WHITEBOARD
                            )
                    )
            ) {
                revealedSnapshots.add(revealHeaderFrom)
            }
        }

        override fun toggleLanguage() {
            toggleLanguageCount++
            snapshot = snapshot.copy(
                effectiveLanguage = if (snapshot.effectiveLanguage == Language.CHINESE) {
                    Language.ENGLISH
                } else {
                    Language.CHINESE
                }
            )
        }

        override fun setBackspaceHold(holdToken: Long, held: Boolean) {
            backspaceHoldEvents.add(holdToken to held)
        }

        override fun dispatchKeyAction(action: KeyAction) {
            actions.add(action)
        }

        override fun dispatchNav(action: CandidateNavAction) {
            navActions.add(action)
        }

        override fun selectCandidate(indexOnPage: Int) {
            selectedCandidates.add(indexOnPage)
        }

        override fun dispatchGuardedKey(keyCode: Int, metaState: Int, onPassThrough: () -> Unit) {
            guardedCalls.add(keyCode to metaState)
            // Mirror DuoIME 0.22.0 ComposingKeyRouter.dispatchGuardedKey: non-modifier keyCode 0
            // with active extension modifiers routes to sink.sendKey(0, meta) and skips onPassThrough.
            if (keyCode == 0 && snapshot.hasActiveModifiers) {
                return
            }
            if (deferGuardedPassThrough) {
                deferredPassThroughs.addLast(onPassThrough)
            } else {
                onPassThrough()
            }
        }

        fun flushDeferredPassThroughs() {
            while (deferredPassThroughs.isNotEmpty()) {
                deferredPassThroughs.removeFirst().invoke()
            }
        }

        override fun resetComposingIfActive() {
            if (snapshot.isComposing || snapshot.isSelectionActive) {
                resetComposingCount++
                snapshot = snapshot.copy(isComposing = false, isSelectionActive = false, candidateCountOnPage = 0)
            }
        }

        override fun recordPassThroughKey(
            emulator: TerminalEmulator?,
            keyCode: Int,
            unicodeChar: Int,
            effectiveMetaState: Int,
            bytes: ByteArray
        ) {
            recordedPassThroughMeta.add(effectiveMetaState)
            sink.recordKeyOnLineTracker(
                emulator = emulator,
                keyCode = keyCode,
                metaState = effectiveMetaState,
                encodedBytes = bytes,
                explicitPrintableText = resolvePrintableCodePointText(unicodeChar)
            )
        }
    }

    private class Harness(
        initialSnapshot: IntegratedDuoUiSnapshot = IntegratedDuoUiSnapshot()
    ) {
        var emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = ByteArrayOutputStream()
        val duoTarget = FakeDuoTarget(initialSnapshot) { emulator }
        var wakeCount = 0
        var interactionCount = 0
        var typingEvents = mutableListOf<Boolean>()
        var classicPreEditActive = false
        var clearClassicPreEditCount = 0

        val router = IntegratedHardwareKeyboardRouter(
            duoTargetProvider = { duoTarget },
            terminalCallbacks = object : ExternalKeyboardTerminalCallbacks {
                override fun activeEmulator(): TerminalEmulator = emulator

                override fun sendActiveSessionBytes(bytes: ByteArray) {
                    emitted.write(bytes)
                }

                override fun onWakeScreensaver() {
                    wakeCount++
                }

                override fun onUserInteraction() {
                    interactionCount++
                }

                override fun onKeyboardTyping(isPlainEscape: Boolean) {
                    typingEvents.add(isPlainEscape)
                }

                override fun hasClassicPreEdit(): Boolean = classicPreEditActive

                override fun onClearClassicPreEdit() {
                    clearClassicPreEditCount++
                    classicPreEditActive = false
                }
            }
        )
    }

    private val integratedMountedEnv = ExternalKeyboardHostEnv(
        screensaverActive = false,
        blockedByModal = false,
        effectiveKeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
        integratedSurfaceMounted = true
    )

    @Test
    fun sourcePredicateAcceptsPhysicalKeyboardAndExcludesGamepadsAndSoftEvents() {
        assertTrue(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_KEYBOARD))
        assertTrue(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD))
        assertFalse(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_KEYBOARD, KeyEvent.FLAG_SOFT_KEYBOARD))
        assertFalse(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_GAMEPAD))
        assertFalse(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_JOYSTICK))
        assertFalse(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD))
        assertFalse(isExternalPhysicalKeyboardEvent(InputDevice.SOURCE_DPAD))
    }

    @Test
    fun chineseComposingCandidateNavPunctuationAndHeaderRevealWorkEndToEnd() {
        val harness = Harness(
            IntegratedDuoUiSnapshot(
                effectiveLanguage = Language.CHINESE,
                drawerOpen = true,
                panel = KeyboardPanel.SKETCH,
                sketchMode = SketchMode.WHITEBOARD
            )
        )

        // Rapid 'n', 'i' burst enters optimistic composing immediately and reveals hidden CandidateBar
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_N, imeUnicodeChar = 'n'.code),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_I, imeUnicodeChar = 'i'.code),
                integratedMountedEnv
            )
        )
        assertEquals(
            listOf(
                KeyAction.Engine(KeyCodes.keysymForChar('n')),
                KeyAction.Engine(KeyCodes.keysymForChar('i'))
            ),
            harness.duoTarget.actions
        )
        assertEquals(2, harness.duoTarget.revealedSnapshots.size)

        // Simulate engine publishing composing candidates
        harness.duoTarget.snapshot = harness.duoTarget.snapshot.copy(
            isComposing = true,
            isSelectionActive = true,
            candidateCountOnPage = 5,
            drawerOpen = false,
            panel = KeyboardPanel.PRIMARY
        )

        // Candidate navigation: Tab, Shift+Tab, DPAD_RIGHT, '-', '='
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_TAB),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 7,
                    keyCode = KeyEvent.KEYCODE_TAB,
                    metaState = TerminalKeyCodeMap.META_SHIFT_ON
                ),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_DPAD_RIGHT),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_MINUS, imeUnicodeChar = '-'.code),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_EQUALS, imeUnicodeChar = '='.code),
                integratedMountedEnv
            )
        )
        assertEquals(
            listOf(
                CandidateNavAction.MoveRight,
                CandidateNavAction.MoveLeft,
                CandidateNavAction.MoveRight,
                CandidateNavAction.PagePrev,
                CandidateNavAction.PageNext
            ),
            harness.duoTarget.navActions
        )

        // Digit '2' selects second candidate (index 1); Esc cancels; Space/Enter dispatch to engine
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_2, imeUnicodeChar = '2'.code),
                integratedMountedEnv
            )
        )
        assertEquals(listOf(1), harness.duoTarget.selectedCandidates)

        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_SPACE, imeUnicodeChar = ' '.code),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_ENTER),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_ESCAPE),
                integratedMountedEnv
            )
        )
        assertTrue(harness.duoTarget.actions.contains(KeyAction.Space))
        assertTrue(harness.duoTarget.actions.contains(KeyAction.Enter))
        assertEquals(CandidateNavAction.Cancel, harness.duoTarget.navActions.last())

        // Idle Chinese punctuation & line-start '/' route through DuoIME engine
        harness.duoTarget.snapshot = IntegratedDuoUiSnapshot(effectiveLanguage = Language.CHINESE)
        harness.duoTarget.actions.clear()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_COMMA, imeUnicodeChar = ','.code),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 7, keyCode = KeyEvent.KEYCODE_SLASH, imeUnicodeChar = '/'.code),
                integratedMountedEnv
            )
        )
        assertEquals(
            listOf(
                KeyAction.Engine(KeyCodes.keysymForChar(',')),
                KeyAction.Text("/")
            ),
            harness.duoTarget.actions
        )
        assertEquals(0, harness.emitted.size())
    }

    @Test
    fun backspaceHoldWhileComposingBrakesAtEmptyPreeditWithoutDeletingTerminal() {
        val harness = Harness(
            IntegratedDuoUiSnapshot(
                effectiveLanguage = Language.CHINESE,
                isComposing = true,
                isSelectionActive = true,
                candidateCountOnPage = 3
            )
        )
        val expectedToken = hardwareBackspaceHoldToken(9)

        // repeatCount 0 -> end prior hold + Backspace
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 9, keyCode = KeyEvent.KEYCODE_DEL, repeatCount = 0),
                integratedMountedEnv
            )
        )
        // repeatCount 1 -> begin hold + Backspace
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 9, keyCode = KeyEvent.KEYCODE_DEL, repeatCount = 1),
                integratedMountedEnv
            )
        )
        // Pre-edit now empties while key stays held -> ConsumedNoOp (braked), zero terminal 0x7F emitted
        harness.duoTarget.snapshot = harness.duoTarget.snapshot.copy(isComposing = false, isSelectionActive = false)
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 9, keyCode = KeyEvent.KEYCODE_DEL, repeatCount = 2),
                integratedMountedEnv
            )
        )
        assertEquals(0, harness.emitted.size())
        assertEquals(listOf(KeyAction.Backspace, KeyAction.Backspace), harness.duoTarget.actions)

        // Key-up releases hold token symmetrically
        assertTrue(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 9, keyCode = KeyEvent.KEYCODE_DEL, eventTimeMs = 500L),
                integratedMountedEnv
            )
        )
        assertEquals(
            listOf(expectedToken to false, expectedToken to true, expectedToken to false),
            harness.duoTarget.backspaceHoldEvents
        )
    }

    @Test
    fun bareShiftTapAndCtrlSpaceToggleLanguageWhileShiftChordAndLongHoldDoNot() {
        val harness = Harness(IntegratedDuoUiSnapshot(effectiveLanguage = Language.CHINESE))

        // Short bare Shift tap (120ms) toggles CHINESE -> ENGLISH on ACTION_UP
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 4,
                    keyCode = KeyEvent.KEYCODE_SHIFT_LEFT,
                    downTimeMs = 100L,
                    eventTimeMs = 100L
                ),
                integratedMountedEnv
            )
        )
        assertFalse(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 4, keyCode = KeyEvent.KEYCODE_SHIFT_LEFT, eventTimeMs = 220L),
                integratedMountedEnv
            )
        )
        assertEquals(1, harness.duoTarget.toggleLanguageCount)
        assertEquals(Language.ENGLISH, harness.duoTarget.snapshot.effectiveLanguage)

        // Shift + A emits uppercase 'A' to terminal without toggling language on Shift release
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 4,
                    keyCode = KeyEvent.KEYCODE_SHIFT_LEFT,
                    downTimeMs = 500L,
                    eventTimeMs = 500L
                ),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 4,
                    keyCode = KeyEvent.KEYCODE_A,
                    metaState = TerminalKeyCodeMap.META_SHIFT_ON,
                    imeUnicodeChar = 'A'.code,
                    terminalUnicodeChar = 'A'.code,
                    downTimeMs = 540L,
                    eventTimeMs = 540L
                ),
                integratedMountedEnv
            )
        )
        assertEquals("A", harness.emitted.toByteArray().decodeToString())
        assertFalse(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 4, keyCode = KeyEvent.KEYCODE_SHIFT_LEFT, eventTimeMs = 580L),
                integratedMountedEnv
            )
        )
        assertEquals(1, harness.duoTarget.toggleLanguageCount)

        // Long-held Shift (> 350ms) does not toggle
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 4,
                    keyCode = KeyEvent.KEYCODE_SHIFT_LEFT,
                    downTimeMs = 1_000L,
                    eventTimeMs = 1_000L
                ),
                integratedMountedEnv
            )
        )
        assertFalse(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 4, keyCode = KeyEvent.KEYCODE_SHIFT_LEFT, eventTimeMs = 1_500L),
                integratedMountedEnv
            )
        )
        assertEquals(1, harness.duoTarget.toggleLanguageCount)

        // Ctrl + Space toggles on ACTION_DOWN and consumes matching ACTION_UP
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 4,
                    keyCode = KeyEvent.KEYCODE_SPACE,
                    metaState = TerminalKeyCodeMap.META_CTRL_ON
                ),
                integratedMountedEnv
            )
        )
        assertEquals(2, harness.duoTarget.toggleLanguageCount)
        assertEquals(Language.CHINESE, harness.duoTarget.snapshot.effectiveLanguage)
        assertTrue(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 4, keyCode = KeyEvent.KEYCODE_SPACE),
                integratedMountedEnv
            )
        )
    }

    @Test
    fun englishPassThroughFifoFencingEncodesTerminalKeysChordsKittyAndLineTracker() {
        val harness = Harness(IntegratedDuoUiSnapshot(effectiveLanguage = Language.ENGLISH))

        // FIFO fencing: PassThrough defers behind DuoIME actor queue until dispatched
        harness.duoTarget.deferGuardedPassThrough = true
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_L, imeUnicodeChar = 'l'.code),
                integratedMountedEnv
            )
        )
        assertEquals(0, harness.emitted.size())
        assertEquals(listOf(KeyEvent.KEYCODE_L to 0), harness.duoTarget.guardedCalls)
        harness.duoTarget.flushDeferredPassThroughs()
        assertEquals("l", harness.emitted.toByteArray().decodeToString())
        harness.duoTarget.deferGuardedPassThrough = false

        // Backspace updates SinkLineTracker back to line start so '/' can latch
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_DEL),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf(0x7F), harness.emitted.toByteArray())
        assertEquals(0, harness.duoTarget.lineTracker.lineVisibleCharCount)
        assertTrue(harness.duoTarget.lineTracker.isLastEmittedWhitespace)

        // Space updates trailing whitespace so subsequent '@' triggers ASCII latch
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                integratedMountedEnv
            )
        )
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_SPACE, imeUnicodeChar = ' '.code),
                integratedMountedEnv
            )
        )
        assertTrue(harness.duoTarget.lineTracker.isLastEmittedWhitespace)

        // Numpad Enter, Shift+Tab, Ctrl+/, Ctrl+^, Alt+B, Escape, F1
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = TerminalKeyCodeMap.KEYCODE_NUMPAD_ENTER),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf('\r'.code.toByte()), harness.emitted.toByteArray())
        assertEquals(0, harness.duoTarget.lineTracker.lineVisibleCharCount)

        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 5,
                    keyCode = KeyEvent.KEYCODE_TAB,
                    metaState = TerminalKeyCodeMap.META_SHIFT_ON
                ),
                integratedMountedEnv
            )
        )
        assertArrayEquals(
            harness.emulator.encodeSpecialKey(SpecialKey.TAB, shift = true),
            harness.emitted.toByteArray()
        )

        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 5,
                    keyCode = KeyEvent.KEYCODE_6,
                    metaState = TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_SHIFT_ON,
                    imeUnicodeChar = 0,
                    terminalUnicodeChar = '^'.code
                ),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf(0x1E), harness.emitted.toByteArray())

        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 5,
                    keyCode = KeyEvent.KEYCODE_B,
                    metaState = TerminalKeyCodeMap.META_ALT_ON,
                    imeUnicodeChar = 0,
                    terminalUnicodeChar = 'b'.code
                ),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf(0x1B, 'b'.code.toByte()), harness.emitted.toByteArray())

        // Kitty disambiguate + Ctrl+/
        harness.emulator.processText("\u001B[>1u")
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 5,
                    keyCode = KeyEvent.KEYCODE_SLASH,
                    metaState = TerminalKeyCodeMap.META_CTRL_ON,
                    imeUnicodeChar = 0,
                    terminalUnicodeChar = '/'.code
                ),
                integratedMountedEnv
            )
        )
        assertEquals("\u001B[47;5u", harness.emitted.toByteArray().decodeToString())
        harness.emulator.processText("\u001B[<u")

        // Plain Escape notifies isPlainEscape = true for pointer drag-lock cancel
        harness.emitted.reset()
        harness.typingEvents.clear()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_ESCAPE),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf(0x1B), harness.emitted.toByteArray())
        assertEquals(listOf(true), harness.typingEvents)

        // ACTION_MULTIPLE commits UTF-8 string through DuoIME actor in FIFO order
        harness.duoTarget.actions.clear()
        assertTrue(harness.router.onKeyMultiple(0, "你好", integratedMountedEnv))
        assertEquals(listOf(KeyAction.Text("你好")), harness.duoTarget.actions)

        // Effective L1/soft Ctrl combines with PassThrough keys
        harness.duoTarget.snapshot = harness.duoTarget.snapshot.copy(isEffectiveCtrlHeld = true)
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_C, imeUnicodeChar = 'c'.code),
                integratedMountedEnv
            )
        )
        assertArrayEquals(byteArrayOf(0x03), harness.emitted.toByteArray())
        assertTrue((harness.duoTarget.recordedPassThroughMeta.last() and TerminalKeyCodeMap.META_CTRL_ON) != 0)
    }

    @Test
    fun pageUpAndPageDownScrollLocalHistoryOutsideTuiAndForwardInTui() {
        val harness = Harness(IntegratedDuoUiSnapshot(effectiveLanguage = Language.ENGLISH))
        // Populate scrollback history (> 24 rows)
        repeat(60) { idx ->
            harness.emulator.processText("line-$idx\r\n")
        }
        assertEquals(0, harness.emulator.scrollOffset)

        // Non-TUI PageUp scrolls local scrollback without emitting PTY bytes
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 3, keyCode = KeyEvent.KEYCODE_PAGE_UP),
                integratedMountedEnv
            )
        )
        assertTrue(harness.emulator.scrollOffset > 0)
        assertEquals(0, harness.emitted.size())

        // Typing any regular key snaps scrollback back to bottom
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 3, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                integratedMountedEnv
            )
        )
        assertEquals(0, harness.emulator.scrollOffset)
        assertEquals("a", harness.emitted.toByteArray().decodeToString())

        // Enter alternate screen (TUI mode) -> PageUp forwards PTY escape sequence
        harness.emulator.processText("\u001B[?1049h")
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 3, keyCode = KeyEvent.KEYCODE_PAGE_UP),
                integratedMountedEnv
            )
        )
        assertArrayEquals(
            harness.emulator.encodeSpecialKey(SpecialKey.PAGE_UP),
            harness.emitted.toByteArray()
        )
    }

    @Test
    fun hiddenDeckClassicModeScreensaverModalsAndSystemImeBehaveCleanly() {
        val harness = Harness(
            IntegratedDuoUiSnapshot(
                effectiveLanguage = Language.CHINESE,
                isComposing = true,
                isSelectionActive = true
            )
        )

        // Deactivating integrated surface resets active composing so hidden deck never traps pinyin
        harness.router.onIntegratedSurfaceDeactivated()
        assertEquals(1, harness.duoTarget.resetComposingCount)

        // Hidden Integrated DuoIME deck streams English CLI keys straight to PTY
        val hiddenDeckEnv = integratedMountedEnv.copy(integratedSurfaceMounted = false)
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_L, imeUnicodeChar = 'l'.code),
                hiddenDeckEnv
            )
        )
        assertEquals("l", harness.emitted.toByteArray().decodeToString())
        assertTrue(harness.duoTarget.actions.isEmpty())

        // Classic mode: Escape clears Classic pre-edit; regular keys send direct terminal bytes
        val classicEnv = ExternalKeyboardHostEnv(
            screensaverActive = false,
            blockedByModal = false,
            effectiveKeyboardMode = KeyboardMode.CLASSIC,
            integratedSurfaceMounted = false
        )
        harness.classicPreEditActive = true
        harness.emitted.reset()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_ESCAPE),
                classicEnv
            )
        )
        assertEquals(1, harness.clearClassicPreEditCount)
        assertEquals(0, harness.emitted.size())

        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_S, imeUnicodeChar = 's'.code),
                classicEnv
            )
        )
        assertEquals("s", harness.emitted.toByteArray().decodeToString())

        // Screensaver active: first non-ignored key wakes screensaver without emitting bytes,
        // and its key-up is consumed symmetrically; ignored system keys (BACK/VOLUME_UP) pass through
        val screensaverEnv = integratedMountedEnv.copy(screensaverActive = true)
        harness.emitted.reset()
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_VOLUME_UP),
                screensaverEnv
            )
        )
        assertEquals(0, harness.wakeCount)
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                screensaverEnv
            )
        )
        assertEquals(1, harness.wakeCount)
        assertEquals(0, harness.emitted.size())
        // Held auto-repeats of the wake key remain suppressed even after screensaverActive flips false
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(
                    deviceId = 6,
                    keyCode = KeyEvent.KEYCODE_A,
                    repeatCount = 1,
                    imeUnicodeChar = 'a'.code
                ),
                integratedMountedEnv
            )
        )
        assertEquals(0, harness.emitted.size())
        assertTrue(harness.duoTarget.actions.isEmpty())
        assertTrue(
            harness.router.onKeyUp(
                ExternalKeyboardKeyUp(deviceId = 6, keyCode = KeyEvent.KEYCODE_A),
                integratedMountedEnv
            )
        )
        // Fresh press after key-up routes normally
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                hiddenDeckEnv
            )
        )
        assertEquals("a", harness.emitted.toByteArray().decodeToString())

        // Modal open or SYSTEM_IME returns false so dialogs / BookReader / TerminalImeInputView own keys
        val modalEnv = integratedMountedEnv.copy(blockedByModal = true)
        val systemImeEnv = integratedMountedEnv.copy(effectiveKeyboardMode = KeyboardMode.SYSTEM_IME)
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                modalEnv
            )
        )
        assertFalse(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 6, keyCode = KeyEvent.KEYCODE_A, imeUnicodeChar = 'a'.code),
                systemImeEnv
            )
        )
        assertNotNull(resolvePrintableCodePointText('a'.code))
    }

    @Test
    fun queuedPassThroughKeyIsDiscardedWhenActiveSessionChangesBeforeActorDrains() {
        val harness = Harness(IntegratedDuoUiSnapshot(effectiveLanguage = Language.ENGLISH))
        harness.duoTarget.deferGuardedPassThrough = true

        // Queue a key while session A is active, then switch session via onSessionChanged()
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_R, imeUnicodeChar = 'r'.code),
                integratedMountedEnv
            )
        )
        harness.router.onSessionChanged()
        harness.duoTarget.flushDeferredPassThroughs()
        assertEquals(0, harness.emitted.size())

        // Also discard if activeEmulator identity swapped even before onSessionChanged() ran
        assertTrue(
            harness.router.onKeyDown(
                ExternalKeyboardKeyDown(deviceId = 5, keyCode = KeyEvent.KEYCODE_M, imeUnicodeChar = 'm'.code),
                integratedMountedEnv
            )
        )
        harness.emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        harness.duoTarget.flushDeferredPassThroughs()
        assertEquals(0, harness.emitted.size())
    }

    @Test
    fun actionMultipleHonorsHiddenDeckAndUsesEncodePasteForMultilineAcrossModes() {
        val harness = Harness(
            IntegratedDuoUiSnapshot(
                effectiveLanguage = Language.ENGLISH,
                hasActiveModifiers = true,
                isComposing = true
            )
        )
        harness.emulator.processText("\u001B[?2004h")

        // Hidden Integrated DuoIME deck resets composing and fences via standalone modifier key code
        // so sticky extensionModifiers cannot drop the guarded ACTION_MULTIPLE payload.
        val hiddenDeckEnv = integratedMountedEnv.copy(integratedSurfaceMounted = false)
        assertTrue(harness.router.onKeyMultiple(0, "你好", hiddenDeckEnv))
        assertTrue(harness.duoTarget.actions.isEmpty())
        assertEquals(1, harness.duoTarget.resetComposingCount)
        assertEquals(KeyEvent.KEYCODE_SHIFT_LEFT to 0, harness.duoTarget.guardedCalls.last())
        assertEquals("你好", harness.emitted.toByteArray().decodeToString())

        // Single-codepoint hidden-deck ACTION_MULTIPLE updates SinkLineTracker as printable text.
        harness.emitted.reset()
        assertTrue(harness.router.onKeyMultiple(0, "你", hiddenDeckEnv))
        assertEquals("你", harness.emitted.toByteArray().decodeToString())
        assertTrue(harness.duoTarget.lineTracker.lineVisibleCharCount >= 1)

        // Multi-line ACTION_MULTIPLE resets composing and uses bracketed encodePaste even when mounted.
        harness.duoTarget.snapshot = harness.duoTarget.snapshot.copy(isComposing = true, hasActiveModifiers = true)
        harness.emitted.reset()
        assertTrue(harness.router.onKeyMultiple(0, "line1\nline2", integratedMountedEnv))
        assertTrue(harness.duoTarget.actions.isEmpty())
        assertEquals(2, harness.duoTarget.resetComposingCount)
        assertEquals(KeyEvent.KEYCODE_SHIFT_LEFT to 0, harness.duoTarget.guardedCalls.last())
        assertEquals("\u001B[200~line1\nline2\u001B[201~", harness.emitted.toByteArray().decodeToString())
    }
}
