/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.input

import dev.duoshell.terminal.SpecialKey
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GamepadCommonTest {
    @Test
    fun mapsDirectButtonsL1ChordsR1TmuxAndTriggerDeduplication() {
        val mod = GamepadModifierState()

        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.UP),
            mapGamepadButton(GamepadButton.DPAD_UP, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.ENTER),
            mapGamepadButton(GamepadButton.BUTTON_A, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE),
            mapGamepadButton(GamepadButton.BUTTON_B, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence(" "),
            mapGamepadButton(GamepadButton.BUTTON_Y, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0002"),
            mapGamepadButton(GamepadButton.BUTTON_R1, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.ToggleQuickMenu,
            mapGamepadButton(GamepadButton.BUTTON_START, isKeyDown = true, modifierState = mod)
        )

        // Hold L1 -> hardware Ctrl + chord layer
        assertEquals(
            GamepadTerminalAction.SetHardwareCtrl(true),
            mapGamepadButton(GamepadButton.BUTTON_L1, isKeyDown = true, modifierState = mod)
        )
        assertTrue(mod.ctrlHeld)
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.PAGE_UP),
            mapGamepadButton(GamepadButton.DPAD_UP, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSpecialKey(SpecialKey.HOME),
            mapGamepadButton(GamepadButton.DPAD_LEFT, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0004"),
            mapGamepadButton(GamepadButton.BUTTON_A, isKeyDown = true, modifierState = mod)
        )
        assertEquals(
            GamepadTerminalAction.SendSequence("\u0003"),
            mapGamepadButton(GamepadButton.BUTTON_B, isKeyDown = true, modifierState = mod)
        )
        // Guarded repeat press suppressed
        assertEquals(
            GamepadTerminalAction.ConsumedNoOp,
            mapGamepadButton(GamepadButton.BUTTON_B, isKeyDown = true, repeatCount = 1, modifierState = mod)
        )

        // L2 fast page scroll when L1 held, and analog trigger dedup does not double-fire
        assertEquals(
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = true),
            mapGamepadButton(GamepadButton.BUTTON_L2, isKeyDown = true, modifierState = mod)
        )
        val analogDup = mod.updateAnalogTriggers(lTrigger = 0.9f, rTrigger = 0f)
        assertFalse(analogDup.scrollUp)

        // Release L1
        assertEquals(
            GamepadTerminalAction.SetHardwareCtrl(false),
            mapGamepadButton(GamepadButton.BUTTON_L1, isKeyDown = false, modifierState = mod)
        )
        assertFalse(mod.ctrlHeld)
    }

    @Test
    fun encodesDecckmApplicationCursorKeysAndDangerGuard() {
        val up = GamepadTerminalAction.SendSpecialKey(SpecialKey.UP)
        val home = GamepadTerminalAction.SendSpecialKey(SpecialKey.HOME)
        assertContentEquals("\u001B[A".encodeToByteArray(), encodeGamepadActionBytes(up, applicationCursorKeys = false))
        assertContentEquals("\u001BOA".encodeToByteArray(), encodeGamepadActionBytes(up, applicationCursorKeys = true))
        assertContentEquals(
            "\u001B[H".encodeToByteArray(),
            encodeGamepadActionBytes(home, applicationCursorKeys = false)
        )
        assertContentEquals(
            "\u001BOH".encodeToByteArray(),
            encodeGamepadActionBytes(home, applicationCursorKeys = true)
        )
        assertNull(encodeGamepadActionBytes(GamepadTerminalAction.ToggleQuickMenu))

        val emu = dev.duoshell.terminal.TerminalEmulator()
        emu.processText("\u001B[?1h\u001B[>1u")
        val esc = GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE)
        assertContentEquals("\u001B[27u".encodeToByteArray(), encodeGamepadActionBytes(esc, emu))
        assertContentEquals("\u001B[A".encodeToByteArray(), encodeGamepadActionBytes(up, emu))

        val guard = GamepadDangerActionGuard(armWindowMs = 1500L, streakWindowMs = 1200L)
        assertTrue(guard.evaluate(GuardedGamepadAction.CTRL_C, 100L) is GuardedGamepadDecision.Armed)
        assertEquals(GuardedGamepadDecision.Allow, guard.evaluate(GuardedGamepadAction.CTRL_C, 500L))
        // Rapid streak allows immediate follow-up
        assertEquals(GuardedGamepadDecision.Allow, guard.evaluate(GuardedGamepadAction.CTRL_C, 1000L))
        // Expired streak requires arming again
        assertTrue(guard.evaluate(GuardedGamepadAction.CTRL_C, 3000L) is GuardedGamepadDecision.Armed)
    }

    @Test
    fun leftStickScrollDeadzoneCurveAndTurboCadence() {
        val state = GamepadLeftStickScrollState()

        // Inside deadzone produces no scroll
        val dead = state.onSample(LeftStickSample(axisX = 0.05f, axisY = -0.15f), enabled = true, nowMs = 10L)
        assertNull(dead.immediateStep)
        assertFalse(state.isScrolling)

        // Deflect up past deadzone -> immediate 1-line step, then hold delay before ramping
        val engaged = state.onSample(LeftStickSample(axisX = 0f, axisY = -0.95f), enabled = true, nowMs = 20L)
        assertEquals(AnalogScrollStep(scrollUp = true, steps = 1), engaged.immediateStep)
        assertTrue(state.isScrolling)
        assertNull(state.advance(dtSeconds = 0.05f, remoteWheelActive = false, l1Turbo = false))

        // After initial hold delay, quadratic curve emits multiple scroll lines
        val burst = state.advance(dtSeconds = 0.10f, remoteWheelActive = false, l1Turbo = true)
        assertNotNull(burst)
        assertTrue(burst.scrollUp)
        assertTrue(burst.steps >= 1)

        // Recenter stops scrolling cleanly
        state.onSample(LeftStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 300L)
        assertFalse(state.isScrolling)
    }

    @Test
    fun rightStickZoomEmitsSteppedDeltasWithHysteresis() {
        val zoom = GamepadRightStickZoomState()
        assertTrue(zoom.onSample(RightStickSample(axisX = 0f, axisY = -0.8f), enabled = true, nowMs = 10L))
        assertTrue(zoom.isZooming)
        assertEquals(0, zoom.advance(0.02f))
        assertEquals(1, zoom.advance(0.05f))
        assertEquals(0, zoom.advance(0.10f))
        assertEquals(0, zoom.advance(0.10f))
        assertEquals(1, zoom.advance(0.05f))

        zoom.onSample(RightStickSample(axisX = 0f, axisY = 0f), enabled = true, nowMs = 400L)
        assertFalse(zoom.isZooming)
    }
}
