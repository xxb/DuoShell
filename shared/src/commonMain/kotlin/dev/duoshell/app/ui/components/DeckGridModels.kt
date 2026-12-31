/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Stable
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings

enum class FlickDirection {
    UP,
    DOWN
}

const val DUAL_SCREEN_SPACEBAR_ROW_WEIGHT = 0.72f
const val INTER_KEY_GAP_DP = 6.0f

private val DEFERRED_FIXED_FLICK_ACTIONS = setOf(
    "BACKSPACE",
    "SPACE",
    "T9_KEY_1",
    "CLEAR_PREEDIT",
    "TOGGLE_LANG",
    "TOGGLE_FN",
    "TOGGLE_L1",
    "LAYER_L1",
    "PASTE_CLIPBOARD",
    "ENTER"
)

val KeySpec.hasFlickAction: Boolean
    get() = swipeUpAction.isNotEmpty() || swipeDownAction.isNotEmpty()

fun KeySpec.flickAction(direction: FlickDirection): String = when (direction) {
    FlickDirection.UP -> swipeUpAction
    FlickDirection.DOWN -> swipeDownAction
}

fun KeySpec.flickLabel(direction: FlickDirection): String = when (direction) {
    FlickDirection.UP -> swipeUpLabel
    FlickDirection.DOWN -> swipeDownLabel
}

fun ModifierIndicatorState.isChineseQwertyMode(): Boolean =
    isChineseMode && (chineseBadge.startsWith("全拼") || chineseBadge.startsWith("小鶴"))

fun KeySpec.effectiveSwipeDownAction(
    isChineseQwertyMode: Boolean,
    chineseSwipeDownEnglishEnabled: Boolean,
    hasChinesePreEdit: Boolean = true
): String = when {
    swipeDownAction == "CLEAR_PREEDIT" && !hasChinesePreEdit -> ""
    swipeDownAction.isNotEmpty() -> swipeDownAction
    isChineseQwertyMode && chineseSwipeDownEnglishEnabled && action.isLowercaseLetterCharAction() ->
        "ASCII_LITERAL:${action[5]}"
    else -> ""
}

fun KeySpec.effectiveSwipeDownPreviewLabel(
    modifiers: ModifierIndicatorState,
    isChineseQwertyMode: Boolean,
    chineseSwipeDownEnglishEnabled: Boolean,
    strings: AppStrings?
): String = when {
    swipeDownLabel.isNotEmpty() -> strings?.localizeKeyFlickLabel(swipeDownLabel) ?: swipeDownLabel
    isChineseQwertyMode && chineseSwipeDownEnglishEnabled && action.isLowercaseLetterCharAction() -> {
        val ch = action[5]
        if (modifiers.shiftActive || modifiers.shiftLocked) ch.uppercaseChar().toString() else ch.toString()
    }
    else -> ""
}

fun String.isLowercaseLetterCharAction(): Boolean = startsWith("CHAR:") && length == 6 && this[5] in 'a'..'z'

fun String.isT9DigitAction(): Boolean = startsWith("T9_DIGIT:") && length == 10 && this[9] in '2'..'9'

private fun KeySpec.isFlickDeferrableAction(): Boolean = action.startsWith("CHAR:") ||
    action.startsWith("RAW:") ||
    action.startsWith("T9_DIGIT:") ||
    action.startsWith("SPECIAL:") ||
    action.startsWith("CTRL_CHAR:") ||
    action.startsWith("T9_PUNCT:") ||
    action.startsWith("ASCII_SYMBOL:") ||
    action in DEFERRED_FIXED_FLICK_ACTIONS

/**
 * Keys whose primary action directly mutates terminal PTY state or commits active Chinese pre-edit
 * on frame-0 key-down defer their tap action to finger release whenever directional flick or
 * spacebar cursor scrubbing is active.
 */
fun KeySpec.defersPrimaryToTapRelease(
    swipeUpEnabled: Boolean,
    spacebarScrubEnabled: Boolean = false,
    isChinesePreEditMode: Boolean = false
): Boolean = when {
    spacebarScrubEnabled && action == "SPACE" -> true
    !swipeUpEnabled || !hasFlickAction -> false
    isChinesePreEditMode && (action.isLowercaseLetterCharAction() || action.isT9DigitAction()) -> false
    else -> isFlickDeferrableAction()
}

@Suppress("FunctionOnlyReturningConstant", "UNUSED_PARAMETER")
fun resolveInterKeyGapDp(visualTheme: DeckVisualTheme): Float = INTER_KEY_GAP_DP

/**
 * Root-window coordinates of a struck keycap used to anchor the finger-following cloud bubble.
 */
data class KeyStrikeAnchorReport(
    val anchorRootX: Float,
    val keyTopRootY: Float,
    val keyBottomRootY: Float
)

/**
 * Optional press-session-aware key event listener so split or overlapping MultiTouchDeckGrids
 * can bind deferred taps, repeats, bidirectional flicks, and scrub cancellations to an exact physical touch.
 */
@Stable
interface MultiTouchKeySessionListener {
    fun onKeyDown(spec: KeySpec, pressToken: Any)
    fun onKeyUp(spec: KeySpec, cancelled: Boolean, pressToken: Any)
    fun onKeyRepeat(spec: KeySpec, pressToken: Any)
    fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any)
    fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any) {}
    fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any) {
        if (direction == FlickDirection.UP) {
            onKeySwipeUpAdjust(spec, pressToken)
        }
    }
    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any): Boolean
}
