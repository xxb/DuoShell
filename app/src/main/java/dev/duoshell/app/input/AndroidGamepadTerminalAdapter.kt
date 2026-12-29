/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.input

import android.view.InputDevice
import android.view.KeyEvent

private val ANDROID_KEYCODE_TO_GAMEPAD_BUTTON: Map<Int, GamepadButton> = mapOf(
    KeyEvent.KEYCODE_DPAD_UP to GamepadButton.DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN to GamepadButton.DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT to GamepadButton.DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT to GamepadButton.DPAD_RIGHT,
    KeyEvent.KEYCODE_BUTTON_A to GamepadButton.BUTTON_A,
    KeyEvent.KEYCODE_BUTTON_B to GamepadButton.BUTTON_B,
    KeyEvent.KEYCODE_BUTTON_X to GamepadButton.BUTTON_X,
    KeyEvent.KEYCODE_BUTTON_Y to GamepadButton.BUTTON_Y,
    KeyEvent.KEYCODE_BUTTON_L1 to GamepadButton.BUTTON_L1,
    KeyEvent.KEYCODE_BUTTON_R1 to GamepadButton.BUTTON_R1,
    KeyEvent.KEYCODE_BUTTON_L2 to GamepadButton.BUTTON_L2,
    KeyEvent.KEYCODE_BUTTON_R2 to GamepadButton.BUTTON_R2,
    KeyEvent.KEYCODE_BUTTON_START to GamepadButton.BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_SELECT to GamepadButton.BUTTON_SELECT
)

/**
 * Returns whether [source] identifies an attached gamepad, joystick, or standalone D-pad controller,
 * excluding standard USB/Bluetooth hardware keyboards that also carry directional keys.
 */
fun isGamepadInputSource(source: Int): Boolean {
    val hasGamepad = (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    val hasJoystick = (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    val hasPureDpad = (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD &&
        (source and InputDevice.SOURCE_KEYBOARD) != InputDevice.SOURCE_KEYBOARD
    return hasGamepad || hasJoystick || hasPureDpad
}

/**
 * Translates an Android `KeyEvent.KEYCODE_*` into the shared platform-neutral [GamepadButton],
 * returning `null` for unmapped system keys (e.g., Volume keys).
 */
fun androidKeyCodeToGamepadButton(keyCode: Int): GamepadButton? = ANDROID_KEYCODE_TO_GAMEPAD_BUTTON[keyCode]

/**
 * Translates a physical Android gamepad [keyCode] event into a [GamepadTerminalAction] by delegating
 * to `:shared`'s single-source [mapGamepadButton], returning `null` if [keyCode] is unmapped so
 * system defaults remain unaffected.
 */
fun mapGamepadKeyEvent(
    keyCode: Int,
    isKeyDown: Boolean,
    repeatCount: Int,
    modifierState: GamepadModifierState
): GamepadTerminalAction? {
    val button = androidKeyCodeToGamepadButton(keyCode) ?: return null
    return mapGamepadButton(
        button = button,
        isKeyDown = isKeyDown,
        repeatCount = repeatCount,
        modifierState = modifierState
    )
}
