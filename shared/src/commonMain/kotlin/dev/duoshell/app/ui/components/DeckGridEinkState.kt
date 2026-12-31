/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

const val EINK_PRESSED_OUTER_EXPANSION_DP = 2.0f

fun isEinkKeyFeedbackAllowed(isEinkTheme: Boolean, isUiStarted: Boolean, occluded: Boolean): Boolean =
    isEinkTheme && isUiStarted && !occluded

fun resolveCellPressedState(
    cellId: Int,
    pressedCellIds: Collection<Int>,
    gamepadPressedCellIds: Collection<Int>,
    einkHoldTokens: Map<Int, Int>,
    einkFeedbackAllowed: Boolean
): Boolean = cellId in pressedCellIds ||
    cellId in gamepadPressedCellIds ||
    (einkFeedbackAllowed && einkHoldTokens.containsKey(cellId))

fun beginEinkHoldToken(holdTokens: MutableMap<Int, Int>, cellId: Int, nextToken: Int): Int {
    holdTokens[cellId] = nextToken
    return nextToken
}

fun finishEinkHoldToken(
    holdTokens: MutableMap<Int, Int>,
    cellId: Int,
    expectedToken: Int,
    lockedFlicks: MutableMap<Int, FlickDirection>? = null
): Boolean {
    if (holdTokens[cellId] != expectedToken) return false
    holdTokens.remove(cellId)
    lockedFlicks?.remove(cellId)
    return true
}

fun resolveBinaryEinkFlickDirection(lockedDirection: FlickDirection?, visualProgress: Float = 0f): FlickDirection? =
    when {
        lockedDirection != null -> lockedDirection
        visualProgress >= 0.99f -> FlickDirection.UP
        visualProgress <= -0.99f -> FlickDirection.DOWN
        else -> null
    }

data class KeycapFlickVisualState(
    val flickProgress: Float,
    val isBinaryEink: Boolean
)

fun resolveKeycapFlickVisualState(
    pulseMotionAllowed: Boolean,
    animatedFlickProgress: Float,
    einkFeedbackAllowed: Boolean,
    einkLockedFlick: FlickDirection?
): KeycapFlickVisualState = when {
    pulseMotionAllowed -> KeycapFlickVisualState(
        flickProgress = animatedFlickProgress.coerceIn(-1f, 1f),
        isBinaryEink = false
    )
    einkFeedbackAllowed && einkLockedFlick != null -> KeycapFlickVisualState(
        flickProgress = if (einkLockedFlick == FlickDirection.UP) 1f else -1f,
        isBinaryEink = true
    )
    else -> KeycapFlickVisualState(flickProgress = 0f, isBinaryEink = false)
}
