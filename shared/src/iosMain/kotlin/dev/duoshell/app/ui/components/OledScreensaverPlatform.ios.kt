/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSDate
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIScreen
import platform.UIKit.UIWindowScene

private fun resolveActiveIosScreen(): UIScreen {
    val scenes = UIApplication.sharedApplication.connectedScenes
    val activeScene = scenes.firstOrNull { scene ->
        (scene as? UIWindowScene)?.activationState == UISceneActivationStateForegroundActive
    } as? UIWindowScene
    return activeScene?.screen ?: UIScreen.mainScreen
}

actual fun formatCurrentLocalClockHm(): String {
    val components = NSCalendar.currentCalendar.components(
        NSCalendarUnitHour or NSCalendarUnitMinute,
        fromDate = NSDate()
    )
    val hour = components.hour.toInt().toString().padStart(2, '0')
    val minute = components.minute.toInt().toString().padStart(2, '0')
    return "$hour:$minute"
}

@Composable
actual fun OledScreensaverBrightnessEffect(active: Boolean, isForeground: Boolean, targetBrightness: Float) {
    var savedBrightness by remember { mutableStateOf<Double?>(null) }
    val shouldDim = active && isForeground

    DisposableEffect(shouldDim) {
        val screen = resolveActiveIosScreen()
        if (shouldDim) {
            if (savedBrightness == null) {
                savedBrightness = screen.brightness
            }
            screen.brightness = targetBrightness.toDouble().coerceIn(0.01, 1.0)
        } else {
            savedBrightness?.let { original ->
                screen.brightness = original
                savedBrightness = null
            }
        }
        onDispose {
            savedBrightness?.let { original ->
                screen.brightness = original
                savedBrightness = null
            }
        }
    }

    LaunchedEffect(shouldDim, targetBrightness) {
        if (shouldDim && savedBrightness != null) {
            resolveActiveIosScreen().brightness = targetBrightness.toDouble().coerceIn(0.01, 1.0)
        }
    }
}
