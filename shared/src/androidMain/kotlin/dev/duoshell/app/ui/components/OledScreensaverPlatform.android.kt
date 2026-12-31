/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar

private tailrec fun Context.unwrapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> {
        val next = baseContext
        if (next == null || next === this) null else next.unwrapActivity()
    }
    else -> null
}

private fun applyWindowScreenBrightness(window: Window, brightness: Float) {
    val attrs = window.attributes
    attrs.screenBrightness = brightness
    window.attributes = attrs
}

actual fun formatCurrentLocalClockHm(): String {
    val calendar = Calendar.getInstance()
    val hour = calendar.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val minute = calendar.get(Calendar.MINUTE).toString().padStart(2, '0')
    return "$hour:$minute"
}

@Composable
actual fun OledScreensaverBrightnessEffect(active: Boolean, isForeground: Boolean, targetBrightness: Float) {
    val context = LocalContext.current
    val activity = remember(context) { context.unwrapActivity() }
    var hasAppliedScreensaverBrightness by remember { mutableStateOf(false) }

    // Brightness invariant: never override on initial active=false, apply [targetBrightness] when
    // active=true, and strictly restore BRIGHTNESS_OVERRIDE_NONE on active=false AND onDispose.
    DisposableEffect(activity, active) {
        val window = activity?.window
        if (active && window != null) {
            applyWindowScreenBrightness(window, targetBrightness)
            hasAppliedScreensaverBrightness = true
        } else if (!active && hasAppliedScreensaverBrightness && window != null) {
            applyWindowScreenBrightness(window, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            hasAppliedScreensaverBrightness = false
        }
        onDispose {
            if (active && window != null) {
                applyWindowScreenBrightness(window, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
                hasAppliedScreensaverBrightness = false
            }
        }
    }

    LaunchedEffect(activity, active, targetBrightness) {
        val window = activity?.window
        if (active && window != null && hasAppliedScreensaverBrightness) {
            applyWindowScreenBrightness(window, targetBrightness)
        }
    }
}
