/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.lowPowerModeEnabled
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification

private fun isIosAmbientMotionAllowed(): Boolean =
    !NSProcessInfo.processInfo.lowPowerModeEnabled && !UIAccessibilityIsReduceMotionEnabled()

@Composable
actual fun rememberAmbientMotionPolicy(): Pair<Boolean, () -> Boolean> {
    var isActive by remember {
        mutableStateOf(
            UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
        )
    }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val mainQueue = NSOperationQueue.mainQueue
        val activeObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = mainQueue
        ) { _ -> isActive = true }
        val resignObserver = center.addObserverForName(
            name = UIApplicationWillResignActiveNotification,
            `object` = null,
            queue = mainQueue
        ) { _ -> isActive = false }
        onDispose {
            center.removeObserver(activeObserver)
            center.removeObserver(resignObserver)
        }
    }
    val currentActive by rememberUpdatedState(isActive)
    val canContinue = remember {
        { currentActive && isIosAmbientMotionAllowed() }
    }
    return isActive to canContinue
}
