/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import android.content.pm.ActivityInfo

/**
 * Maps [ScreenOrientationMode] to the corresponding Android [ActivityInfo] orientation constant.
 */
fun ScreenOrientationMode.toAndroidRequestedOrientation(): Int = when (this) {
    ScreenOrientationMode.FOLLOW_SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    ScreenOrientationMode.LOCK_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    ScreenOrientationMode.LOCK_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
}
