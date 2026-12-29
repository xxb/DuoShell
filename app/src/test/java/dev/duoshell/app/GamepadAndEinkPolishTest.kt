/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.display.resolveEffectiveTerminalEinkProfile
import dev.duoshell.app.input.AnalogScrollStep
import dev.duoshell.app.input.AnalogTriggerTransition
import dev.duoshell.app.input.GamepadDangerActionGuard
import dev.duoshell.app.input.GamepadLeftStickScrollState
import dev.duoshell.app.input.GamepadModifierState
import dev.duoshell.app.input.GamepadRightStickZoomState
import dev.duoshell.app.input.GamepadStickScrollBridge
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.input.GuardedGamepadAction
import dev.duoshell.app.input.GuardedGamepadDecision
import dev.duoshell.app.input.LeftStickCandidateAction
import dev.duoshell.app.input.LeftStickSample
import dev.duoshell.app.input.LeftStickSampleResult
import dev.duoshell.app.input.LeftStickTmuxWindowDirection
import dev.duoshell.app.input.RightStickModuleDirection
import dev.duoshell.app.input.RightStickSample
import dev.duoshell.app.input.StickRadarSide
import dev.duoshell.app.input.StickRadarZoneStatus
import dev.duoshell.app.input.isGamepadInputSource
import dev.duoshell.app.input.isJoystickInputSource
import dev.duoshell.app.input.mapGamepadKeyEvent
import dev.duoshell.app.input.resolveGuardedGamepadAction
import dev.duoshell.app.input.shouldGamepadActionClearPasswordPromptTaint
import dev.duoshell.app.input.shouldGamepadActionSwitchImeToEnglish
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.ui.components.CandidateBarThemeStyle
import dev.duoshell.app.ui.components.GamepadCompactPillPayload
import dev.duoshell.app.ui.components.GamepadFeedbackResolution
import dev.duoshell.app.ui.components.GamepadHudKind
import dev.duoshell.app.ui.components.GamepadScrollPillLabels
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.quantizeRadarValueForEink
import dev.duoshell.app.ui.components.resolveGamepadHudStyle
import dev.duoshell.app.ui.components.resolveGamepadStickRadarStyle
import dev.duoshell.app.ui.components.resolveGamepadVisualFeedback
import dev.duoshell.app.ui.components.resolveKeycapColors
import dev.duoshell.app.ui.components.resolveT9SyllableRailVisuals
import dev.duoshell.app.ui.components.resolveToggleLangSplitDownHintSegments
import dev.duoshell.app.ui.shouldRequestRootGamepadFocus
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadAndEinkPolishTest {

    @Test
    fun `isGamepadInputSource accepts controllers and standalone D-pads while excluding hardware keyboards`() {
        assertTrue(isGamepadInputSource(InputDevice.SOURCE_GAMEPAD))
        assertTrue(isGamepadInputSource(InputDevice.SOURCE_JOYSTICK))
        assertTrue(isGamepadInputSource(InputDevice.SOURCE_DPAD))
        assertTrue(isGamepadInputSource(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD))

        assertFalse(isGamepadInputSource(InputDevice.SOURCE_KEYBOARD))
        assertFalse(isGamepadInputSource(InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD))
        assertFalse(isGamepadInputSource(InputDevice.SOURCE_TOUCHSCREEN))
        assertFalse(isGamepadInputSource(0))
    }

    @Test
    fun `mapGamepadKeyEvent translates direct buttons L1 chords scroll triggers and release guards`() {
        val state = GamepadModifierState()

        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.UP),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_UP, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.DOWN),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.RIGHT),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.LEFT),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, isKeyDown = true, repeatCount = 0, modifierState = state)
        )

        // R1/RB emits single ^b per press (repeats suppressed until release)
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0002"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = false, repeatCount = 0, modifierState = state)
        )

        // L2/LT and R2/RT scroll terminal up/down (repeats continue scrolling)
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = false),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L2, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = false),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L2, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L2, isKeyDown = false, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = false, fastPage = false),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R2, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = false, fastPage = false),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R2, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R2, isKeyDown = false, repeatCount = 0, modifierState = state)
        )

        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.ENTER),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_A, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_B, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_B, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.BACKSPACE),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_X, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence(" "),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_Y, isKeyDown = true, repeatCount = 0, modifierState = state)
        )

        // Hold L1/LB: acts as Hardware Ctrl while also enabling paging, Home/End, fast scroll, and Ctrl chords
        assertEquals(
            GamepadTerminalAction.SetHardwareCtrl(true),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L1, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertTrue(state.l1Held)
        assertTrue(state.ctrlHeld)
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L1, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.PAGE_UP),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_UP, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.PAGE_DOWN),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.END),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.HOME),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        // R1/RB sends single ^b even while L1 is held (repeats suppressed)
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0002"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R1, isKeyDown = false, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = true),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L2, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L2, isKeyDown = false, repeatCount = 0, modifierState = state)
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = false, fastPage = true),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R2, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_R2, isKeyDown = false, repeatCount = 0, modifierState = state)
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0004"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_A, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_A, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0003"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_B, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_B, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0017"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_X, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u000c"),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_Y, isKeyDown = true, repeatCount = 0, modifierState = state)
        )

        // Release L1 and verify both L1 and Hardware Ctrl clear
        assertEquals(
            GamepadTerminalAction.SetHardwareCtrl(false),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L1, isKeyDown = false, repeatCount = 0, modifierState = state)
        )
        assertFalse(state.l1Held)
        assertFalse(state.ctrlHeld)

        // Start & Select ignore repeats and release events
        assertEquals(
            GamepadTerminalAction.ToggleQuickMenu,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_START, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_START, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.TriggerSecondaryContextAction,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_SELECT, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_SELECT, isKeyDown = true, repeatCount = 1, modifierState = state)
        )
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_A, isKeyDown = false, repeatCount = 0, modifierState = state)
        )

        // Unmapped volume keys pass through
        assertNull(
            mapGamepadKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertNull(
            mapGamepadKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, isKeyDown = false, repeatCount = 0, modifierState = state)
        )

        assertEquals(
            GamepadTerminalAction.SetHardwareCtrl(true),
            mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L1, isKeyDown = true, repeatCount = 0, modifierState = state)
        )
        assertTrue(state.l1Held)
        state.reset()
        assertFalse(state.l1Held)
        assertFalse(state.ctrlHeld)
    }

    @Test
    fun `gamepad special keys honor TerminalEmulator application cursor mode DECCKM`() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val state = GamepadModifierState()

        val normalUp = mapGamepadKeyEvent(
            KeyEvent.KEYCODE_DPAD_UP,
            isKeyDown = true,
            repeatCount = 0,
            modifierState = state
        ) as GamepadTerminalAction.SendSpecialKey
        assertEquals("\u001B[A", emulator.encodeSpecialKey(normalUp.key).decodeToString())

        mapGamepadKeyEvent(KeyEvent.KEYCODE_BUTTON_L1, isKeyDown = true, repeatCount = 0, modifierState = state)
        val homeAction = mapGamepadKeyEvent(
            KeyEvent.KEYCODE_DPAD_LEFT,
            isKeyDown = true,
            repeatCount = 0,
            modifierState = state
        ) as GamepadTerminalAction.SendSpecialKey
        val endAction = mapGamepadKeyEvent(
            KeyEvent.KEYCODE_DPAD_RIGHT,
            isKeyDown = true,
            repeatCount = 0,
            modifierState = state
        ) as GamepadTerminalAction.SendSpecialKey
        assertEquals("\u001B[H", emulator.encodeSpecialKey(homeAction.key).decodeToString())
        assertEquals("\u001B[F", emulator.encodeSpecialKey(endAction.key).decodeToString())

        // Enable DECCKM application cursor mode (CSI ? 1 h)
        emulator.processText("\u001B[?1h")
        assertEquals("\u001BOA", emulator.encodeSpecialKey(normalUp.key).decodeToString())
        assertEquals("\u001BOH", emulator.encodeSpecialKey(homeAction.key).decodeToString())
        assertEquals("\u001BOF", emulator.encodeSpecialKey(endAction.key).decodeToString())
    }

    @Test
    fun `resolveEffectiveTerminalEinkProfile tracks hybrid E-Ink secondary terminal vs primary LCD and Pocket Duo`() {
        val colorHostSettings = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME,
            dualScreenMode = DualScreenMode.AUTO,
            dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
            dualScreenSecondaryTheme = DualScreenSecondaryTheme.AUTO
        )

        // OKAY S5 Pro: primary LCD is color, secondary Display 1 is E-Ink
        assertEquals(
            true to false,
            resolveEffectiveTerminalEinkProfile(
                settings = colorHostSettings,
                dualScreenActive = true,
                isHybridEinkSecondary = true
            )
        )
        assertEquals(
            true to true,
            resolveEffectiveTerminalEinkProfile(
                settings = colorHostSettings.copy(einkColorAccentEnabled = true),
                dualScreenActive = true,
                isHybridEinkSecondary = true
            )
        )

        // Swapped so primary LCD shows terminal -> LCD uses color profile
        assertEquals(
            false to false,
            resolveEffectiveTerminalEinkProfile(
                settings = colorHostSettings.copy(dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY),
                dualScreenActive = true,
                isHybridEinkSecondary = true
            )
        )

        // Retroid Pocket Duo dual-AMOLED keeps color profile
        assertEquals(
            false to false,
            resolveEffectiveTerminalEinkProfile(
                settings = colorHostSettings,
                dualScreenActive = true,
                isHybridEinkSecondary = false
            )
        )
    }

    @Test
    fun `AppSettings preserves gamepadTerminalShortcutsEnabled across serialization and resets cleanly`() {
        val legacyJson = """{"visualTheme":"CLASSIC_CHARCOAL"}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertTrue(decodedLegacy.gamepadTerminalShortcutsEnabled)

        val disabled = AppSettings.freshDefaults().copy(gamepadTerminalShortcutsEnabled = false)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(disabled))
        assertFalse(roundTripped.gamepadTerminalShortcutsEnabled)

        val reset = disabled.resetDialogDefaults()
        assertTrue(reset.gamepadTerminalShortcutsEnabled)
    }

    @Test
    fun `shouldRequestRootGamepadFocus skips disabled blocked and already focused states`() {
        assertTrue(
            shouldRequestRootGamepadFocus(
                enabled = true,
                blocked = false,
                hasFocusInSubtree = false
            )
        )
        assertFalse(
            shouldRequestRootGamepadFocus(
                enabled = false,
                blocked = false,
                hasFocusInSubtree = false
            )
        )
        assertFalse(
            shouldRequestRootGamepadFocus(
                enabled = true,
                blocked = true,
                hasFocusInSubtree = false
            )
        )
        assertFalse(
            shouldRequestRootGamepadFocus(
                enabled = true,
                blocked = false,
                hasFocusInSubtree = true
            )
        )
    }

    @Test
    fun `left analog stick smoothly scrolls terminal ignores deadzone and leaves HAT events free`() {
        assertTrue(isJoystickInputSource(InputDevice.SOURCE_JOYSTICK))
        assertTrue(isJoystickInputSource(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK))
        assertFalse(isJoystickInputSource(InputDevice.SOURCE_DPAD))

        val stick = GamepadLeftStickScrollState()

        // Small drift inside deadzone does not scroll or consume
        assertEquals(
            LeftStickSampleResult(consumeEvent = false, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0.08f, axisY = -0.10f), enabled = true)
        )
        assertFalse(stick.isScrolling)

        // Pushing stick up triggers immediate 1-line scrollUp and engages scrolling
        assertEquals(
            LeftStickSampleResult(consumeEvent = true, immediateStep = AnalogScrollStep(scrollUp = true, steps = 1)),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = -0.60f), enabled = true)
        )
        assertTrue(stick.isScrolling)

        // Wait out initial delay (0.11s), then collect light-tilt vs full-tilt local scroll rate
        assertNull(stick.advance(dtSeconds = 0.08f, remoteWheelActive = false, l1Turbo = false))
        var lightSteps = 0
        repeat(10) {
            stick.advance(dtSeconds = 0.05f, remoteWheelActive = false, l1Turbo = false)?.let { step ->
                assertTrue(step.scrollUp)
                lightSteps += step.steps
            }
        }
        assertTrue("Light deflection should accumulate positive steps", lightSteps >= 2)

        // Full down tilt immediately reverses scroll direction and scrolls faster than light tilt
        assertEquals(
            LeftStickSampleResult(consumeEvent = true, immediateStep = AnalogScrollStep(scrollUp = false, steps = 1)),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = 1.0f), enabled = true)
        )
        assertNull(stick.advance(dtSeconds = 0.08f, remoteWheelActive = false, l1Turbo = false))
        var fullSteps = 0
        repeat(10) {
            stick.advance(dtSeconds = 0.05f, remoteWheelActive = false, l1Turbo = false)?.let { step ->
                assertFalse(step.scrollUp)
                fullSteps += step.steps
            }
        }
        assertTrue("Full tilt ($fullSteps) should exceed light tilt ($lightSteps)", fullSteps > lightSteps)

        // Remote TUI wheel throttling caps burst at 2 ticks while L1 turbo amplifies speed
        val turboRemoteStep = stick.advance(dtSeconds = 0.09f, remoteWheelActive = true, l1Turbo = true)
        assertTrue(turboRemoteStep != null && turboRemoteStep.steps <= 2)

        // Pure horizontal stick deflection consumes event (blocks synthetic DPAD) without scrolling
        assertEquals(
            LeftStickSampleResult(consumeEvent = true, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0.55f, axisY = 0.02f), enabled = true)
        )
        assertFalse(stick.isScrolling)

        // Return to center consumes final centering event, then passes subsequent idle samples through
        assertEquals(
            LeftStickSampleResult(consumeEvent = true, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true)
        )
        assertEquals(
            LeftStickSampleResult(consumeEvent = false, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true)
        )

        // HAT axis remains unconsumed so physical HAT D-pads still reach onPreviewKeyEvent
        assertEquals(
            LeftStickSampleResult(consumeEvent = false, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = -0.8f, hatY = -1f), enabled = true)
        )

        // Disabling resets all scroll state
        stick.onSample(LeftStickSample(axisX = 0f, axisY = -0.7f), enabled = true)
        assertTrue(stick.isScrolling)
        assertEquals(
            LeftStickSampleResult(consumeEvent = false, immediateStep = null),
            stick.onSample(LeftStickSample(axisX = 0f, axisY = -0.7f), enabled = false)
        )
        assertFalse(stick.isScrolling)
    }

    @Test
    fun `analog and digital triggers deduplicate L2 and R2 scroll cleanly`() {
        val state = GamepadModifierState()

        // Analog L trigger engages scroll-up at >= 0.55f with hysteresis until <= 0.25f, deduplicated against digital L2
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0.30f, rTrigger = 0f)
        )
        assertEquals(
            AnalogTriggerTransition(scrollUp = true, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0.70f, rTrigger = 0f)
        )
        // Digital L2 press on the same squeeze does not double-fire, while hold repeats keep scrolling
        assertFalse(state.updateDigitalL2(isDown = true, repeatCount = 0))
        assertTrue(state.updateDigitalL2(isDown = true, repeatCount = 1))
        assertFalse(state.updateDigitalL2(isDown = false, repeatCount = 0))
        // Still held above release threshold -> no second initial fire until released below 0.25f
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0.40f, rTrigger = 0f)
        )
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0.10f, rTrigger = 0f)
        )
        // Fresh L2 squeeze fires again
        assertTrue(state.updateDigitalL2(isDown = true, repeatCount = 0))
        assertFalse(state.updateDigitalL2(isDown = false, repeatCount = 0))

        // Analog R trigger engages scroll-down once per squeeze even if digital R2 also fires
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = true),
            state.updateAnalogTriggers(lTrigger = 0f, rTrigger = 0.80f)
        )
        assertFalse(state.updateDigitalR2(isDown = true, repeatCount = 0))
        assertTrue(state.updateDigitalR2(isDown = true, repeatCount = 1))
        assertFalse(state.updateDigitalR2(isDown = false, repeatCount = 0))
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0f, rTrigger = 0.90f)
        )
        assertEquals(
            AnalogTriggerTransition(scrollUp = false, scrollDown = false),
            state.updateAnalogTriggers(lTrigger = 0f, rTrigger = 0.10f)
        )
        assertTrue(state.updateDigitalR2(isDown = true, repeatCount = 0))
        assertFalse(state.updateDigitalR2(isDown = false, repeatCount = 0))
    }

    @Test
    fun `GamepadStickScrollBridge reset clears l1Held and invokes onHardwareCtrlChanged false`() {
        val bridge = GamepadStickScrollBridge()
        val ctrlStates = mutableListOf<Boolean>()
        bridge.onHardwareCtrlChanged = { held -> ctrlStates += held }

        bridge.modifierState.updateL1(isDown = true)
        bridge.l1Held = true
        // Simulate Compose resetting modifierState first before bridge.reset() runs
        bridge.modifierState.reset()
        bridge.reset()

        assertFalse(bridge.l1Held)
        assertFalse(bridge.modifierState.ctrlHeld)
        assertEquals(listOf(false), ctrlStates)
    }

    @Test
    fun `gamepad danger action guard protects Escape Ctrl-C and Ctrl-D with 2-tap and disarms cleanly`() {
        assertEquals(
            GuardedGamepadAction.ESCAPE,
            resolveGuardedGamepadAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE))
        )
        assertEquals(
            GuardedGamepadAction.CTRL_C,
            resolveGuardedGamepadAction(GamepadTerminalAction.SendSequence("\u0003"))
        )
        assertEquals(
            GuardedGamepadAction.CTRL_D,
            resolveGuardedGamepadAction(GamepadTerminalAction.SendSequence("\u0004"))
        )
        assertNull(resolveGuardedGamepadAction(GamepadTerminalAction.SendSequence("\u0002")))
        assertNull(resolveGuardedGamepadAction(GamepadTerminalAction.SendSpecialKey(SpecialKey.UP)))

        val guard = GamepadDangerActionGuard(armWindowMs = 1_500L, streakWindowMs = 1_200L)

        // First press arms without sending
        assertTrue(guard.evaluate(GuardedGamepadAction.CTRL_C, 1_000L) is GuardedGamepadDecision.Armed)
        // Second press within window allows
        assertEquals(GuardedGamepadDecision.Allow, guard.evaluate(GuardedGamepadAction.CTRL_C, 1_600L))
        // Rapid consecutive press within streak continues immediately
        assertEquals(GuardedGamepadDecision.Allow, guard.evaluate(GuardedGamepadAction.CTRL_C, 2_300L))
        // After streak window expires, requires fresh 2-tap
        assertTrue(guard.evaluate(GuardedGamepadAction.CTRL_C, 4_000L) is GuardedGamepadDecision.Armed)
        // Pressing another guarded action switches armed target instead of firing
        assertTrue(guard.evaluate(GuardedGamepadAction.ESCAPE, 4_400L) is GuardedGamepadDecision.Armed)
        // Timeout expires armed ESC
        assertTrue(guard.evaluate(GuardedGamepadAction.ESCAPE, 6_100L) is GuardedGamepadDecision.Armed)
        // Explicit reset disarms immediately
        guard.reset()
        assertTrue(guard.evaluate(GuardedGamepadAction.CTRL_D, 6_200L) is GuardedGamepadDecision.Armed)
    }

    @Test
    fun `right analog stick ignores light drift and diagonal brushes while stepping font size with soft hysteresis`() {
        val rightStick = GamepadRightStickZoomState()

        // Below 0.48f vertical threshold -> ignored (with 0.28f still consuming OS events past 0.22f)
        assertFalse(rightStick.onSample(RightStickSample(axisX = 0f, axisY = -0.18f), enabled = true))
        assertFalse(rightStick.isZooming)
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0f, axisY = -0.35f), enabled = true))
        assertFalse(rightStick.isZooming)

        // True 45-degree diagonal outside vertical cone does not zoom
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0.70f, axisY = -0.70f), enabled = true))
        assertFalse(rightStick.isZooming)

        // Ergonomic vertical tilt (>= 0.48f or minor thumb arc) engages immediately, steps +1sp after 55ms, repeats at 220ms
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0.10f, axisY = -0.55f), enabled = true))
        assertTrue(rightStick.isZooming)
        assertEquals(0, rightStick.advance(0.03f))
        // Soft hysteresis: dipping slightly to -0.40f (>= 0.36f) keeps zooming and preserves dwell!
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0.05f, axisY = -0.40f), enabled = true))
        assertTrue(rightStick.isZooming)
        assertEquals(1, rightStick.advance(0.03f))
        assertEquals(0, rightStick.advance(0.10f))
        assertEquals(0, rightStick.advance(0.10f))
        assertEquals(1, rightStick.advance(0.03f))

        // Dropping inside 0.36f release hysteresis stops zooming
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0f, axisY = -0.30f), enabled = true))
        assertFalse(rightStick.isZooming)

        // Tilting down switches direction cleanly after deliberate hold
        assertTrue(rightStick.onSample(RightStickSample(axisX = 0f, axisY = 0.65f), enabled = true))
        assertEquals(0, rightStick.advance(0.03f))
        assertEquals(-1, rightStick.advance(0.03f))

        rightStick.reset()
        assertFalse(rightStick.isZooming)
    }

    @Test
    fun `resolveGamepadHudStyle configures translucent scrims on danger arming and strict opaque monochrome on E-Ink`() {
        val neonDanger = resolveGamepadHudStyle(DeckVisualTheme.NEON_LIQUID_GLASS, 0.8f, GamepadHudKind.DANGER_ARM)
        val neonInfo = resolveGamepadHudStyle(DeckVisualTheme.NEON_LIQUID_GLASS, 0.8f, GamepadHudKind.INFO)
        assertTrue(neonDanger.scrimColor.alpha > 0f)
        assertEquals(Color.Transparent, neonInfo.scrimColor)
        assertTrue(neonDanger.glassFill.alpha in 0.7f..0.9f)
        assertEquals(CyberColors.CyberAmber, neonDanger.badgeText)
        assertEquals(NeonGlassColors.NeonCyanSoft, neonInfo.badgeText)

        val charcoalDanger = resolveGamepadHudStyle(DeckVisualTheme.CLASSIC_CHARCOAL, 0.5f, GamepadHudKind.DANGER_ARM)
        val charcoalInfo = resolveGamepadHudStyle(DeckVisualTheme.CLASSIC_CHARCOAL, 0.5f, GamepadHudKind.INFO)
        assertTrue(charcoalDanger.scrimColor.alpha > 0f)
        assertEquals(Color.Transparent, charcoalInfo.scrimColor)
        assertEquals(CyberColors.CyberAmber, charcoalDanger.badgeText)
        assertEquals(CyberColors.NeonGreen, charcoalInfo.badgeText)

        val parchmentDanger = resolveGamepadHudStyle(DeckVisualTheme.PAPER_PARCHMENT, 0.5f, GamepadHudKind.DANGER_ARM)
        val parchmentInfo = resolveGamepadHudStyle(DeckVisualTheme.PAPER_PARCHMENT, 0.5f, GamepadHudKind.INFO)
        assertTrue(parchmentDanger.scrimColor.alpha > 0f)
        assertEquals(Color.Transparent, parchmentInfo.scrimColor)
        assertEquals(ParchmentColors.AmberAccent, parchmentDanger.accentBarColor)
        assertEquals(ParchmentColors.ActiveAccent, parchmentInfo.accentBarColor)

        listOf(GamepadHudKind.DANGER_ARM, GamepadHudKind.INFO).forEach { kind ->
            val einkStyle = resolveGamepadHudStyle(DeckVisualTheme.EINK_MONOCHROME, 1f, kind)
            assertEquals(Color.Transparent, einkStyle.scrimColor)
            assertEquals(EinkMonochromeColors.PureWhite, einkStyle.classicFill)
            assertEquals(EinkMonochromeColors.PureBlack, einkStyle.classicBorder)
            assertEquals(EinkMonochromeColors.PureBlack, einkStyle.messageColor)
            assertEquals(EinkMonochromeColors.PureWhite, einkStyle.badgeText)
        }
    }

    @Test
    fun `resolveT9SyllableRailVisuals highlights typography color without heavy container boxes`() {
        val neon = resolveT9SyllableRailVisuals(CandidateBarThemeStyle(DeckVisualTheme.NEON_LIQUID_GLASS, 0.8f))
        assertEquals(NeonGlassColors.NeonCyan, neon.optionInk)
        assertEquals(NeonGlassColors.NeonPinkSoft, neon.lockedInk)
        assertFalse(neon.underlineLocked)

        val charcoal = resolveT9SyllableRailVisuals(CandidateBarThemeStyle(DeckVisualTheme.CLASSIC_CHARCOAL, 0.8f))
        assertEquals(CyberColors.CyberCyan, charcoal.optionInk)
        assertEquals(CyberColors.NeonGreen, charcoal.lockedInk)
        assertFalse(charcoal.underlineLocked)

        val parchment = resolveT9SyllableRailVisuals(CandidateBarThemeStyle(DeckVisualTheme.PAPER_PARCHMENT, 0.8f))
        assertEquals(ParchmentColors.ImeAccent, parchment.optionInk)
        assertEquals(ParchmentColors.ActiveAccent, parchment.lockedInk)
        assertFalse(parchment.underlineLocked)

        val eink = resolveT9SyllableRailVisuals(CandidateBarThemeStyle(DeckVisualTheme.EINK_MONOCHROME, 1f))
        assertEquals(EinkMonochromeColors.PureBlack, eink.optionInk)
        assertEquals(EinkMonochromeColors.PureBlack, eink.lockedInk)
        assertTrue(eink.underlineLocked)
    }

    @Test
    fun `resolveGamepadVisualFeedback chooses keycap pulse when visible and compact pill when missing or occluded`() {
        val labels = GamepadScrollPillLabels(
            scrollUp = "↑ 滚屏",
            scrollDown = "↓ 滚屏",
            pageUp = "↑ 翻页",
            pageDown = "↓ 翻页"
        )
        val fullVisible = setOf("SPECIAL:UP", "ENTER", "SPACE", "CTRL_CHAR:b", "MOD_CTRL")

        // Unobstructed visible keys pulse directly on the deck
        assertEquals(
            GamepadFeedbackResolution.KeycapPulse("SPECIAL:UP"),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SendSpecialKey(SpecialKey.UP),
                isActionVisible = { it in fullVisible },
                scrollLabels = labels
            )
        )
        assertEquals(
            GamepadFeedbackResolution.KeycapPulse("CTRL_CHAR:b"),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SendSequence("\u0002"),
                isActionVisible = { it in fullVisible },
                scrollLabels = labels
            )
        )

        // When Ctrl keycap is visible, LB -> MOD_CTRL indicator already lights it -> no duplicate pill
        assertEquals(
            GamepadFeedbackResolution.None,
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SetHardwareCtrl(true),
                isActionVisible = { it in fullVisible },
                scrollLabels = labels
            )
        )

        // When keycap is missing or occluded (e.g., T9 / Utility Board), fallback to compact top-edge pill
        assertEquals(
            GamepadFeedbackResolution.CompactPill(GamepadCompactPillPayload("RB", "^b", persistent = false)),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SendSequence("\u0002"),
                isActionVisible = { false },
                scrollLabels = labels
            )
        )
        assertEquals(
            GamepadFeedbackResolution.CompactPill(GamepadCompactPillPayload("LB", "CTRL", persistent = true)),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SetHardwareCtrl(true),
                isActionVisible = { false },
                scrollLabels = labels
            )
        )
        assertEquals(
            GamepadFeedbackResolution.ClearPersistentPill,
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.SetHardwareCtrl(false),
                isActionVisible = { false },
                scrollLabels = labels
            )
        )

        // Triggers always show subtle scroll/page capsule
        assertEquals(
            GamepadFeedbackResolution.CompactPill(GamepadCompactPillPayload("LT", "↑ 滚屏", persistent = false)),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = false),
                isActionVisible = { true },
                scrollLabels = labels
            )
        )
        assertEquals(
            GamepadFeedbackResolution.CompactPill(GamepadCompactPillPayload("LB+RT", "↓ 翻页", persistent = false)),
            resolveGamepadVisualFeedback(
                action = GamepadTerminalAction.ScrollTerminal(scrollUp = false, fastPage = true),
                isActionVisible = { true },
                scrollLabels = labels
            )
        )

        // Menu/deck toggle leave no pill clutter
        assertEquals(
            GamepadFeedbackResolution.None,
            resolveGamepadVisualFeedback(GamepadTerminalAction.ToggleQuickMenu, { true }, labels)
        )
        assertEquals(
            GamepadFeedbackResolution.None,
            resolveGamepadVisualFeedback(GamepadTerminalAction.TriggerSecondaryContextAction, { true }, labels)
        )
    }

    @Test
    fun `gamepad ctrl and esc actions request English IME while preserving arrows space and compound stick tmux`() {
        val ctrlSeqs = listOf("\u0002", "\u0003", "\u0004", "\u0017", "\u000c")
        ctrlSeqs.forEach { seq ->
            assertTrue(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSequence(seq)))
        }
        assertTrue(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE)))

        // Non-ctrl / editing / navigation / multi-byte self-contained stick tmux preserve current IME mode
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSequence(" ")))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSequence("\u0002p")))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSequence("\u0002n")))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSpecialKey(SpecialKey.UP)))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSpecialKey(SpecialKey.ENTER)))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.SendSpecialKey(SpecialKey.BACKSPACE)))
        assertFalse(shouldGamepadActionSwitchImeToEnglish(GamepadTerminalAction.ToggleQuickMenu))

        // Only Ctrl+C / Ctrl+D clear remote password prompt taint
        assertTrue(shouldGamepadActionClearPasswordPromptTaint(GamepadTerminalAction.SendSequence("\u0003")))
        assertTrue(shouldGamepadActionClearPasswordPromptTaint(GamepadTerminalAction.SendSequence("\u0004")))
        assertFalse(shouldGamepadActionClearPasswordPromptTaint(GamepadTerminalAction.SendSequence("\u0002")))
        assertFalse(
            shouldGamepadActionClearPasswordPromptTaint(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE))
        )
        assertFalse(shouldGamepadActionClearPasswordPromptTaint(GamepadTerminalAction.SendSequence("\u0002p")))
    }

    @Test
    fun `left stick horizontal tmux switch enforces 4-layer axis lock, cone, dwell, and snapback cooldown`() {
        val stick = GamepadLeftStickScrollState()

        // 1) Axis lock: vertical scroll lock blocks horizontal tmux even if thumb drifts sideward without recenter
        val vertStart = stick.onSample(LeftStickSample(axisX = 0f, axisY = -0.60f), enabled = true, nowMs = 100L)
        assertEquals(AnalogScrollStep(scrollUp = true, steps = 1), vertStart.immediateStep)
        stick.onSample(LeftStickSample(axisX = -0.90f, axisY = -0.10f), enabled = true, nowMs = 130L)
        assertNull(stick.advanceHorizontalTmux(0.10f))
        assertFalse(stick.hasActiveMotion)
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 200L)

        // 2) Diagonal outside both narrow cones triggers neither vertical scroll nor horizontal tmux
        val diagonal = stick.onSample(LeftStickSample(axisX = 0.72f, axisY = -0.50f), enabled = true, nowMs = 300L)
        assertNull(diagonal.immediateStep)
        assertNull(stick.advanceHorizontalTmux(0.10f))
        assertFalse(stick.hasActiveMotion)
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 350L)

        // 3) Firm left deflection arms horizontal tmux, waits 60ms dwell, fires single-shot PREVIOUS, blocks vertical leak
        val leftStart = stick.onSample(LeftStickSample(axisX = -0.85f, axisY = 0.05f), enabled = true, nowMs = 1_000L)
        assertNull(leftStart.immediateStep)
        assertTrue(stick.hasActiveMotion)
        assertNull(stick.advanceHorizontalTmux(0.05f))
        assertEquals(LeftStickTmuxWindowDirection.PREVIOUS, stick.advanceHorizontalTmux(0.015f))
        assertFalse(stick.hasActiveMotion)
        assertNull(stick.advanceHorizontalTmux(0.10f))

        // Tilting vertically without recentering does not leak scroll while still latched on horizontal lock
        val tiltAfterFire = stick.onSample(
            LeftStickSample(axisX = -0.85f, axisY = -0.50f),
            enabled = true,
            nowMs = 1_070L
        )
        assertNull(tiltAfterFire.immediateStep)

        // 4a) Direct overshoot across center without recentering (<= 0.18f) stays blocked
        stick.onSample(LeftStickSample(axisX = 0.85f, axisY = 0f), enabled = true, nowMs = 1_080L)
        assertNull(stick.advanceHorizontalTmux(0.10f))

        // 4b) Passing through center starts 160ms snapback cooldown; fast spring rebound within 160ms is rejected
        stick.onSample(LeftStickSample(axisX = 0.05f, axisY = 0f), enabled = true, nowMs = 1_100L)
        stick.onSample(LeftStickSample(axisX = 0.85f, axisY = 0f), enabled = true, nowMs = 1_180L)
        assertNull(stick.advanceHorizontalTmux(0.10f))
        assertFalse(stick.hasActiveMotion)

        // 4c) After cooldown expires (>= 1_260ms), pushing right arms and fires NEXT
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 1_270L)
        stick.onSample(LeftStickSample(axisX = 0.85f, axisY = 0f), enabled = true, nowMs = 1_280L)
        assertTrue(stick.hasActiveMotion)
        assertEquals(LeftStickTmuxWindowDirection.NEXT, stick.advanceHorizontalTmux(0.07f))

        // 4d) Aborting before 60ms dwell does not impose cooldown on immediate opposite push after recenter
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 1_500L)
        stick.onSample(LeftStickSample(axisX = -0.85f, axisY = 0f), enabled = true, nowMs = 2_000L)
        assertNull(stick.advanceHorizontalTmux(0.03f))
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 2_040L)
        stick.onSample(LeftStickSample(axisX = 0.85f, axisY = 0f), enabled = true, nowMs = 2_050L)
        assertEquals(LeftStickTmuxWindowDirection.NEXT, stick.advanceHorizontalTmux(0.07f))
    }

    @Test
    fun `stick guidance radar reports out-of-zone, dwelling, axis-locked, and cooldown and stays quiet once active`() {
        val bridge = GamepadStickScrollBridge()
        bridge.enabled = true
        bridge.radarEnabled = true

        // Idle stick -> no radar
        bridge.stickState.onSample(LeftStickSample(axisX = 0.05f, axisY = 0f), enabled = true, nowMs = 100L)
        bridge.refreshRadar(100L)
        assertNull(bridge.activeRadar)

        // Left stick diagonal outside both cones -> OUT_OF_ZONE
        bridge.stickState.onSample(LeftStickSample(axisX = 0.65f, axisY = -0.50f), enabled = true, nowMs = 120L)
        bridge.refreshRadar(120L)
        assertEquals(StickRadarSide.LEFT, bridge.activeRadar?.side)
        assertEquals(StickRadarZoneStatus.OUT_OF_ZONE, bridge.activeRadar?.status)

        // Vertical scroll active -> quiet (no radar clutter while scrolling), then sideward drag -> AXIS_LOCKED_OUT
        bridge.stickState.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 150L)
        bridge.stickState.onSample(LeftStickSample(axisX = 0f, axisY = -0.60f), enabled = true, nowMs = 170L)
        bridge.refreshRadar(170L)
        assertNull(bridge.activeRadar)
        bridge.stickState.onSample(LeftStickSample(axisX = -0.90f, axisY = -0.10f), enabled = true, nowMs = 190L)
        bridge.refreshRadar(190L)
        assertEquals(StickRadarZoneStatus.AXIS_LOCKED_OUT, bridge.activeRadar?.status)

        // Left stick firm horizontal hold -> DWELLING with ^b p, disappears once fired, COOLDOWN on spring rebound
        bridge.stickState.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 220L)
        bridge.stickState.onSample(LeftStickSample(axisX = -0.85f, axisY = 0f), enabled = true, nowMs = 250L)
        bridge.stickState.advanceHorizontalTmux(0.03f)
        bridge.refreshRadar(280L)
        assertEquals(StickRadarZoneStatus.DWELLING, bridge.activeRadar?.status)
        assertEquals("^b p", bridge.activeRadar?.targetLabel)
        assertEquals(0.5f, bridge.activeRadar?.dwellProgress ?: 0f, 0.05f)
        assertEquals(LeftStickTmuxWindowDirection.PREVIOUS, bridge.stickState.advanceHorizontalTmux(0.04f))
        bridge.refreshRadar(320L)
        assertNull(bridge.activeRadar)

        bridge.stickState.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 340L)
        bridge.stickState.onSample(LeftStickSample(axisX = 0.85f, axisY = 0f), enabled = true, nowMs = 400L)
        bridge.refreshRadar(400L)
        assertEquals(StickRadarZoneStatus.COOLDOWN, bridge.activeRadar?.status)

        // Right stick light tilt -> OUT_OF_ZONE; valid vertical -> DWELLING Aa+, clears after step emits
        bridge.stickState.reset()
        bridge.rightStickState.onSample(RightStickSample(axisX = 0f, axisY = -0.32f), enabled = true)
        bridge.refreshRadar(600L)
        assertEquals(StickRadarSide.RIGHT, bridge.activeRadar?.side)
        assertEquals(StickRadarZoneStatus.OUT_OF_ZONE, bridge.activeRadar?.status)

        bridge.rightStickState.onSample(RightStickSample(axisX = 0f, axisY = -0.58f), enabled = true)
        bridge.rightStickState.advance(0.03f)
        bridge.refreshRadar(630L)
        assertEquals(StickRadarZoneStatus.DWELLING, bridge.activeRadar?.status)
        assertEquals("Aa+", bridge.activeRadar?.targetLabel)
        assertEquals(1, bridge.rightStickState.advance(0.03f))
        bridge.refreshRadar(660L)
        assertNull(bridge.activeRadar)
    }

    @Test
    fun `stick radar styles enforce E-Ink monochrome quantization and settings persist cleanly`() {
        val eink = resolveGamepadStickRadarStyle(DeckVisualTheme.EINK_MONOCHROME, 1.0f)
        assertTrue(eink.isEink)
        assertEquals(EinkMonochromeColors.PureWhite, eink.panelFill)
        assertEquals(EinkMonochromeColors.PureBlack, eink.panelBorder)
        assertEquals(Color.Transparent, eink.primarySectorFill)
        assertEquals(0.30f, quantizeRadarValueForEink(0.34f), 0.001f)
        assertEquals(-0.75f, quantizeRadarValueForEink(-0.73f), 0.001f)

        val glass = resolveGamepadStickRadarStyle(DeckVisualTheme.NEON_LIQUID_GLASS, 0.8f)
        assertFalse(glass.isEink)
        assertTrue(glass.panelFill.alpha in 0.6f..0.9f)

        val defaults = AppSettings.freshDefaults()
        assertTrue(defaults.gamepadStickRadarEnabled)
        assertTrue(defaults.chineseQwertySwipeDownEnglish)
        val customized = defaults.copy(gamepadStickRadarEnabled = false, chineseQwertySwipeDownEnglish = false)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(customized))
        assertFalse(roundTripped.gamepadStickRadarEnabled)
        assertFalse(roundTripped.chineseQwertySwipeDownEnglish)
        val reset = roundTripped.resetDialogDefaults()
        assertTrue(reset.gamepadStickRadarEnabled)
        assertTrue(reset.chineseQwertySwipeDownEnglish)
    }

    @Test
    fun `resolveToggleLangSplitDownHintSegments highlights active script side across all themes`() {
        val langSpec = KeySpec(label = "中/英", subLabel = "全/雙", swipeDownLabel = "简/繁", action = "TOGGLE_LANG")
        val themeExpectedIdleAccent = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to NeonGlassColors.NeonCyan,
            DeckVisualTheme.CLASSIC_CHARCOAL to CyberColors.CyberCyan,
            DeckVisualTheme.PAPER_PARCHMENT to ParchmentColors.ActiveAccent,
            DeckVisualTheme.EINK_MONOCHROME to EinkMonochromeColors.PureBlack
        )

        for ((theme, expectedAccent) in themeExpectedIdleAccent) {
            val idleMods = ModifierIndicatorState(isChineseMode = false, isTraditionalChinese = false)
            val idleColors = resolveKeycapColors(langSpec, isPressed = false, modifiers = idleMods, visualTheme = theme)
            val simpSegments = resolveToggleLangSplitDownHintSegments(
                downHint = "S/T",
                isTraditionalChinese = false,
                visualTheme = theme,
                isPressed = false,
                colors = idleColors
            )!!
            assertEquals("S", simpSegments[0].text)
            assertEquals("/", simpSegments[1].text)
            assertEquals("T", simpSegments[2].text)
            assertTrue(simpSegments[0].isBold)
            assertFalse(simpSegments[1].isBold)
            assertFalse(simpSegments[2].isBold)
            assertEquals(expectedAccent, simpSegments[0].color)
            if (!theme.name.startsWith("EINK")) {
                assertEquals(0.45f, simpSegments[1].color.alpha, 0.01f)
                assertEquals(0.45f, simpSegments[2].color.alpha, 0.01f)
            } else {
                assertEquals(EinkMonochromeColors.DisabledBorder, simpSegments[2].color)
            }

            // Selected / pressed state uses colors.mainText for high-contrast active side
            val selectedMods = ModifierIndicatorState(isChineseMode = true, isTraditionalChinese = true)
            val selectedColors = resolveKeycapColors(
                langSpec,
                isPressed = false,
                modifiers = selectedMods,
                visualTheme = theme
            )
            val tradSegments = resolveToggleLangSplitDownHintSegments(
                downHint = "简/繁",
                isTraditionalChinese = true,
                visualTheme = theme,
                isPressed = false,
                colors = selectedColors
            )!!
            assertFalse(tradSegments[0].isBold)
            assertTrue(tradSegments[2].isBold)
            assertEquals(selectedColors.mainText, tradSegments[2].color)
        }

        val noSlashColors = resolveKeycapColors(langSpec, isPressed = false, modifiers = ModifierIndicatorState())
        assertNull(
            resolveToggleLangSplitDownHintSegments(
                downHint = "繁",
                isTraditionalChinese = true,
                visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
                isPressed = false,
                colors = noSlashColors
            )
        )
    }

    @Test
    fun `left stick imeCandidateMode emits one-shot expand and collapse without terminal scrolling`() {
        val stick = GamepadLeftStickScrollState()

        // Below 0.55f or diagonal outside cone does not trigger candidate action and does NOT scroll
        val lightDown = stick.onSample(
            sample = LeftStickSample(axisX = 0f, axisY = 0.40f),
            enabled = true,
            nowMs = 100L,
            imeCandidateMode = true
        )
        assertTrue(lightDown.consumeEvent)
        assertNull(lightDown.immediateStep)
        assertNull(lightDown.candidateAction)
        assertFalse(stick.isScrolling)

        // Firm down >= 0.55f inside cone emits EXPAND once without scrolling
        val expand = stick.onSample(
            sample = LeftStickSample(axisX = 0f, axisY = 0.72f),
            enabled = true,
            nowMs = 120L,
            imeCandidateMode = true
        )
        assertEquals(
            LeftStickSampleResult(
                consumeEvent = true,
                immediateStep = null,
                candidateAction = LeftStickCandidateAction.EXPAND
            ),
            expand
        )
        assertFalse(stick.isScrolling)
        assertNull(stick.advance(0.08f, remoteWheelActive = false, l1Turbo = false))

        // Holding or dipping to 0.30f (> recenterY) stays locked out
        assertNull(
            stick.onSample(
                sample = LeftStickSample(axisX = 0f, axisY = 0.85f),
                enabled = true,
                nowMs = 140L,
                imeCandidateMode = true
            ).candidateAction
        )
        assertNull(
            stick.onSample(
                sample = LeftStickSample(axisX = 0f, axisY = 0.30f),
                enabled = true,
                nowMs = 160L,
                imeCandidateMode = true
            ).candidateAction
        )
        assertNull(
            stick.onSample(
                sample = LeftStickSample(axisX = 0f, axisY = 0.75f),
                enabled = true,
                nowMs = 180L,
                imeCandidateMode = true
            ).candidateAction
        )

        // Recentering unlocks, then pushing up emits COLLAPSE once without scrolling
        stick.onSample(
            sample = LeftStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            nowMs = 200L,
            imeCandidateMode = true
        )
        val collapse = stick.onSample(
            sample = LeftStickSample(axisX = 0f, axisY = -0.68f),
            enabled = true,
            nowMs = 220L,
            imeCandidateMode = true
        )
        assertEquals(LeftStickCandidateAction.COLLAPSE, collapse.candidateAction)
        assertNull(collapse.immediateStep)
        assertFalse(stick.isScrolling)

        // Horizontal tmux switching still works normally while imeCandidateMode is true
        stick.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 300L, imeCandidateMode = true)
        stick.onSample(
            LeftStickSample(axisX = -0.85f, axisY = 0f),
            enabled = true,
            nowMs = 320L,
            imeCandidateMode = true
        )
        assertTrue(stick.hasActiveMotion)
        assertEquals(LeftStickTmuxWindowDirection.PREVIOUS, stick.advanceHorizontalTmux(0.07f))
    }

    @Test
    fun `right stick horizontal module switching enforces axis lock, dwell, cooldown, and radar feedback`() {
        val bridge = GamepadStickScrollBridge()
        bridge.enabled = true
        bridge.radarEnabled = true

        // 1) Disabled when allowHorizontalModuleSwitch = false
        assertTrue(
            bridge.rightStickState.onSample(
                RightStickSample(axisX = 0.85f, axisY = 0f),
                enabled = true,
                allowHorizontalModuleSwitch = false,
                nowMs = 100L
            )
        )
        assertFalse(bridge.rightStickState.hasActiveMotion)
        assertNull(bridge.rightStickState.advanceHorizontalModule(0.10f))

        // 2) Axis-lock: active vertical zoom blocks horizontal module switch until recentered
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 150L
        )
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = -0.60f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 170L
        )
        assertTrue(bridge.rightStickState.isZooming)
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0.90f, axisY = -0.05f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 190L
        )
        assertFalse(bridge.rightStickState.hasActiveMotion)
        assertNull(bridge.rightStickState.advanceHorizontalModule(0.10f))
        bridge.refreshRadar(190L)
        assertEquals(StickRadarZoneStatus.AXIS_LOCKED_OUT, bridge.activeRadar?.status)

        // 3) Diagonal outside horizontal cone does not switch modules
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 220L
        )
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0.72f, axisY = -0.50f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 240L
        )
        assertFalse(bridge.rightStickState.hasActiveMotion)
        assertNull(bridge.rightStickState.advanceHorizontalModule(0.10f))

        // 4) Firm right deflection dwells 60ms with radar "R→", fires NEXT once, blocks vertical leak
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 280L
        )
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0.85f, axisY = 0.05f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 300L
        )
        assertTrue(bridge.rightStickState.hasActiveMotion)
        assertNull(bridge.rightStickState.advanceHorizontalModule(0.03f))
        bridge.refreshRadar(330L)
        assertEquals(StickRadarSide.RIGHT, bridge.activeRadar?.side)
        assertEquals(StickRadarZoneStatus.DWELLING, bridge.activeRadar?.status)
        assertEquals("R→", bridge.activeRadar?.targetLabel)
        assertEquals(0.5f, bridge.activeRadar?.dwellProgress ?: 0f, 0.05f)

        assertEquals(RightStickModuleDirection.NEXT, bridge.rightStickState.advanceHorizontalModule(0.035f))
        assertFalse(bridge.rightStickState.hasActiveMotion)
        assertNull(bridge.rightStickState.advanceHorizontalModule(0.10f))
        bridge.refreshRadar(365L)
        assertNull(bridge.activeRadar)

        // Vertical drift during same hold does not leak zoom
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0.85f, axisY = -0.60f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 380L
        )
        assertFalse(bridge.rightStickState.isZooming)

        // 5) Recentering starts 160ms snapback cooldown, then opposite push fires PREVIOUS
        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 400L
        )
        bridge.rightStickState.onSample(
            RightStickSample(axisX = -0.85f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 480L
        )
        assertFalse(bridge.rightStickState.hasActiveMotion)
        bridge.refreshRadar(480L)
        assertEquals(StickRadarZoneStatus.COOLDOWN, bridge.activeRadar?.status)

        bridge.rightStickState.onSample(
            RightStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 570L
        )
        bridge.rightStickState.onSample(
            RightStickSample(axisX = -0.85f, axisY = 0f),
            enabled = true,
            allowHorizontalModuleSwitch = true,
            nowMs = 580L
        )
        assertTrue(bridge.rightStickState.hasActiveMotion)
        assertEquals(RightStickModuleDirection.PREVIOUS, bridge.rightStickState.advanceHorizontalModule(0.07f))
    }
}
