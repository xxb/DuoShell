/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

fun isAuroraMotionLifecycleStarted(lifecycleState: Lifecycle.State): Boolean =
    lifecycleState.isAtLeast(Lifecycle.State.STARTED)

private fun isAndroidAmbientMotionAllowed(context: Context): Boolean {
    val animScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return animScale > 0.01f && pm?.isPowerSaveMode != true
}

fun isKeyPulseMotionAllowed(
    context: Context,
    motionSuppressed: Boolean = false,
    forceOverride: Boolean? = null
): Boolean = when {
    forceOverride != null -> forceOverride
    motionSuppressed -> false
    else -> isAndroidAmbientMotionAllowed(context)
}

@Composable
actual fun rememberAmbientMotionPolicy(): Pair<Boolean, () -> Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isUiStarted = isAuroraMotionLifecycleStarted(lifecycleState)
    val currentIsUiStarted by rememberUpdatedState(isUiStarted)
    val canContinue = remember(context) {
        { currentIsUiStarted && isAndroidAmbientMotionAllowed(context) }
    }
    return isUiStarted to canContinue
}
