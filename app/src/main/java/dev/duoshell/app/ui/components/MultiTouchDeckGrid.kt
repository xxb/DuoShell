/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ModifierIndicatorState(
    val fnActive: Boolean = false,
    val fnLocked: Boolean = false,
    val shiftActive: Boolean = false,
    val shiftLocked: Boolean = false,
    val ctrlActive: Boolean = false,
    val ctrlLocked: Boolean = false,
    val altActive: Boolean = false,
    val altLocked: Boolean = false,
    val superActive: Boolean = false,
    val superLocked: Boolean = false,
    val isChineseMode: Boolean = false,
    val chineseBadge: String = "全拼",
    val asciiBypassActive: Boolean = false,
    val hasChinesePreEdit: Boolean = false,
    val t9SubPanel: T9SubPanel = T9SubPanel.NONE,
    val t9SymbolCategory: T9SymbolCategory = T9SymbolCategory.COMMON,
    val isTraditionalChinese: Boolean = false
)

enum class FlickDirection {
    UP,
    DOWN
}

internal val KeySpec.hasFlickAction: Boolean
    get() = swipeUpAction.isNotEmpty() || swipeDownAction.isNotEmpty()

internal fun KeySpec.flickAction(direction: FlickDirection): String = when (direction) {
    FlickDirection.UP -> swipeUpAction
    FlickDirection.DOWN -> swipeDownAction
}

internal fun KeySpec.flickLabel(direction: FlickDirection): String = when (direction) {
    FlickDirection.UP -> swipeUpLabel
    FlickDirection.DOWN -> swipeDownLabel
}

internal fun ModifierIndicatorState.isChineseQwertyMode(): Boolean =
    isChineseMode && (chineseBadge.startsWith("全拼") || chineseBadge.startsWith("小鶴"))

internal fun KeySpec.effectiveSwipeDownAction(
    isChineseQwertyMode: Boolean,
    chineseSwipeDownEnglishEnabled: Boolean,
    hasChinesePreEdit: Boolean = true
): String {
    if (swipeDownAction == "CLEAR_PREEDIT" && !hasChinesePreEdit) return ""
    if (swipeDownAction.isNotEmpty()) return swipeDownAction
    if (isChineseQwertyMode && chineseSwipeDownEnglishEnabled && action.isLowercaseLetterCharAction()) {
        return "ASCII_LITERAL:${action[5]}"
    }
    return ""
}

internal fun KeySpec.effectiveSwipeDownPreviewLabel(
    modifiers: ModifierIndicatorState,
    isChineseQwertyMode: Boolean,
    chineseSwipeDownEnglishEnabled: Boolean,
    strings: AppStrings?
): String {
    if (swipeDownLabel.isNotEmpty()) {
        return strings?.localizeKeyFlickLabel(swipeDownLabel) ?: swipeDownLabel
    }
    if (isChineseQwertyMode && chineseSwipeDownEnglishEnabled && action.isLowercaseLetterCharAction()) {
        val ch = action[5]
        return if (modifiers.shiftActive || modifiers.shiftLocked) ch.uppercaseChar().toString() else ch.toString()
    }
    return ""
}

internal fun String.isLowercaseLetterCharAction(): Boolean = startsWith("CHAR:") && length == 6 && this[5] in 'a'..'z'

internal fun String.isT9DigitAction(): Boolean = startsWith("T9_DIGIT:") && length == 10 && this[9] in '2'..'9'

private fun KeySpec.isFlickDeferrableAction(): Boolean = action.startsWith("CHAR:") ||
    action.startsWith("RAW:") ||
    action.startsWith("T9_DIGIT:") ||
    action.startsWith("SPECIAL:") ||
    action.startsWith("CTRL_CHAR:") ||
    action.startsWith("T9_PUNCT:") ||
    action.startsWith("ASCII_SYMBOL:") ||
    action in DEFERRED_FIXED_FLICK_ACTIONS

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

/**
 * Keys whose primary action directly mutates terminal PTY state or commits active Chinese pre-edit
 * on frame-0 key-down defer their tap action to finger release whenever directional flick (`swipeUpAction`
 * or `swipeDownAction`) or spacebar horizontal cursor scrubbing (`spacebarScrubEnabled && action == "SPACE"`) is active.
 * In Chinese mode without `/@` bypass or active modifiers, lowercase `CHAR:a..z` and `T9_DIGIT:2..9`
 * stay on frame-0 pre-edit so candidate bars appear with 0ms latency and roll back cleanly on flick.
 * Note: single-tap Side Rail keys carry empty flick actions and therefore never defer.
 */
internal fun KeySpec.defersPrimaryToTapRelease(
    swipeUpEnabled: Boolean,
    spacebarScrubEnabled: Boolean = false,
    isChinesePreEditMode: Boolean = false
): Boolean {
    if (spacebarScrubEnabled && action == "SPACE") return true
    if (!swipeUpEnabled || !hasFlickAction) return false
    if (isChinesePreEditMode && (action.isLowercaseLetterCharAction() || action.isT9DigitAction())) {
        return false
    }
    return isFlickDeferrableAction()
}

/**
 * Resolves the primary keycap face label:
 * - `CHAR:a..z` letter keys render **lowercase** whenever `Shift` is neither active nor locked
 *   (across both English and Chinese modes, including after toggling `中 -> EN`), and **uppercase**
 *   only when `Shift` is active or locked.
 */
internal fun resolveKeyDisplayLabel(
    spec: KeySpec,
    modifiers: ModifierIndicatorState,
    useFallbackPasteEmoji: Boolean = false,
    strings: AppStrings? = null
): String = if (strings != null) {
    strings.localizeKeyDisplayLabel(spec, modifiers, useFallbackPasteEmoji)
} else {
    when {
        spec.action == "TOGGLE_LANG" -> if (modifiers.isChineseMode) "中" else "EN"
        spec.action == "T9_KEY_1" -> if (modifiers.hasChinesePreEdit) "分词" else "/"
        spec.action == "PASTE_CLIPBOARD" && useFallbackPasteEmoji -> "📋"
        spec.action.startsWith("CHAR:") && spec.label.length == 1 && spec.label[0].isLetter() -> {
            if (modifiers.shiftActive || modifiers.shiftLocked) spec.label.uppercase() else spec.label.lowercase()
        }
        else -> spec.label
    }
}

private fun AppStrings?.localizeSubLabel(spec: KeySpec): String = this?.localizeKeySubLabel(spec) ?: spec.subLabel

private fun AppStrings?.localizeFlick(rawLabel: String): String = this?.localizeKeyFlickLabel(rawLabel) ?: rawLabel

internal fun stripTraditionalBadgeSuffix(badge: String): String = badge.removeSuffix("·繁").removeSuffix("·T")

internal fun resolveKeyHintLabel(
    spec: KeySpec,
    modifiers: ModifierIndicatorState,
    showLockBar: Boolean,
    strings: AppStrings? = null
): String = when {
    spec.action in setOf("TOGGLE_FN", "TOGGLE_L1", "LAYER_L1") ->
        if (modifiers.fnActive) "ON" else strings.localizeSubLabel(spec)
    spec.action == "TOGGLE_LANG" ->
        stripTraditionalBadgeSuffix(strings?.localizeChineseBadge(modifiers.chineseBadge) ?: modifiers.chineseBadge)
    showLockBar -> "LOCK"
    spec.subLabel.isNotEmpty() -> strings.localizeSubLabel(spec)
    spec.swipeUpLabel.isNotEmpty() && !spec.swipeUpLabel.equals(spec.label, ignoreCase = true) ->
        strings.localizeFlick(spec.swipeUpLabel)
    else -> ""
}

@Suppress("UNUSED_PARAMETER")
internal fun resolveInterKeyGapDp(visualTheme: DeckVisualTheme): Float = 6.0f

internal data class ResolvedKeycapColors(
    val fill: Color,
    val border: Color,
    val borderBottomRight: Color = border,
    val glowColor: Color = Color.Transparent,
    val glowAlpha: Float = 0f,
    val topSheenAlpha: Float = 0f,
    val mainText: Color,
    val subText: Color,
    val isSelected: Boolean,
    val showLockBar: Boolean,
    val isLiquidGlass: Boolean = false
)

internal const val EINK_KEY_HOLD_DURATION_MS = 260L
internal const val EINK_PRESSED_OUTER_EXPANSION_DP = 2.0f

@Composable
internal fun rememberEinkHeldPressedState(
    interactionSource: InteractionSource,
    isEinkTheme: Boolean,
    holdDurationMs: Long = EINK_KEY_HOLD_DURATION_MS
): Boolean {
    val rawPressed by interactionSource.collectIsPressedAsState()
    if (!isEinkTheme) return rawPressed
    var held by remember(interactionSource) { mutableStateOf(false) }
    LaunchedEffect(rawPressed, holdDurationMs) {
        if (rawPressed) {
            held = true
        } else if (held) {
            delay(holdDurationMs)
            held = false
        }
    }
    return rawPressed || held
}

internal fun isEinkKeyFeedbackAllowed(isEinkTheme: Boolean, isUiStarted: Boolean, occluded: Boolean): Boolean =
    isEinkTheme && isUiStarted && !occluded

internal fun resolveCellPressedState(
    cellId: Int,
    pressedCellIds: Collection<Int>,
    gamepadPressedCellIds: Collection<Int>,
    einkHoldTokens: Map<Int, Int>,
    einkFeedbackAllowed: Boolean
): Boolean = cellId in pressedCellIds ||
    cellId in gamepadPressedCellIds ||
    (einkFeedbackAllowed && einkHoldTokens.containsKey(cellId))

internal fun beginEinkHoldToken(holdTokens: MutableMap<Int, Int>, cellId: Int, nextToken: Int): Int {
    holdTokens[cellId] = nextToken
    return nextToken
}

internal fun finishEinkHoldToken(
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

internal fun resolveBinaryEinkFlickDirection(
    lockedDirection: FlickDirection?,
    visualProgress: Float = 0f
): FlickDirection? = when {
    lockedDirection != null -> lockedDirection
    visualProgress >= 0.99f -> FlickDirection.UP
    visualProgress <= -0.99f -> FlickDirection.DOWN
    else -> null
}

internal data class KeycapFlickVisualState(
    val flickProgress: Float,
    val isBinaryEink: Boolean
)

internal fun resolveKeycapFlickVisualState(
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

internal data class SplitDownHintSegment(
    val text: String,
    val color: Color,
    val isBold: Boolean
)

internal fun resolveToggleLangSplitDownHintSegments(
    downHint: String,
    isTraditionalChinese: Boolean,
    visualTheme: DeckVisualTheme,
    isPressed: Boolean,
    colors: ResolvedKeycapColors
): List<SplitDownHintSegment>? {
    val slashIdx = downHint.indexOf('/')
    if (slashIdx <= 0 || slashIdx >= downHint.lastIndex) return null
    val left = downHint.substring(0, slashIdx)
    val right = downHint.substring(slashIdx + 1)
    val activeOnDarkOrSelected = isPressed || colors.isSelected
    val activeColor = when {
        activeOnDarkOrSelected -> colors.mainText
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyan
        visualTheme == DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberCyan
        visualTheme == DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
        else -> colors.mainText
    }
    val inactiveColor = if (visualTheme.isEink) {
        if (activeOnDarkOrSelected) Color(0xFF9E9E9E) else EinkMonochromeColors.DisabledBorder
    } else {
        colors.mainText.copy(alpha = 0.45f)
    }
    val leftActive = !isTraditionalChinese
    return listOf(
        SplitDownHintSegment(
            text = left,
            color = if (leftActive) activeColor else inactiveColor,
            isBold = leftActive
        ),
        SplitDownHintSegment(
            text = "/",
            color = inactiveColor,
            isBold = false
        ),
        SplitDownHintSegment(
            text = right,
            color = if (!leftActive) activeColor else inactiveColor,
            isBold = !leftActive
        )
    )
}

/**
 * Dual-theme `rootshell`-inspired keycap color & material resolver:
 * - Static utility / modifier / aux / arrow keys NEVER appear solid/latched when idle in either theme.
 * - [DeckVisualTheme.CLASSIC_CHARCOAL]: Restrained neutral dark charcoal keycaps (`KeyBase` / `KeyFunction`)
 *   inverting to crisp light plates (`#F2F4F7`) when active/locked.
 * - [DeckVisualTheme.NEON_LIQUID_GLASS]: Translucent smoked plum/cyan Liquid Glass capsules with
 *   diagonal Fresnel specular rims (`NeonPink` for character keys, `NeonCyan` for utility/navigation keys),
 *   soft bloom on press, and luminous solid-glass Cyan/Pink plates (`> 7:1` ink contrast) ONLY when active/locked.
 */
internal fun resolveKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    modifiers: ModifierIndicatorState,
    visualTheme: DeckVisualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
): ResolvedKeycapColors {
    val isLatchedOrActive = when (spec.action) {
        "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1" -> modifiers.fnActive
        "MOD_SHIFT" -> modifiers.shiftActive || modifiers.shiftLocked
        "MOD_CTRL" -> modifiers.ctrlActive || modifiers.ctrlLocked
        "MOD_ALT" -> modifiers.altActive || modifiers.altLocked
        "MOD_SUPER" -> modifiers.superActive || modifiers.superLocked
        "TOGGLE_LANG" -> modifiers.isChineseMode
        else -> false
    }
    val isLocked = when (spec.action) {
        "MOD_SHIFT" -> modifiers.shiftLocked
        "MOD_CTRL" -> modifiers.ctrlLocked
        "MOD_ALT" -> modifiers.altLocked
        "MOD_SUPER" -> modifiers.superLocked
        else -> false
    }

    val isUtilityStyle = when (spec.style) {
        "modifier", "function", "space", "layer", "arrow", "t9_punct", "punctuation",
        "accent_amber", "accent_red", "accent_cyan" -> true
        else -> false
    }
    val isEnterStyle = spec.style == "enter" || spec.style == "accent_green"

    if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        val k = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
        if (isLatchedOrActive) {
            val isLangKey = spec.action == "TOGGLE_LANG"
            val plate = if (isLangKey) {
                if (isPressed) NeonGlassColors.ActivePinkPressed else NeonGlassColors.ActivePinkPlate
            } else {
                if (isPressed) NeonGlassColors.ActiveCyanPressed else NeonGlassColors.ActiveCyanPlate
            }
            val ink = if (isLangKey) NeonGlassColors.ActivePinkInk else NeonGlassColors.ActiveCyanInk
            val glow = if (isLangKey) NeonGlassColors.NeonPink else NeonGlassColors.NeonCyan
            val topRim = if (isLangKey) Color(0xFFFFEBFA) else Color(0xFFE8FDFF)
            return ResolvedKeycapColors(
                fill = plate.copy(alpha = 0.92f),
                border = topRim,
                borderBottomRight = glow,
                glowColor = glow,
                glowAlpha = ((if (isPressed) 0.78f else 0.50f) * (0.45f + 0.55f * k)).coerceIn(0f, 0.96f),
                topSheenAlpha = if (isPressed) 0.36f else 0.30f,
                mainText = ink,
                subText = ink.copy(alpha = 0.74f),
                isSelected = true,
                showLockBar = isLocked,
                isLiquidGlass = true
            )
        }

        return when {
            isEnterStyle -> ResolvedKeycapColors(
                fill = if (isPressed) {
                    NeonGlassColors.GlassEnterPressed.copy(alpha = 0.86f)
                } else {
                    NeonGlassColors.GlassEnterBase.copy(alpha = 0.56f + 0.08f * k)
                },
                border = if (isPressed) {
                    Color(0xFFF5FFFF).copy(alpha = 0.99f)
                } else {
                    Color(0xFF7AF5FF).copy(alpha = (0.64f + 0.32f * k).coerceIn(0f, 0.96f))
                },
                borderBottomRight = if (isPressed) {
                    NeonGlassColors.NeonPink.copy(alpha = 0.98f)
                } else {
                    NeonGlassColors.NeonPink.copy(alpha = (0.58f + 0.34f * k).coerceIn(0f, 0.94f))
                },
                glowColor = NeonGlassColors.NeonCyan,
                glowAlpha = if (isPressed) {
                    (0.64f + 0.30f * k).coerceAtMost(0.94f)
                } else {
                    0.15f + 0.22f * k
                },
                topSheenAlpha = if (isPressed) 0.32f else (0.12f + 0.06f * k),
                mainText = Color.White,
                subText = NeonGlassColors.InkUtility,
                isSelected = false,
                showLockBar = false,
                isLiquidGlass = true
            )
            isUtilityStyle -> ResolvedKeycapColors(
                fill = if (isPressed) {
                    NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.86f)
                } else {
                    NeonGlassColors.GlassUtilityBase.copy(alpha = 0.48f + 0.08f * k)
                },
                border = if (isPressed) {
                    Color(0xFFF0FEFF).copy(alpha = 0.99f)
                } else {
                    Color(0xFF66F2FF).copy(alpha = (0.56f + 0.34f * k).coerceIn(0f, 0.94f))
                },
                borderBottomRight = if (isPressed) {
                    NeonGlassColors.NeonCyan.copy(alpha = 0.98f)
                } else {
                    NeonGlassColors.NeonCyan.copy(alpha = (0.50f + 0.36f * k).coerceIn(0f, 0.90f))
                },
                glowColor = NeonGlassColors.NeonCyan,
                glowAlpha = if (isPressed) {
                    (0.62f + 0.30f * k).coerceAtMost(0.92f)
                } else {
                    0.11f + 0.19f * k
                },
                topSheenAlpha = if (isPressed) 0.30f else (0.08f + 0.05f * k),
                mainText = if (isPressed) Color.White else NeonGlassColors.InkUtility,
                subText = if (isPressed) Color.White.copy(alpha = 0.86f) else NeonGlassColors.InkUtilitySub,
                isSelected = false,
                showLockBar = false,
                isLiquidGlass = true
            )
            else -> ResolvedKeycapColors(
                fill = if (isPressed) {
                    NeonGlassColors.GlassCharPressed.copy(alpha = 0.86f)
                } else {
                    NeonGlassColors.GlassCharBase.copy(alpha = 0.52f + 0.08f * k)
                },
                border = if (isPressed) {
                    Color(0xFFFFF0FC).copy(alpha = 0.99f)
                } else {
                    Color(0xFFFF72D4).copy(alpha = (0.60f + 0.34f * k).coerceIn(0f, 0.95f))
                },
                borderBottomRight = if (isPressed) {
                    NeonGlassColors.NeonPink.copy(alpha = 0.98f)
                } else {
                    NeonGlassColors.NeonPink.copy(alpha = (0.54f + 0.36f * k).coerceIn(0f, 0.92f))
                },
                glowColor = NeonGlassColors.NeonPink,
                glowAlpha = if (isPressed) {
                    (0.64f + 0.30f * k).coerceAtMost(0.94f)
                } else {
                    0.13f + 0.21f * k
                },
                topSheenAlpha = if (isPressed) 0.32f else (0.10f + 0.06f * k),
                mainText = if (isPressed) Color.White else NeonGlassColors.InkChar,
                subText = if (isPressed) Color.White.copy(alpha = 0.88f) else NeonGlassColors.InkCharSub,
                isSelected = false,
                showLockBar = false,
                isLiquidGlass = true
            )
        }
    }

    if (visualTheme == DeckVisualTheme.PAPER_PARCHMENT) {
        return resolveParchmentKeycapColors(
            spec = spec,
            isPressed = isPressed,
            isLatchedOrActive = isLatchedOrActive,
            isLocked = isLocked
        )
    }

    if (visualTheme == DeckVisualTheme.EINK_MONOCHROME) {
        return resolveEinkMonochromeKeycapColors(
            spec = spec,
            isPressed = isPressed,
            isLatchedOrActive = isLatchedOrActive,
            isLocked = isLocked
        )
    }

    if (isLatchedOrActive) {
        val fill = if (isPressed) CyberColors.KeySelectedPressed else CyberColors.KeySelected
        return ResolvedKeycapColors(
            fill = fill,
            border = if (isPressed) Color(0xFF9BE7F5) else fill,
            borderBottomRight = if (isPressed) CyberColors.CyberCyan else fill,
            glowColor = if (isPressed) CyberColors.CyberCyan else Color.Transparent,
            glowAlpha = if (isPressed) 0.52f else 0f,
            topSheenAlpha = if (isPressed) 0.22f else 0f,
            mainText = CyberColors.KeySelectedInk,
            subText = CyberColors.KeySelectedInk.copy(alpha = 0.72f),
            isSelected = true,
            showLockBar = isLocked,
            isLiquidGlass = false
        )
    }

    val fill = when {
        isPressed -> CyberColors.KeyPressed
        isEnterStyle -> CyberColors.KeyEnter
        isUtilityStyle -> CyberColors.KeyFunction
        else -> CyberColors.KeyBase
    }
    val border = when {
        isPressed -> Color(0xFFB8F3FF)
        isEnterStyle -> Color(0xFF3D4E66)
        isUtilityStyle -> CyberColors.KeyBorder
        else -> Color(0xFF474A55)
    }
    val mainText = when {
        isPressed -> Color.White
        isUtilityStyle -> CyberColors.TextUtility
        else -> CyberColors.TextPrimary
    }
    val subText = when {
        isPressed -> Color.White.copy(alpha = 0.85f)
        spec.style == "modifier" -> CyberColors.TextSecondary
        else -> CyberColors.TextMuted
    }
    return ResolvedKeycapColors(
        fill = fill,
        border = border,
        borderBottomRight = if (isPressed) CyberColors.CyberCyan else border,
        glowColor = if (isPressed) CyberColors.CyberCyan else Color.Transparent,
        glowAlpha = if (isPressed) 0.56f else 0f,
        topSheenAlpha = if (isPressed) 0.24f else 0f,
        mainText = mainText,
        subText = subText,
        isSelected = false,
        showLockBar = false,
        isLiquidGlass = false
    )
}

private fun resolveParchmentKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    isLatchedOrActive: Boolean,
    isLocked: Boolean
): ResolvedKeycapColors {
    if (isLatchedOrActive) {
        return resolveParchmentActiveKeycapColors(
            isLangKey = spec.action == "TOGGLE_LANG",
            isPressed = isPressed,
            isLocked = isLocked
        )
    }
    return resolveParchmentIdleKeycapColors(spec = spec, isPressed = isPressed)
}

private fun resolveParchmentActiveKeycapColors(
    isLangKey: Boolean,
    isPressed: Boolean,
    isLocked: Boolean
): ResolvedKeycapColors {
    val fill = when {
        isLangKey && isPressed -> ParchmentColors.ImeAccentPressed
        isLangKey -> ParchmentColors.ImeAccent
        isPressed -> ParchmentColors.ActiveAccentPressed
        else -> ParchmentColors.ActiveAccent
    }
    val border = if (isLangKey) ParchmentColors.ImeAccentPressed else ParchmentColors.ActiveAccentPressed
    return ResolvedKeycapColors(
        fill = fill,
        border = border,
        borderBottomRight = border,
        glowColor = Color.Transparent,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = ParchmentColors.ActiveText,
        subText = ParchmentColors.ActiveText.copy(alpha = 0.85f),
        isSelected = true,
        showLockBar = isLocked,
        isLiquidGlass = false
    )
}

private fun resolveParchmentIdleKeycapColors(spec: KeySpec, isPressed: Boolean): ResolvedKeycapColors {
    val isUtilityStyle = spec.style in PARCHMENT_UTILITY_STYLES
    val isEnterStyle = spec.style == "enter" || spec.style == "accent_green"
    val fill = when {
        isPressed -> ParchmentColors.KeyPressed
        isEnterStyle -> ParchmentColors.KeyEnter
        isUtilityStyle -> ParchmentColors.KeyFn
        else -> ParchmentColors.KeyBase
    }
    val border = when {
        isPressed -> ParchmentColors.ActiveAccent
        isEnterStyle -> ParchmentColors.EnterBorder
        else -> ParchmentColors.Border
    }
    return ResolvedKeycapColors(
        fill = fill,
        border = border,
        borderBottomRight = border,
        glowColor = Color.Transparent,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = ParchmentColors.TextPrimary,
        subText = if (isPressed) ParchmentColors.TextPrimary.copy(alpha = 0.82f) else ParchmentColors.TextSecondary,
        isSelected = false,
        showLockBar = false,
        isLiquidGlass = false
    )
}

private val PARCHMENT_UTILITY_STYLES = setOf(
    "modifier", "function", "space", "layer", "arrow", "t9_punct", "punctuation",
    "accent_amber", "accent_red", "accent_cyan"
)

private fun resolveEinkMonochromeKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    isLatchedOrActive: Boolean,
    isLocked: Boolean
): ResolvedKeycapColors = if (isLatchedOrActive) {
    resolveEinkActiveKeycapColors(isPressed = isPressed, isLocked = isLocked)
} else {
    resolveEinkIdleKeycapColors(spec = spec, isPressed = isPressed)
}

private fun resolveEinkActiveKeycapColors(isPressed: Boolean, isLocked: Boolean): ResolvedKeycapColors =
    ResolvedKeycapColors(
        fill = if (isPressed) EinkMonochromeColors.ActivePressed else EinkMonochromeColors.PureBlack,
        border = if (isPressed) EinkMonochromeColors.PressedBorder else EinkMonochromeColors.PureBlack,
        borderBottomRight = if (isPressed) EinkMonochromeColors.PressedBorder else EinkMonochromeColors.PureBlack,
        glowColor = Color.Transparent,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = if (isPressed) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PureWhite,
        subText = if (isPressed) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PressedSubInk,
        isSelected = true,
        showLockBar = isLocked,
        isLiquidGlass = false
    )

private fun resolveEinkIdleKeycapColors(spec: KeySpec, isPressed: Boolean): ResolvedKeycapColors {
    val isUtilityStyle = spec.style in PARCHMENT_UTILITY_STYLES
    val isEnterStyle = spec.style == "enter" || spec.style == "accent_green"
    val fill = when {
        isPressed -> EinkMonochromeColors.KeyPressed
        isEnterStyle -> EinkMonochromeColors.KeyEnter
        isUtilityStyle -> EinkMonochromeColors.KeyFn
        else -> EinkMonochromeColors.PureWhite
    }
    val border = if (isPressed) EinkMonochromeColors.PressedBorder else EinkMonochromeColors.PureBlack
    val mainText = if (isPressed) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack
    val subText = when {
        isPressed -> EinkMonochromeColors.PressedSubInk
        isEnterStyle -> EinkMonochromeColors.PureBlack
        else -> EinkMonochromeColors.SubInk
    }
    return ResolvedKeycapColors(
        fill = fill,
        border = border,
        borderBottomRight = border,
        glowColor = Color.Transparent,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = mainText,
        subText = subText,
        isSelected = false,
        showLockBar = false,
        isLiquidGlass = false
    )
}

internal data class HitCell(
    val id: Int,
    val row: Int,
    val colStart: Int,
    val span: Int,
    val rowSpan: Int = 1,
    val rect: Rect,
    val spec: KeySpec
)

private class ActivePointerSession(
    val pointerId: PointerId,
    val cell: HitCell,
    val downPos: Offset
) {
    var isDeferred: Boolean = false
    var lockedFlick: FlickDirection? = null
    var flickPreviewActive: Boolean = false
    var flickEverLocked: Boolean = false
    var repeatStarted: Boolean = false
    var rolloverCommitted: Boolean = false
    var scrubbing: Boolean = false
    var scrubAnchorX: Float = downPos.x
    var repeatJob: Job? = null
}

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

internal val LocalKeyPulseMotionOverride = compositionLocalOf<Boolean?> { null }
internal val LocalKeyPulseCountObserver = compositionLocalOf<((Int) -> Unit)?> { null }

/**
 * Zero-latency multi-touch ortholinear matrix rendered on a single hardware-accelerated Canvas.
 * - Tracks every PointerId independently for true two-thumb rollover across both 6x5 matrices and 2x3/2x6 upper clusters.
 * - Triggers `onKeyDown` + haptic + visual highlight on frame 0 of ACTION_DOWN / POINTER_DOWN
 *   (while deferring flick-bearing PTY/command actions to tap release or rollover flush).
 */
@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
@Composable
fun MultiTouchDeckGrid(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    hapticEnabled: Boolean,
    swipeUpEnabled: Boolean,
    onKeyDown: (KeySpec) -> Unit,
    onKeyUp: (KeySpec, Boolean) -> Unit,
    onKeyRepeat: (KeySpec) -> Unit,
    onKeySwipeUpAdjust: (KeySpec) -> Unit,
    typeface: android.graphics.Typeface? = android.graphics.Typeface.MONOSPACE,
    hapticStrength: Int = 2,
    soundEnabled: Boolean = true,
    soundVolume: Float = 0.55f,
    feedbackController: KeyFeedbackController? = null,
    onStrikeContact: (() -> Unit)? = null,
    onKeyStrikeAnchor: ((KeyStrikeAnchorReport) -> Unit)? = null,
    spacebarScrubEnabled: Boolean = false,
    onCancelDeferredKey: (KeySpec) -> Boolean = { true },
    onHorizontalStep: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    keySessionListener: MultiTouchKeySessionListener? = null,
    invertFlickDirection: Boolean = false,
    chineseQwertySwipeDownEnglish: Boolean = false,
    onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit = { _, _ -> },
    onKeyFlick: (KeySpec, FlickDirection) -> Unit = { spec, dir ->
        if (dir == FlickDirection.UP) onKeySwipeUpAdjust(spec)
    },
    rowHeightWeights: List<Float> = emptyList(),
    hiddenLeftColumnRowCount: Int = 0,
    occludedActions: Set<String> = emptySet(),
    occluded: Boolean = false
) {
    val strings = LocalAppStrings.current
    val view = LocalView.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val visualTheme = LocalDeckVisualTheme.current
    val neonGlassIntensity = LocalNeonGlassIntensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isUiStarted = isAuroraMotionLifecycleStarted(lifecycleState)
    val motionSuppressed = LocalKeyMotionSuppressed.current
    val isEinkTheme = visualTheme.isEink
    val pulseMotionAllowed = isUiStarted && isKeyPulseMotionAllowed(
        context = context,
        motionSuppressed = motionSuppressed || isEinkTheme,
        forceOverride = LocalKeyPulseMotionOverride.current
    )
    val einkFeedbackAllowed = isEinkKeyFeedbackAllowed(
        isEinkTheme = isEinkTheme,
        isUiStarted = isUiStarted,
        occluded = occluded
    )

    val localSoundStyle = LocalKeySoundStyle.current
    val localBandConfig = LocalBandInstrumentConfig.current

    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    var canvasPosInRoot by remember { mutableStateOf(Offset.Zero) }

    val currentHaptic by rememberUpdatedState(hapticEnabled)
    val currentHapticStrength by rememberUpdatedState(hapticStrength)
    val currentSound by rememberUpdatedState(soundEnabled)
    val currentSoundVolume by rememberUpdatedState(soundVolume)
    val currentLocalSoundStyle by rememberUpdatedState(localSoundStyle)
    val currentLocalBandConfig by rememberUpdatedState(localBandConfig)
    val currentFeedback by rememberUpdatedState(feedbackController)
    val currentStrikeContact by rememberUpdatedState(onStrikeContact)
    val currentKeyStrikeAnchor by rememberUpdatedState(onKeyStrikeAnchor)
    val currentCanvasPosInRoot by rememberUpdatedState(canvasPosInRoot)
    val currentSwipeUp by rememberUpdatedState(swipeUpEnabled)
    val currentInvertFlick by rememberUpdatedState(invertFlickDirection)
    val isChineseQwertyMode = modifiers.isChineseQwertyMode()
    val currentChineseQwertySwipeDownEnglish by rememberUpdatedState(
        isChineseQwertyMode && chineseQwertySwipeDownEnglish
    )
    val isChinesePreEditMode = modifiers.isChineseMode &&
        !modifiers.asciiBypassActive &&
        !modifiers.shiftActive &&
        !modifiers.ctrlActive &&
        !modifiers.altActive &&
        !modifiers.superActive
    val currentIsChinesePreEditMode by rememberUpdatedState(isChinesePreEditMode)
    val currentHasChinesePreEdit by rememberUpdatedState(modifiers.hasChinesePreEdit)
    val currentIsChineseQwertyMode by rememberUpdatedState(isChineseQwertyMode)
    val currentSpacebarScrubEnabled by rememberUpdatedState(spacebarScrubEnabled)
    val currentOnDown by rememberUpdatedState(onKeyDown)
    val currentOnUp by rememberUpdatedState(onKeyUp)
    val currentOnRepeat by rememberUpdatedState(onKeyRepeat)
    val currentOnFlickPreviewChanged by rememberUpdatedState(onKeyFlickPreviewChanged)
    val currentOnFlick by rememberUpdatedState(onKeyFlick)
    val currentOnCancelDeferredKey by rememberUpdatedState(onCancelDeferredKey)
    val currentOnHorizontalStep by rememberUpdatedState(onHorizontalStep)
    val currentKeySessionListener by rememberUpdatedState(keySessionListener)
    val currentPulseMotionAllowed by rememberUpdatedState(pulseMotionAllowed)

    val pressedCellIds = remember { mutableStateListOf<Int>() }
    val gamepadPressedCellIds = remember { mutableStateListOf<Int>() }
    val scrubbingCellIds = remember { mutableStateListOf<Int>() }
    val strikePulses = remember { mutableStateMapOf<Int, KeyStrikePulse>() }
    val flickProgresses = remember { mutableStateMapOf<Int, Float>() }
    val flickReleaseSprings = remember { mutableStateMapOf<Int, FlickSpringBack>() }
    val einkHoldTokens = remember { mutableStateMapOf<Int, Int>() }
    val einkLockedFlicks = remember { mutableStateMapOf<Int, FlickDirection>() }
    var nextEinkHoldToken by remember { mutableIntStateOf(0) }
    val currentEinkFeedbackAllowed by rememberUpdatedState(einkFeedbackAllowed)

    LaunchedEffect(einkFeedbackAllowed) {
        if (!einkFeedbackAllowed) {
            einkHoldTokens.clear()
            einkLockedFlicks.clear()
        }
    }

    KeyStrikePulseEffect(
        strikePulses = strikePulses,
        flickReleaseSprings = flickReleaseSprings,
        flickProgresses = flickProgresses,
        pulseMotionAllowed = pulseMotionAllowed
    )

    val isGlassTheme = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val gapPx = with(density) { resolveInterKeyGapDp(visualTheme) * this.density }
    val edgePadPx = with(density) { 4f * this.density }.coerceAtMost(gapPx)
    val maxSnapDistSq = with(density) {
        val r = 10.0f * this.density
        r * r
    }
    val deadzonePx = with(density) { FlickGesturePhysics.DEADZONE_DP * this.density }
    val swipeThresholdPx = with(density) { FlickGesturePhysics.COMMIT_THRESHOLD_DP * this.density }
    val currentDeadzonePx by rememberUpdatedState(deadzonePx)
    val currentSwipeThresholdPx by rememberUpdatedState(swipeThresholdPx)
    val scrubThresholdPx = with(density) { 18f * this.density }
    val isLargeT9Grid = rows.size in 3..4 && rows.all { it.size <= 5 }
    val drawMetrics = remember(density, isGlassTheme, isEinkTheme, isLargeT9Grid, spacebarScrubEnabled) {
        buildKeycapDrawMetrics(
            densityPx = density.density,
            isGlassTheme = isGlassTheme,
            isLargeT9Grid = isLargeT9Grid,
            spacebarScrubEnabled = spacebarScrubEnabled,
            isEinkTheme = isEinkTheme
        )
    }

    val rawHitCells = remember(rows, widthPx, heightPx, gapPx, edgePadPx, rowHeightWeights) {
        buildHitCells(rows, widthPx.toFloat(), heightPx.toFloat(), gapPx, edgePadPx, rowHeightWeights)
    }
    val hitCells = remember(rawHitCells, hiddenLeftColumnRowCount) {
        filterHiddenLeftColumnCells(rawHitCells, hiddenLeftColumnRowCount)
    }
    val gridToken = remember { Any() }
    val gamepadFeedback = LocalGamepadKeyFeedback.current
    val visibleActions = remember(hitCells, rows, occluded, occludedActions) {
        if (occluded) {
            emptySet()
        } else if (hitCells.isNotEmpty()) {
            hitCells.mapNotNullTo(LinkedHashSet(hitCells.size)) { cell ->
                cell.spec.action.takeIf { it.isNotEmpty() && it !in occludedActions }
            }
        } else {
            rows.flatten().mapNotNullTo(LinkedHashSet()) { spec ->
                spec.action.takeIf { it.isNotEmpty() && it !in occludedActions }
            }
        }
    }
    DisposableEffect(gamepadFeedback, gridToken, visibleActions) {
        gamepadFeedback?.registerGrid(gridToken, visibleActions)
        onDispose {
            gamepadFeedback?.unregisterGrid(gridToken)
        }
    }
    GamepadKeycapPulseEffect(
        gamepadFeedback = gamepadFeedback,
        hitCells = hitCells,
        occluded = occluded,
        occludedActions = occludedActions,
        gamepadPressedCellIds = gamepadPressedCellIds,
        strikePulses = strikePulses,
        pulseMotionAllowed = pulseMotionAllowed
    )
    val currentHitCells by rememberUpdatedState(hitCells)
    val currentMaxSnapDistSq by rememberUpdatedState(maxSnapDistSq)
    val currentRows by rememberUpdatedState(rows)
    val currentGapPx by rememberUpdatedState(gapPx)
    val currentEdgePadPx by rememberUpdatedState(edgePadPx)
    val currentRowHeightWeights by rememberUpdatedState(rowHeightWeights)
    val currentHiddenLeftColumnRowCount by rememberUpdatedState(hiddenLeftColumnRowCount)

    // Ensure no stuck pressed visuals or stale afterglow when layer swaps
    DisposableEffect(rows) {
        onDispose {
            pressedCellIds.clear()
            gamepadPressedCellIds.clear()
            scrubbingCellIds.clear()
            strikePulses.clear()
            flickProgresses.clear()
            flickReleaseSprings.clear()
            einkHoldTokens.clear()
            einkLockedFlicks.clear()
        }
    }

    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val subPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }
    val flickLabelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val spaceChevronPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                widthPx = sz.width
                heightPx = sz.height
            }
            .onGloballyPositioned { coords ->
                canvasPosInRoot = coords.positionInRoot()
            }
            .pointerInput(Unit) {
                val activeMap = HashMap<PointerId, ActivePointerSession>()

                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (change in event.changes) {
                                val pid = change.id
                                if (change.changedToDownIgnoreConsumed()) {
                                    val resolvedCells = if (currentHitCells.isNotEmpty()) {
                                        currentHitCells
                                    } else if (size.width > 10 && size.height > 10) {
                                        filterHiddenLeftColumnCells(
                                            buildHitCells(
                                                currentRows,
                                                size.width.toFloat(),
                                                size.height.toFloat(),
                                                currentGapPx,
                                                currentEdgePadPx,
                                                currentRowHeightWeights
                                            ),
                                            currentHiddenLeftColumnRowCount
                                        )
                                    } else {
                                        currentHitCells
                                    }
                                    val cell = findCellAt(resolvedCells, change.position, currentMaxSnapDistSq)
                                    if (cell != null) {
                                        change.consume()
                                        if (!pressedCellIds.contains(cell.id)) {
                                            pressedCellIds.add(cell.id)
                                        }
                                        einkHoldTokens.remove(cell.id)
                                        einkLockedFlicks.remove(cell.id)
                                        flickReleaseSprings.remove(cell.id)
                                        flickProgresses.remove(cell.id)
                                        recordKeyStrikePulse(
                                            pulses = strikePulses,
                                            cellId = cell.id,
                                            durationNs = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS,
                                            intensityBoost = 1.0f,
                                            motionAllowed = currentPulseMotionAllowed
                                        )
                                        // Any overlapping touch commits held SPACE / locked flick via rollover before new down.
                                        for (existing in activeMap.values) {
                                            if (existing.pointerId == pid) continue
                                            if (existing.cell.spec.action == "SPACE") {
                                                existing.rolloverCommitted = true
                                            }
                                            val existingLocked = existing.lockedFlick
                                            if (existingLocked != null && !existing.rolloverCommitted) {
                                                if (!existing.isDeferred) {
                                                    val listener = currentKeySessionListener
                                                    if (listener != null) {
                                                        listener.onKeyFlick(
                                                            existing.cell.spec,
                                                            existingLocked,
                                                            existing
                                                        )
                                                    } else {
                                                        currentOnFlick(existing.cell.spec, existingLocked)
                                                    }
                                                }
                                                existing.rolloverCommitted = true
                                            }
                                        }
                                        val clampedLocalX = change.position.x.coerceIn(cell.rect.left, cell.rect.right)
                                        val blendedLocalX = cell.rect.center.x * 0.65f + clampedLocalX * 0.35f
                                        val rootBase = currentCanvasPosInRoot
                                        currentKeyStrikeAnchor?.invoke(
                                            KeyStrikeAnchorReport(
                                                anchorRootX = rootBase.x + blendedLocalX,
                                                keyTopRootY = rootBase.y + cell.rect.top,
                                                keyBottomRootY = rootBase.y + cell.rect.bottom
                                            )
                                        )
                                        currentStrikeContact?.invoke()
                                        val fb = currentFeedback
                                        if (fb != null) {
                                            fb.onKeyPress(
                                                spec = cell.spec,
                                                hapticEnabled = currentHaptic,
                                                hapticStrength = currentHapticStrength,
                                                soundEnabled = currentSound,
                                                soundVolume = currentSoundVolume,
                                                soundStyle = currentLocalSoundStyle,
                                                bandConfig = currentLocalBandConfig
                                            )
                                        } else if (currentHaptic) {
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        }
                                        val session = ActivePointerSession(
                                            pointerId = pid,
                                            cell = cell,
                                            downPos = change.position
                                        ).apply {
                                            isDeferred = cell.spec.defersPrimaryToTapRelease(
                                                swipeUpEnabled = currentSwipeUp,
                                                spacebarScrubEnabled = currentSpacebarScrubEnabled,
                                                isChinesePreEditMode = currentIsChinesePreEditMode
                                            )
                                        }
                                        val downListener = currentKeySessionListener
                                        if (downListener != null) {
                                            downListener.onKeyDown(cell.spec, session)
                                        } else {
                                            currentOnDown(cell.spec)
                                        }

                                        if (cell.spec.repeatable) {
                                            session.repeatJob = scope.launch {
                                                delay(310L)
                                                while (isActive &&
                                                    session.lockedFlick == null &&
                                                    !session.flickEverLocked &&
                                                    !session.scrubbing
                                                ) {
                                                    if (!session.flickPreviewActive) {
                                                        session.repeatStarted = true
                                                        val repBase = currentCanvasPosInRoot
                                                        currentKeyStrikeAnchor?.invoke(
                                                            KeyStrikeAnchorReport(
                                                                anchorRootX = repBase.x + cell.rect.center.x,
                                                                keyTopRootY = repBase.y + cell.rect.top,
                                                                keyBottomRootY = repBase.y + cell.rect.bottom
                                                            )
                                                        )
                                                        val repeatFb = currentFeedback
                                                        repeatFb?.onKeyRepeat(
                                                            spec = cell.spec,
                                                            hapticEnabled = currentHaptic,
                                                            hapticStrength = currentHapticStrength,
                                                            soundEnabled = currentSound,
                                                            soundVolume = currentSoundVolume,
                                                            soundStyle = currentLocalSoundStyle,
                                                            bandConfig = currentLocalBandConfig
                                                        )
                                                        val repeatListener = currentKeySessionListener
                                                        if (repeatListener != null) {
                                                            repeatListener.onKeyRepeat(cell.spec, session)
                                                        } else {
                                                            currentOnRepeat(cell.spec)
                                                        }
                                                    }
                                                    delay(46L)
                                                }
                                            }
                                        }
                                        activeMap[pid] = session
                                    }
                                } else if (change.pressed) {
                                    val session = activeMap[pid]
                                    if (session != null) {
                                        change.consume()
                                        if (session.cell.spec.action == "SPACE" &&
                                            currentSpacebarScrubEnabled &&
                                            !session.rolloverCommitted &&
                                            !session.repeatStarted &&
                                            !session.flickPreviewActive &&
                                            session.lockedFlick == null &&
                                            !session.flickEverLocked
                                        ) {
                                            if (!session.scrubbing) {
                                                val dx = change.position.x - session.downPos.x
                                                val dy = change.position.y - session.downPos.y
                                                if (kotlin.math.abs(dx) >= scrubThresholdPx &&
                                                    kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.3f
                                                ) {
                                                    session.repeatJob?.cancel()
                                                    val cancelledDeferred = currentKeySessionListener
                                                        ?.cancelPendingDeferredKey(session.cell.spec, session)
                                                        ?: currentOnCancelDeferredKey(session.cell.spec)
                                                    if (cancelledDeferred) {
                                                        session.scrubbing = true
                                                        session.scrubAnchorX = session.downPos.x
                                                        if (!scrubbingCellIds.contains(session.cell.id)) {
                                                            scrubbingCellIds.add(session.cell.id)
                                                        }
                                                    } else {
                                                        session.rolloverCommitted = true
                                                    }
                                                }
                                            }
                                            if (session.scrubbing) {
                                                var deltaX = change.position.x - session.scrubAnchorX
                                                while (deltaX >= scrubThresholdPx) {
                                                    session.scrubAnchorX += scrubThresholdPx
                                                    deltaX -= scrubThresholdPx
                                                    val fb = currentFeedback
                                                    if (fb != null) {
                                                        fb.onTrackpadTick(
                                                            hapticEnabled = currentHaptic,
                                                            hapticStrength = currentHapticStrength
                                                        )
                                                    } else if (currentHaptic) {
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    }
                                                    currentOnHorizontalStep(true)
                                                }
                                                while (deltaX <= -scrubThresholdPx) {
                                                    session.scrubAnchorX -= scrubThresholdPx
                                                    deltaX += scrubThresholdPx
                                                    val fb = currentFeedback
                                                    if (fb != null) {
                                                        fb.onTrackpadTick(
                                                            hapticEnabled = currentHaptic,
                                                            hapticStrength = currentHapticStrength
                                                        )
                                                    } else if (currentHaptic) {
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    }
                                                    currentOnHorizontalStep(false)
                                                }
                                            }
                                        }
                                        val spec = session.cell.spec
                                        val effectiveDownAction = spec.effectiveSwipeDownAction(
                                            isChineseQwertyMode = currentIsChineseQwertyMode,
                                            chineseSwipeDownEnglishEnabled = currentChineseQwertySwipeDownEnglish,
                                            hasChinesePreEdit = currentHasChinesePreEdit
                                        )
                                        val canFlick = spec.swipeUpAction.isNotEmpty() || effectiveDownAction.isNotEmpty()
                                        if (currentSwipeUp &&
                                            !session.scrubbing &&
                                            !session.repeatStarted &&
                                            !session.rolloverCommitted &&
                                            canFlick
                                        ) {
                                            val keyHeightPx = session.cell.rect.height
                                            val eval = FlickGesturePhysics.evaluateMove(
                                                dxPx = change.position.x - session.downPos.x,
                                                dyPx = change.position.y - session.downPos.y,
                                                deadzonePx = FlickGesturePhysics.resolveEffectiveDeadzonePx(
                                                    baseDeadzonePx = currentDeadzonePx,
                                                    keyHeightPx = keyHeightPx
                                                ),
                                                thresholdPx = FlickGesturePhysics.resolveEffectiveThresholdPx(
                                                    baseThresholdPx = currentSwipeThresholdPx,
                                                    keyHeightPx = keyHeightPx
                                                ),
                                                hasUpAction = spec.swipeUpAction.isNotEmpty(),
                                                hasDownAction = effectiveDownAction.isNotEmpty(),
                                                invertDirection = currentInvertFlick,
                                                currentLocked = session.lockedFlick,
                                                flickEverLocked = session.flickEverLocked
                                            )
                                            session.flickPreviewActive = eval.previewDirection != null
                                            session.lockedFlick = eval.lockedDirection
                                            session.flickEverLocked = eval.flickEverLocked
                                            if (currentPulseMotionAllowed) {
                                                if (kotlin.math.abs(eval.visualProgress) > 0.001f) {
                                                    flickProgresses[session.cell.id] = eval.visualProgress
                                                } else {
                                                    flickProgresses.remove(session.cell.id)
                                                }
                                                einkLockedFlicks.remove(session.cell.id)
                                            } else {
                                                if (flickProgresses.isNotEmpty()) {
                                                    flickProgresses.clear()
                                                }
                                                val binaryDir = if (currentEinkFeedbackAllowed) {
                                                    resolveBinaryEinkFlickDirection(
                                                        eval.lockedDirection,
                                                        eval.visualProgress
                                                    )
                                                } else {
                                                    null
                                                }
                                                if (binaryDir != null) {
                                                    einkLockedFlicks[session.cell.id] = binaryDir
                                                } else {
                                                    einkLockedFlicks.remove(session.cell.id)
                                                }
                                            }
                                            if (eval.didNewlyLock) {
                                                session.repeatJob?.cancel()
                                                recordKeyStrikePulse(
                                                    pulses = strikePulses,
                                                    cellId = session.cell.id,
                                                    durationNs = KeyStrikePulsePhysics.SWIPE_UP_PULSE_DURATION_NS,
                                                    intensityBoost = 1.25f,
                                                    motionAllowed = currentPulseMotionAllowed
                                                )
                                                val fb = currentFeedback
                                                if (fb != null) {
                                                    fb.onFlickOrSelect(
                                                        hapticEnabled = currentHaptic,
                                                        hapticStrength = currentHapticStrength,
                                                        soundEnabled = currentSound,
                                                        soundVolume = currentSoundVolume,
                                                        soundStyle = currentLocalSoundStyle,
                                                        spec = session.cell.spec,
                                                        effectiveAction = when (eval.lockedDirection) {
                                                            FlickDirection.DOWN -> effectiveDownAction
                                                            FlickDirection.UP -> spec.swipeUpAction
                                                            null -> spec.swipeUpAction
                                                        },
                                                        bandConfig = currentLocalBandConfig
                                                    )
                                                } else if (currentHaptic) {
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                }
                                                val listener = currentKeySessionListener
                                                if (listener != null) {
                                                    listener.onKeyFlickPreviewChanged(
                                                        spec,
                                                        eval.lockedDirection,
                                                        session
                                                    )
                                                } else {
                                                    currentOnFlickPreviewChanged(spec, eval.lockedDirection)
                                                }
                                            } else if (eval.didUnlockFlick) {
                                                val listener = currentKeySessionListener
                                                if (listener != null) {
                                                    listener.onKeyFlickPreviewChanged(spec, null, session)
                                                } else {
                                                    currentOnFlickPreviewChanged(spec, null)
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    // Finger lifted or cancelled
                                    val session = activeMap.remove(pid)
                                    if (session != null) {
                                        val wasCancelled = change.isConsumed || session.scrubbing
                                        change.consume()
                                        session.repeatJob?.cancel()
                                        val cellId = session.cell.id
                                        val lockedFlick = session.lockedFlick
                                        if (activeMap.values.none { it.cell.id == cellId }) {
                                            pressedCellIds.remove(cellId)
                                            startFlickSpringBackIfNeeded(
                                                cellId = cellId,
                                                flickProgresses = flickProgresses,
                                                flickReleaseSprings = flickReleaseSprings,
                                                motionAllowed = currentPulseMotionAllowed
                                            )
                                            if (!wasCancelled) {
                                                recordKeyStrikePulse(
                                                    pulses = strikePulses,
                                                    cellId = cellId,
                                                    durationNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS,
                                                    intensityBoost = 0.92f,
                                                    motionAllowed = currentPulseMotionAllowed
                                                )
                                                if (currentEinkFeedbackAllowed) {
                                                    if (lockedFlick != null) {
                                                        einkLockedFlicks[cellId] = lockedFlick
                                                    } else {
                                                        einkLockedFlicks.remove(cellId)
                                                    }
                                                    val holdToken = beginEinkHoldToken(
                                                        holdTokens = einkHoldTokens,
                                                        cellId = cellId,
                                                        nextToken = ++nextEinkHoldToken
                                                    )
                                                    scope.launch {
                                                        delay(EINK_KEY_HOLD_DURATION_MS)
                                                        finishEinkHoldToken(
                                                            holdTokens = einkHoldTokens,
                                                            cellId = cellId,
                                                            expectedToken = holdToken,
                                                            lockedFlicks = einkLockedFlicks
                                                        )
                                                    }
                                                } else {
                                                    einkLockedFlicks.remove(cellId)
                                                }
                                            } else {
                                                einkHoldTokens.remove(cellId)
                                                einkLockedFlicks.remove(cellId)
                                            }
                                        }
                                        if (activeMap.values.none { it.cell.id == cellId && it.scrubbing }) {
                                            scrubbingCellIds.remove(cellId)
                                        }
                                        if (!wasCancelled && lockedFlick != null && !session.rolloverCommitted) {
                                            val listener = currentKeySessionListener
                                            if (listener != null) {
                                                listener.onKeyFlick(session.cell.spec, lockedFlick, session)
                                                listener.onKeyUp(session.cell.spec, false, session)
                                            } else {
                                                currentOnFlick(session.cell.spec, lockedFlick)
                                                currentOnUp(session.cell.spec, false)
                                            }
                                        } else {
                                            val upListener = currentKeySessionListener
                                            if (upListener != null) {
                                                upListener.onKeyUp(session.cell.spec, wasCancelled, session)
                                            } else {
                                                currentOnUp(session.cell.spec, wasCancelled)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    val finallyListener = currentKeySessionListener
                    for (session in activeMap.values) {
                        session.repeatJob?.cancel()
                        if (finallyListener != null) {
                            finallyListener.onKeyUp(session.cell.spec, true, session)
                        } else {
                            currentOnUp(session.cell.spec, true)
                        }
                    }
                    activeMap.clear()
                    pressedCellIds.clear()
                    scrubbingCellIds.clear()
                    strikePulses.clear()
                    flickProgresses.clear()
                    flickReleaseSprings.clear()
                    einkHoldTokens.clear()
                    einkLockedFlicks.clear()
                }
            }
    ) {
        val resolvedTypeface = typeface ?: android.graphics.Typeface.MONOSPACE
        labelPaint.typeface = resolvedTypeface
        labelPaint.isFakeBoldText = true
        labelPaint.isSubpixelText = !isEinkTheme
        subPaint.typeface = resolvedTypeface
        subPaint.isFakeBoldText = isEinkTheme
        subPaint.isSubpixelText = !isEinkTheme
        flickLabelPaint.typeface = resolvedTypeface
        flickLabelPaint.isFakeBoldText = true
        flickLabelPaint.isSubpixelText = !isEinkTheme
        spaceChevronPaint.isSubpixelText = !isEinkTheme
        val paints = KeycapPaints(
            labelPaint = labelPaint,
            subPaint = subPaint,
            flickLabelPaint = flickLabelPaint,
            spaceChevronPaint = spaceChevronPaint,
            useFallbackPasteEmoji = resolvedTypeface === android.graphics.Typeface.MONOSPACE
        )

        val cells = hitCells
        for (cell in cells) {
            val isCellPressed = resolveCellPressedState(
                cellId = cell.id,
                pressedCellIds = pressedCellIds,
                gamepadPressedCellIds = gamepadPressedCellIds,
                einkHoldTokens = einkHoldTokens,
                einkFeedbackAllowed = einkFeedbackAllowed
            )
            val flickVisual = resolveKeycapFlickVisualState(
                pulseMotionAllowed = pulseMotionAllowed,
                animatedFlickProgress = flickProgresses[cell.id] ?: 0f,
                einkFeedbackAllowed = einkFeedbackAllowed,
                einkLockedFlick = einkLockedFlicks[cell.id]
            )
            drawKeycapCell(
                cell = cell,
                state = KeycapCellState(
                    isPressed = isCellPressed,
                    isScrubbing = scrubbingCellIds.contains(cell.id),
                    pulse = strikePulses[cell.id],
                    flickProgress = flickVisual.flickProgress,
                    isBinaryEinkFlick = flickVisual.isBinaryEink,
                    modifiers = modifiers,
                    visualTheme = visualTheme,
                    neonGlassIntensity = neonGlassIntensity,
                    allowPressMotion = pulseMotionAllowed,
                    strings = strings,
                    chineseQwertySwipeDownEnglish = chineseQwertySwipeDownEnglish
                ),
                metrics = drawMetrics,
                paints = paints
            )
        }
    }
}

internal data class FlickDragEvaluation(
    val previewDirection: FlickDirection?,
    val lockedDirection: FlickDirection?,
    val visualProgress: Float,
    val flickEverLocked: Boolean,
    val didNewlyLock: Boolean,
    val didUnlockFlick: Boolean
)

internal object FlickGesturePhysics {
    const val DEADZONE_DP = 6f
    const val COMMIT_THRESHOLD_DP = 22f
    const val CONE_RATIO = 1.15f
    const val KEY_HEIGHT_DEADZONE_RATIO = 0.14f
    const val KEY_HEIGHT_COMMIT_RATIO = 0.36f

    fun resolveEffectiveDeadzonePx(baseDeadzonePx: Float, keyHeightPx: Float): Float =
        maxOf(baseDeadzonePx, keyHeightPx * KEY_HEIGHT_DEADZONE_RATIO)

    fun resolveEffectiveThresholdPx(baseThresholdPx: Float, keyHeightPx: Float): Float =
        maxOf(baseThresholdPx, keyHeightPx * KEY_HEIGHT_COMMIT_RATIO)

    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    fun evaluateMove(
        dxPx: Float,
        dyPx: Float,
        deadzonePx: Float,
        thresholdPx: Float,
        hasUpAction: Boolean,
        hasDownAction: Boolean,
        invertDirection: Boolean,
        currentLocked: FlickDirection?,
        flickEverLocked: Boolean
    ): FlickDragEvaluation {
        val absDx = kotlin.math.abs(dxPx)
        val absDy = kotlin.math.abs(dyPx)
        val effectiveUpDy = if (invertDirection) dyPx else -dyPx
        val rawDir = when {
            effectiveUpDy > 0f && hasUpAction -> FlickDirection.UP
            effectiveUpDy < 0f && hasDownAction -> FlickDirection.DOWN
            else -> null
        }
        val insideDeadzone = absDy <= deadzonePx
        val insideCone = absDy > absDx * CONE_RATIO

        if (insideDeadzone) {
            return FlickDragEvaluation(
                previewDirection = null,
                lockedDirection = null,
                visualProgress = 0f,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = currentLocked != null
            )
        }

        if (currentLocked != null) {
            val crossedToOppositeSide =
                (currentLocked == FlickDirection.UP && effectiveUpDy < 0f) ||
                    (currentLocked == FlickDirection.DOWN && effectiveUpDy > 0f)
            if (!crossedToOppositeSide) {
                return FlickDragEvaluation(
                    previewDirection = currentLocked,
                    lockedDirection = currentLocked,
                    visualProgress = if (currentLocked == FlickDirection.UP) 1f else -1f,
                    flickEverLocked = true,
                    didNewlyLock = false,
                    didUnlockFlick = false
                )
            }
            if (rawDir != null && absDy >= thresholdPx && insideCone) {
                return FlickDragEvaluation(
                    previewDirection = rawDir,
                    lockedDirection = rawDir,
                    visualProgress = if (rawDir == FlickDirection.UP) 1f else -1f,
                    flickEverLocked = true,
                    didNewlyLock = true,
                    didUnlockFlick = false
                )
            }
            return FlickDragEvaluation(
                previewDirection = if (insideCone) rawDir else null,
                lockedDirection = null,
                visualProgress = if (rawDir != null && insideCone) {
                    val denom = (thresholdPx - deadzonePx).coerceAtLeast(1f)
                    val norm = ((absDy - deadzonePx) / denom).coerceIn(0f, 1f)
                    if (rawDir == FlickDirection.UP) norm else -norm
                } else {
                    0f
                },
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = true
            )
        }

        if (rawDir == null || !insideCone) {
            return FlickDragEvaluation(
                previewDirection = null,
                lockedDirection = null,
                visualProgress = 0f,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = false
            )
        }

        val denom = (thresholdPx - deadzonePx).coerceAtLeast(1f)
        val norm = ((absDy - deadzonePx) / denom).coerceIn(0f, 1f)
        val signedNorm = if (rawDir == FlickDirection.UP) norm else -norm
        return if (absDy >= thresholdPx) {
            FlickDragEvaluation(
                previewDirection = rawDir,
                lockedDirection = rawDir,
                visualProgress = if (rawDir == FlickDirection.UP) 1f else -1f,
                flickEverLocked = true,
                didNewlyLock = true,
                didUnlockFlick = false
            )
        } else {
            FlickDragEvaluation(
                previewDirection = rawDir,
                lockedDirection = null,
                visualProgress = signedNorm,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = false
            )
        }
    }
}

internal data class FlickSpringBack(
    val startProgress: Float,
    val elapsedNs: Long = 0L,
    val durationNs: Long = KeyStrikePulsePhysics.FLICK_SPRING_DURATION_NS
) {
    val currentProgress: Float
        get() {
            val t = if (durationNs <= 0L) 1f else (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
            val ease = (1f - t) * (1f - t)
            return startProgress * ease
        }
}

internal data class KeyStrikePulse(
    val elapsedNs: Long = 0L,
    val durationNs: Long = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS,
    val intensityBoost: Float = 1.0f
) {
    val progress: Float
        get() = if (durationNs <= 0L) 1f else (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)

    val decay: Float
        get() = (1f - progress).let { it * it }
}

internal object KeyStrikePulsePhysics {
    const val STRIKE_PULSE_DURATION_NS = 120_000_000L
    const val RELEASE_PULSE_DURATION_NS = 115_000_000L
    const val SWIPE_UP_PULSE_DURATION_NS = 140_000_000L
    const val FLICK_SPRING_DURATION_NS = 110_000_000L
    const val MAX_STEP_NS = 50_000_000L
    const val PRESSED_SCALE = 0.945f
    const val PRESSED_TRAVEL_DP = 1.35f

    fun advancePulses(pulses: MutableMap<Int, KeyStrikePulse>, dtNs: Long): Boolean {
        if (pulses.isEmpty()) return false
        val safeDt = dtNs.coerceIn(0L, MAX_STEP_NS)
        val cellIds = pulses.keys.toIntArray()
        for (cellId in cellIds) {
            val pulse = pulses[cellId] ?: continue
            val nextElapsed = pulse.elapsedNs + safeDt
            if (nextElapsed >= pulse.durationNs) {
                pulses.remove(cellId)
            } else if (nextElapsed != pulse.elapsedNs) {
                pulses[cellId] = pulse.copy(elapsedNs = nextElapsed)
            }
        }
        return pulses.isNotEmpty()
    }

    fun advanceFlickSprings(
        springs: MutableMap<Int, FlickSpringBack>,
        progresses: MutableMap<Int, Float>,
        dtNs: Long
    ): Boolean {
        if (springs.isEmpty()) return false
        val safeDt = dtNs.coerceIn(0L, MAX_STEP_NS)
        val cellIds = springs.keys.toIntArray()
        for (cellId in cellIds) {
            val spring = springs[cellId] ?: continue
            val nextElapsed = spring.elapsedNs + safeDt
            if (nextElapsed >= spring.durationNs) {
                springs.remove(cellId)
                progresses.remove(cellId)
            } else {
                val updated = spring.copy(elapsedNs = nextElapsed)
                springs[cellId] = updated
                progresses[cellId] = updated.currentProgress
            }
        }
        return springs.isNotEmpty()
    }
}

private fun startFlickSpringBackIfNeeded(
    cellId: Int,
    flickProgresses: SnapshotStateMap<Int, Float>,
    flickReleaseSprings: SnapshotStateMap<Int, FlickSpringBack>,
    motionAllowed: Boolean
) {
    val cur = flickProgresses[cellId] ?: return
    if (!motionAllowed || kotlin.math.abs(cur) <= 0.02f) {
        flickReleaseSprings.remove(cellId)
        flickProgresses.remove(cellId)
        return
    }
    flickReleaseSprings[cellId] = FlickSpringBack(startProgress = cur)
}

internal fun isKeyPulseMotionAllowed(
    context: Context,
    motionSuppressed: Boolean = false,
    forceOverride: Boolean? = null
): Boolean {
    if (forceOverride != null) return forceOverride
    if (motionSuppressed) return false
    val animScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    if (animScale <= 0.01f) return false
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return pm?.isPowerSaveMode != true
}

@Composable
private fun KeyStrikePulseEffect(
    strikePulses: SnapshotStateMap<Int, KeyStrikePulse>,
    flickReleaseSprings: SnapshotStateMap<Int, FlickSpringBack>,
    flickProgresses: SnapshotStateMap<Int, Float>,
    pulseMotionAllowed: Boolean
) {
    val hasActiveMotion = strikePulses.isNotEmpty() || flickReleaseSprings.isNotEmpty()
    val currentPulseMotionAllowed by rememberUpdatedState(pulseMotionAllowed)
    val currentPulseObserver by rememberUpdatedState(LocalKeyPulseCountObserver.current)
    LaunchedEffect(hasActiveMotion, pulseMotionAllowed) {
        if (!hasActiveMotion || !pulseMotionAllowed) {
            if (!pulseMotionAllowed) {
                strikePulses.clear()
                flickReleaseSprings.clear()
                flickProgresses.clear()
            }
            return@LaunchedEffect
        }
        var prevFrameNanos = -1L
        while ((strikePulses.isNotEmpty() || flickReleaseSprings.isNotEmpty()) && currentPulseMotionAllowed) {
            withFrameNanos { nowNanos ->
                val dtNs = if (prevFrameNanos < 0L) 0L else (nowNanos - prevFrameNanos).coerceAtLeast(0L)
                prevFrameNanos = nowNanos
                KeyStrikePulsePhysics.advancePulses(strikePulses, dtNs)
                KeyStrikePulsePhysics.advanceFlickSprings(flickReleaseSprings, flickProgresses, dtNs)
                currentPulseObserver?.invoke(strikePulses.size)
            }
        }
        if (!currentPulseMotionAllowed) {
            strikePulses.clear()
            flickReleaseSprings.clear()
            flickProgresses.clear()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun GamepadKeycapPulseEffect(
    gamepadFeedback: GamepadKeyFeedbackState?,
    hitCells: List<HitCell>,
    occluded: Boolean,
    occludedActions: Set<String>,
    gamepadPressedCellIds: MutableList<Int>,
    strikePulses: SnapshotStateMap<Int, KeyStrikePulse>,
    pulseMotionAllowed: Boolean
) {
    val seq = gamepadFeedback?.pulseSeq ?: 0L
    val currentHitCells by rememberUpdatedState(hitCells)
    val currentOccluded by rememberUpdatedState(occluded)
    val currentOccludedActions by rememberUpdatedState(occludedActions)
    val currentPulseMotionAllowed by rememberUpdatedState(pulseMotionAllowed)
    LaunchedEffect(gamepadFeedback, seq) {
        val action = gamepadFeedback?.pulsedAction
        if (seq == 0L || action == null || currentOccluded || action in currentOccludedActions) {
            gamepadPressedCellIds.clear()
            return@LaunchedEffect
        }
        val matchedIds = currentHitCells
            .filter { it.spec.action == action }
            .map { it.id }
        gamepadPressedCellIds.clear()
        if (matchedIds.isEmpty()) return@LaunchedEffect
        gamepadPressedCellIds.addAll(matchedIds)
        matchedIds.forEach { cellId ->
            recordKeyStrikePulse(
                pulses = strikePulses,
                cellId = cellId,
                durationNs = 260_000_000L,
                intensityBoost = 1.35f,
                motionAllowed = currentPulseMotionAllowed
            )
        }
        delay(150L)
        gamepadPressedCellIds.removeAll(matchedIds.toSet())
    }
}

private fun recordKeyStrikePulse(
    pulses: SnapshotStateMap<Int, KeyStrikePulse>,
    cellId: Int,
    durationNs: Long,
    intensityBoost: Float,
    motionAllowed: Boolean
) {
    if (!motionAllowed) {
        if (pulses.isNotEmpty()) {
            pulses.clear()
        }
        return
    }
    pulses[cellId] = KeyStrikePulse(
        elapsedNs = 0L,
        durationNs = durationNs,
        intensityBoost = intensityBoost
    )
}

private data class KeycapDrawMetrics(
    val densityPx: Float,
    val cornerPx: Float,
    val cornerRadius: CornerRadius,
    val shadowOffsetPx: Float,
    val outerHaloWidePx: Float,
    val outerHaloTightPx: Float,
    val idleHaloWidePx: Float,
    val idleHaloTightPx: Float,
    val rimStrokeIdlePx: Float,
    val rimStrokeActivePx: Float,
    val rimStrokeBurstPx: Float,
    val innerGlowStrokePx: Float,
    val lockBarWidthPx: Float,
    val lockBarHeightPx: Float,
    val mainLabelSizePx: Float,
    val compactLabelSizePx: Float,
    val minLabelSizePx: Float,
    val labelHorizPadPx: Float,
    val subLabelSizePx: Float,
    val spacebarScrubEnabled: Boolean
)

private fun buildKeycapDrawMetrics(
    densityPx: Float,
    isGlassTheme: Boolean,
    isLargeT9Grid: Boolean,
    spacebarScrubEnabled: Boolean,
    isEinkTheme: Boolean = false
): KeycapDrawMetrics {
    val cornerPx = (if (isGlassTheme) 9.2f else 7f) * densityPx
    return KeycapDrawMetrics(
        densityPx = densityPx,
        cornerPx = cornerPx,
        cornerRadius = CornerRadius(cornerPx, cornerPx),
        shadowOffsetPx = 1.15f * densityPx,
        outerHaloWidePx = 5.0f * densityPx,
        outerHaloTightPx = 2.1f * densityPx,
        idleHaloWidePx = 2.2f * densityPx,
        idleHaloTightPx = 0.95f * densityPx,
        rimStrokeIdlePx = when {
            isEinkTheme -> 1.45f * densityPx
            isGlassTheme -> 1.35f * densityPx
            else -> 1f * densityPx
        },
        rimStrokeActivePx = 1.65f * densityPx,
        rimStrokeBurstPx = 2.30f * densityPx,
        innerGlowStrokePx = 2.3f * densityPx,
        lockBarWidthPx = 14f * densityPx,
        lockBarHeightPx = 2.5f * densityPx,
        mainLabelSizePx = (if (isLargeT9Grid) 18.5f else 15.5f) * densityPx,
        compactLabelSizePx = (if (isLargeT9Grid) 15.5f else 12f) * densityPx,
        minLabelSizePx = 8.5f * densityPx,
        labelHorizPadPx = 5f * densityPx,
        subLabelSizePx = when {
            isLargeT9Grid && isEinkTheme -> 12.5f * densityPx
            isLargeT9Grid -> 12f * densityPx
            isEinkTheme -> 11f * densityPx
            else -> 10f * densityPx
        },
        spacebarScrubEnabled = spacebarScrubEnabled
    )
}

private data class KeycapPaints(
    val labelPaint: android.graphics.Paint,
    val subPaint: android.graphics.Paint,
    val flickLabelPaint: android.graphics.Paint,
    val spaceChevronPaint: android.graphics.Paint,
    val useFallbackPasteEmoji: Boolean
)

private data class KeycapCellState(
    val isPressed: Boolean,
    val isScrubbing: Boolean,
    val pulse: KeyStrikePulse?,
    val flickProgress: Float = 0f,
    val isBinaryEinkFlick: Boolean = false,
    val modifiers: ModifierIndicatorState,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val allowPressMotion: Boolean = true,
    val strings: AppStrings? = null,
    val chineseQwertySwipeDownEnglish: Boolean = false
)

private fun resolveAnimatedKeycapColors(
    cell: HitCell,
    state: KeycapCellState,
    pulseDecay: Float
): ResolvedKeycapColors {
    val idleColors = resolveKeycapColors(
        spec = cell.spec,
        isPressed = false,
        modifiers = state.modifiers,
        visualTheme = state.visualTheme,
        neonGlassIntensity = state.neonGlassIntensity
    )
    if (!state.isPressed && pulseDecay <= 0.01f) {
        return idleColors
    }
    val pressedColors = resolveKeycapColors(
        spec = cell.spec,
        isPressed = true,
        modifiers = state.modifiers,
        visualTheme = state.visualTheme,
        neonGlassIntensity = state.neonGlassIntensity
    )
    if (state.isPressed) {
        return pressedColors
    }
    val t = (pulseDecay * 0.78f).coerceIn(0f, 1f)
    return idleColors.copy(
        fill = lerp(idleColors.fill, pressedColors.fill, t),
        border = lerp(idleColors.border, pressedColors.border, t),
        borderBottomRight = lerp(idleColors.borderBottomRight, pressedColors.borderBottomRight, t),
        glowColor = if (idleColors.glowColor == Color.Transparent) {
            pressedColors.glowColor
        } else {
            lerp(idleColors.glowColor, pressedColors.glowColor, t)
        },
        glowAlpha = idleColors.glowAlpha + (pressedColors.glowAlpha - idleColors.glowAlpha) * t,
        topSheenAlpha = idleColors.topSheenAlpha + (pressedColors.topSheenAlpha - idleColors.topSheenAlpha) * t,
        mainText = lerp(idleColors.mainText, pressedColors.mainText, t),
        subText = lerp(idleColors.subText, pressedColors.subText, t)
    )
}

private fun DrawScope.drawKeycapCell(
    cell: HitCell,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    paints: KeycapPaints
) {
    val pulseDecay = if (state.allowPressMotion) state.pulse?.decay ?: 0f else 0f
    val colors = resolveAnimatedKeycapColors(cell, state, pulseDecay)
    val effectiveHighlight = if (state.allowPressMotion) maxOf(if (state.isPressed) 1f else 0f, pulseDecay) else 0f
    val pressFactor = if (state.allowPressMotion) maxOf(if (state.isPressed) 1f else 0f, pulseDecay * 0.65f) else 0f
    val scale = 1f - (1f - KeyStrikePulsePhysics.PRESSED_SCALE) * pressFactor
    val maxSafeTravelPx = (cell.rect.height * (1f - scale) * 0.45f).coerceAtLeast(0f)
    val travelPx = (KeyStrikePulsePhysics.PRESSED_TRAVEL_DP * metrics.densityPx * pressFactor)
        .coerceAtMost(maxSafeTravelPx)

    if (!state.visualTheme.isPaperLike) {
        drawKeycapOuterHalo(cell.rect, colors, state, metrics)
    }

    withTransform({
        if (travelPx > 0.01f) {
            translate(top = travelPx)
        }
        if (scale < 0.999f) {
            scale(scaleX = scale, scaleY = scale, pivot = cell.rect.center)
        }
    }) {
        if (colors.isLiquidGlass) {
            drawLiquidGlassKeycapBody(cell.rect, colors, effectiveHighlight, state.isPressed, metrics)
        } else {
            drawCharcoalKeycapBody(cell.rect, colors, effectiveHighlight, state, metrics)
        }

        if (effectiveHighlight > 0.01f && !state.visualTheme.isPaperLike) {
            drawPressInnerFlash(cell.rect, colors, effectiveHighlight, metrics)
        }

        if (state.isScrubbing) {
            drawScrubOverlay(cell.rect, colors, metrics, state.visualTheme)
        }

        drawKeycapFlickRim(cell.rect, colors, state, metrics)

        drawKeycapIndicatorBar(cell.rect, cell.spec, colors, metrics, state.visualTheme)
        drawKeycapLabels(cell, colors, state, metrics, paints)
    }
}

private fun DrawScope.drawKeycapFlickRim(
    rect: Rect,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    val flickProgress = state.flickProgress
    val absProgress = kotlin.math.abs(flickProgress).coerceIn(0f, 1f)
    if (state.isBinaryEinkFlick && absProgress >= 0.99f) {
        drawEinkLockedFlickOutline(
            rect = rect,
            isPressed = state.isPressed,
            isFlickUp = flickProgress > 0f,
            colors = colors,
            metrics = metrics
        )
        return
    }
    if (!state.allowPressMotion || absProgress <= 0.01f) return
    val visualTheme = state.visualTheme
    val flickAccent = when {
        colors.isLiquidGlass -> if (flickProgress > 0f) NeonGlassColors.NeonCyan else NeonGlassColors.NeonPink
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val gradientColors = if (flickProgress > 0f) {
        listOf(
            flickAccent.copy(alpha = 0.28f * absProgress),
            Color.Transparent
        )
    } else {
        listOf(
            Color.Transparent,
            flickAccent.copy(alpha = 0.28f * absProgress)
        )
    }
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = gradientColors,
            startY = topLeft.y,
            endY = topLeft.y + boxSize.height
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )
    drawRoundRect(
        color = flickAccent.copy(alpha = (0.38f + 0.56f * absProgress).coerceIn(0f, 0.94f)),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(
            width = metrics.rimStrokeIdlePx + (metrics.rimStrokeActivePx - metrics.rimStrokeIdlePx) * absProgress
        )
    )
}

private fun DrawScope.drawEinkLockedFlickOutline(
    rect: Rect,
    isPressed: Boolean,
    isFlickUp: Boolean,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics
) {
    val expandPx = if (isPressed) EINK_PRESSED_OUTER_EXPANSION_DP * metrics.densityPx else 0f
    val topLeft = Offset(rect.left - expandPx, rect.top - expandPx)
    val boxSize = Size(rect.width + expandPx * 2f, rect.height + expandPx * 2f)
    val barH = (4.5f * metrics.densityPx).coerceAtMost(boxSize.height * 0.24f)
    val barColor = if (colors.fill == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    val insetX = (metrics.cornerPx * 0.45f).coerceAtMost(boxSize.width * 0.22f)
    val barW = (boxSize.width - insetX * 2f).coerceAtLeast(4f)
    val barTopY = if (isFlickUp) {
        topLeft.y + 3.0f * metrics.densityPx
    } else {
        topLeft.y + boxSize.height - barH - 3.0f * metrics.densityPx
    }
    drawRoundRect(
        color = barColor,
        topLeft = Offset(topLeft.x + insetX, barTopY),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(barH * 0.5f)
    )
}

private fun DrawScope.drawKeycapOuterHalo(
    rect: Rect,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val cornerPx = metrics.cornerPx

    if (colors.glowAlpha > 0.01f) {
        val activeHalo = colors.isSelected ||
            (state.allowPressMotion && (state.isPressed || (state.pulse?.decay ?: 0f) > 0.05f))
        val widePx = if (activeHalo) metrics.outerHaloWidePx else metrics.idleHaloWidePx
        val tightPx = if (activeHalo) metrics.outerHaloTightPx else metrics.idleHaloTightPx
        val wideAlphaScale = if (activeHalo) 0.36f else 0.34f
        val tightAlphaScale = if (activeHalo) 0.74f else 0.78f
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * wideAlphaScale).coerceIn(0f, 1f)),
            topLeft = Offset(topLeft.x - widePx, topLeft.y - widePx),
            size = Size(boxSize.width + widePx * 2f, boxSize.height + widePx * 2f),
            cornerRadius = CornerRadius(cornerPx + widePx)
        )
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * tightAlphaScale).coerceIn(0f, 1f)),
            topLeft = Offset(topLeft.x - tightPx, topLeft.y - tightPx),
            size = Size(boxSize.width + tightPx * 2f, boxSize.height + tightPx * 2f),
            cornerRadius = CornerRadius(cornerPx + tightPx)
        )
    }

    val pulse = if (state.allowPressMotion) state.pulse else null
    if (pulse != null && pulse.decay > 0.01f) {
        val burstColor = if (colors.isLiquidGlass) colors.glowColor else CyberColors.CyberCyan
        val spread = (2.0f + 4.8f * pulse.progress) * metrics.densityPx * pulse.intensityBoost
        val ringAlpha = (0.64f * pulse.decay * pulse.intensityBoost).coerceIn(0f, 0.85f)
        val strokeW = (1.5f - 0.6f * pulse.progress).coerceAtLeast(0.6f) * metrics.densityPx
        drawRoundRect(
            color = burstColor.copy(alpha = (ringAlpha * 0.28f).coerceIn(0f, 0.36f)),
            topLeft = Offset(topLeft.x - spread * 0.7f, topLeft.y - spread * 0.7f),
            size = Size(boxSize.width + spread * 1.4f, boxSize.height + spread * 1.4f),
            cornerRadius = CornerRadius(cornerPx + spread * 0.7f)
        )
        drawRoundRect(
            color = lerp(burstColor, Color.White, 0.35f).copy(alpha = ringAlpha),
            topLeft = Offset(topLeft.x - spread, topLeft.y - spread),
            size = Size(boxSize.width + spread * 2f, boxSize.height + spread * 2f),
            cornerRadius = CornerRadius(cornerPx + spread),
            style = Stroke(width = strokeW)
        )
    }
}

private fun DrawScope.drawLiquidGlassKeycapBody(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    isPressed: Boolean,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val cornerPx = metrics.cornerPx

    // Glass depth drop shadow beneath idle capsules
    if (!isPressed && !colors.isSelected) {
        drawRoundRect(
            color = NeonGlassColors.GlassShadow.copy(alpha = 0.56f),
            topLeft = Offset(topLeft.x, topLeft.y + metrics.shadowOffsetPx),
            size = boxSize,
            cornerRadius = metrics.cornerRadius
        )
    }

    // Smoked refractive glass body
    drawRoundRect(
        color = colors.fill,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    // Inner neon edge refraction inside the glass wall
    val innerStroke = metrics.innerGlowStrokePx
    if (!colors.isSelected && boxSize.width > innerStroke * 2f + 2f && boxSize.height > innerStroke * 2f + 2f) {
        val inset = innerStroke * 0.5f
        drawRoundRect(
            color = colors.glowColor.copy(alpha = (colors.glowAlpha * 0.34f).coerceIn(0f, 0.34f)),
            topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
            size = Size(boxSize.width - innerStroke, boxSize.height - innerStroke),
            cornerRadius = CornerRadius((cornerPx - inset * 0.7f).coerceAtLeast(1f)),
            style = Stroke(width = innerStroke)
        )
    }

    // Convex upper glass specular sheen + top Fresnel catchlight line
    if (colors.topSheenAlpha > 0.01f && boxSize.height > 8f && boxSize.width > 8f) {
        val sheenH = boxSize.height * 0.48f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = colors.topSheenAlpha.coerceIn(0f, 0.45f)),
                    Color.White.copy(alpha = (colors.topSheenAlpha * 0.18f).coerceIn(0f, 0.12f)),
                    Color.Transparent
                ),
                startY = topLeft.y + 1f,
                endY = topLeft.y + sheenH
            ),
            topLeft = Offset(topLeft.x + 1f, topLeft.y + 1f),
            size = Size((boxSize.width - 2f).coerceAtLeast(1f), sheenH),
            cornerRadius = CornerRadius((cornerPx - 1f).coerceAtLeast(1f))
        )
        val catchInset = (cornerPx * 0.80f).coerceAtMost(boxSize.width * 0.35f)
        if (boxSize.width > catchInset * 2f + 3f) {
            drawLine(
                color = Color.White.copy(alpha = (colors.topSheenAlpha * 1.65f).coerceIn(0f, 0.65f)),
                start = Offset(topLeft.x + catchInset, topLeft.y + 1.3f),
                end = Offset(topLeft.x + boxSize.width - catchInset, topLeft.y + 1.3f),
                strokeWidth = 1.15f
            )
        }
    }

    // Luminous continuous rootshell-style neon border (burst-thickened on press/afterglow)
    val baseRim = if (colors.isSelected) metrics.rimStrokeActivePx else metrics.rimStrokeIdlePx
    val activeRim = baseRim + (metrics.rimStrokeBurstPx - baseRim) * effectiveHighlight
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                colors.border,
                lerp(colors.border, colors.borderBottomRight, 0.5f),
                colors.borderBottomRight
            ),
            start = topLeft,
            end = rect.bottomRight
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = activeRim)
    )
}

private fun DrawScope.drawCharcoalKeycapBody(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics
) {
    if (state.visualTheme.isEink && state.isPressed) {
        drawEinkPressedKeycapStamp(rect = rect, colors = colors, metrics = metrics)
        return
    }
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val shadowColor = if (state.visualTheme.isParchment) ParchmentColors.KeyShadow else CyberColors.KeyShadow

    if (!state.isPressed && !state.visualTheme.isEink) {
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(topLeft.x, topLeft.y + metrics.shadowOffsetPx),
            size = boxSize,
            cornerRadius = metrics.cornerRadius
        )
    }

    drawRoundRect(
        color = colors.fill,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    val strokeWidth = when {
        effectiveHighlight > 0.01f -> 1f + (1.85f * metrics.densityPx - 1f) * effectiveHighlight
        state.visualTheme.isEink -> metrics.rimStrokeIdlePx
        else -> 1f
    }
    drawRoundRect(
        color = colors.border,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = strokeWidth)
    )
}

/**
 * Draws a high-contrast pure binary E-Ink double-frame stamp expanded slightly into the inter-key
 * gap so pressed feedback is visible around the user's fingertip and unmistakably legible on e-paper.
 */
private fun DrawScope.drawEinkPressedKeycapStamp(rect: Rect, colors: ResolvedKeycapColors, metrics: KeycapDrawMetrics) {
    val expandPx = EINK_PRESSED_OUTER_EXPANSION_DP * metrics.densityPx
    val topLeft = Offset(rect.left - expandPx, rect.top - expandPx)
    val boxSize = Size(rect.width + expandPx * 2f, rect.height + expandPx * 2f)
    val expandedCorner = CornerRadius(metrics.cornerPx + expandPx * 0.5f)
    val outerStroke = 2.8f * metrics.densityPx

    drawRoundRect(
        color = colors.fill,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = expandedCorner
    )
    drawRoundRect(
        color = EinkMonochromeColors.PureBlack,
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = expandedCorner,
        style = Stroke(width = outerStroke)
    )

    val innerInset = 3.2f * metrics.densityPx
    if (boxSize.width > innerInset * 2f + 4f && boxSize.height > innerInset * 2f + 4f) {
        val innerRingColor = if (colors.fill == EinkMonochromeColors.PureBlack) {
            EinkMonochromeColors.PureWhite
        } else {
            EinkMonochromeColors.PureBlack
        }
        drawRoundRect(
            color = innerRingColor,
            topLeft = Offset(topLeft.x + innerInset, topLeft.y + innerInset),
            size = Size(boxSize.width - innerInset * 2f, boxSize.height - innerInset * 2f),
            cornerRadius = CornerRadius((metrics.cornerPx + expandPx * 0.5f - innerInset).coerceAtLeast(1f)),
            style = Stroke(width = 1.8f * metrics.densityPx)
        )
    }
}

/**
 * Renders edge-biased perimeter radial highlight + top bevel flash while keeping the central glyph band
 * dark/saturated so WCAG AA (>= 4.5:1) legibility is never washed out under white text.
 */
private fun DrawScope.drawPressInnerFlash(
    rect: Rect,
    colors: ResolvedKeycapColors,
    effectiveHighlight: Float,
    metrics: KeycapDrawMetrics
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    if (boxSize.width <= 6f || boxSize.height <= 6f) return

    val flashAccent = if (colors.isLiquidGlass) colors.glowColor else CyberColors.CyberCyan
    val outerRadius = maxOf(boxSize.width, boxSize.height) * 0.68f
    drawRoundRect(
        brush = Brush.radialGradient(
            0.00f to Color.Transparent,
            0.48f to Color.Transparent,
            0.86f to flashAccent.copy(alpha = (0.28f * effectiveHighlight).coerceIn(0f, 0.36f)),
            1.00f to Color.White.copy(alpha = (0.38f * effectiveHighlight).coerceIn(0f, 0.48f)),
            center = rect.center,
            radius = outerRadius
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )

    val bevelH = (boxSize.height * 0.28f).coerceAtLeast(3f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.42f * effectiveHighlight).coerceIn(0f, 0.52f)),
                flashAccent.copy(alpha = (0.14f * effectiveHighlight).coerceIn(0f, 0.22f)),
                Color.Transparent
            ),
            startY = topLeft.y + 1f,
            endY = topLeft.y + bevelH
        ),
        topLeft = Offset(topLeft.x + 1f, topLeft.y + 1f),
        size = Size((boxSize.width - 2f).coerceAtLeast(1f), bevelH),
        cornerRadius = CornerRadius((metrics.cornerPx - 1f).coerceAtLeast(1f))
    )

    val inset = 1.2f * metrics.densityPx
    if (boxSize.width > inset * 2f + 4f && boxSize.height > inset * 2f + 4f) {
        drawRoundRect(
            color = lerp(flashAccent, Color.White, 0.55f).copy(
                alpha = (0.56f * effectiveHighlight).coerceIn(0f, 0.70f)
            ),
            topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
            size = Size(boxSize.width - inset * 2f, boxSize.height - inset * 2f),
            cornerRadius = CornerRadius((metrics.cornerPx - inset).coerceAtLeast(1f)),
            style = Stroke(width = 1.1f * metrics.densityPx)
        )
    }
}

private fun DrawScope.drawScrubOverlay(
    rect: Rect,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics,
    visualTheme: DeckVisualTheme
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    val scrubAccent = when {
        colors.isLiquidGlass -> NeonGlassColors.NeonCyan
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                scrubAccent.copy(alpha = 0.08f),
                scrubAccent.copy(alpha = 0.30f),
                scrubAccent.copy(alpha = 0.08f)
            ),
            startX = topLeft.x,
            endX = topLeft.x + boxSize.width
        ),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius
    )
    drawRoundRect(
        color = scrubAccent.copy(alpha = 0.92f),
        topLeft = topLeft,
        size = boxSize,
        cornerRadius = metrics.cornerRadius,
        style = Stroke(width = metrics.rimStrokeActivePx)
    )
}

private fun DrawScope.drawKeycapIndicatorBar(
    rect: Rect,
    spec: KeySpec,
    colors: ResolvedKeycapColors,
    metrics: KeycapDrawMetrics,
    visualTheme: DeckVisualTheme
) {
    val topLeft = rect.topLeft
    val boxSize = rect.size
    if (colors.showLockBar) {
        drawRoundRect(
            color = colors.mainText,
            topLeft = Offset(
                topLeft.x + (boxSize.width - metrics.lockBarWidthPx) * 0.5f,
                topLeft.y + boxSize.height - metrics.lockBarHeightPx - 3.5f
            ),
            size = Size(metrics.lockBarWidthPx, metrics.lockBarHeightPx),
            cornerRadius = CornerRadius(2f, 2f)
        )
    } else if (spec.homing) {
        val barW = boxSize.width * 0.30f
        val barColor = when {
            colors.isSelected -> colors.mainText.copy(alpha = if (visualTheme.isEink) 1f else 0.68f)
            colors.isLiquidGlass -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.78f)
            visualTheme.isEink -> EinkMonochromeColors.SubInk
            visualTheme.isParchment -> ParchmentColors.TextSecondary.copy(alpha = 0.65f)
            else -> CyberColors.TextSecondary.copy(alpha = 0.65f)
        }
        drawRoundRect(
            color = barColor,
            topLeft = Offset(topLeft.x + (boxSize.width - barW) * 0.5f, topLeft.y + boxSize.height - 5.5f),
            size = Size(barW, 2.2f),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}

@Suppress("CyclomaticComplexMethod")
private fun DrawScope.drawKeycapLabels(
    cell: HitCell,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    paints: KeycapPaints
) {
    val rect = cell.rect
    val spec = cell.spec
    val topLeft = rect.topLeft
    val boxSize = rect.size
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val displayMain = resolveKeyDisplayLabel(
            spec = spec,
            modifiers = state.modifiers,
            useFallbackPasteEmoji = paints.useFallbackPasteEmoji,
            strings = state.strings
        )
        val hint = resolveKeyHintLabel(
            spec = spec,
            modifiers = state.modifiers,
            showLockBar = colors.showLockBar,
            strings = state.strings
        )
        val downHint = if (!colors.showLockBar && spec.swipeDownLabel.isNotEmpty()) {
            state.strings?.localizeKeyFlickLabel(spec.swipeDownLabel) ?: spec.swipeDownLabel
        } else {
            ""
        }

        val flickProgress = if (state.allowPressMotion || state.isBinaryEinkFlick) {
            state.flickProgress.coerceIn(-1f, 1f)
        } else {
            0f
        }
        val absProgress = kotlin.math.abs(flickProgress)
        val activeFlickLabel = when {
            flickProgress > 0.005f ->
                (state.strings?.localizeKeyFlickLabel(spec.swipeUpLabel) ?: spec.swipeUpLabel).ifEmpty { hint }
            flickProgress < -0.005f -> spec.effectiveSwipeDownPreviewLabel(
                modifiers = state.modifiers,
                isChineseQwertyMode = state.modifiers.isChineseQwertyMode(),
                chineseSwipeDownEnglishEnabled = state.chineseQwertySwipeDownEnglish,
                strings = state.strings
            )
            else -> ""
        }
        val isAnimatingFlick = absProgress > 0.005f && activeFlickLabel.isNotEmpty()
        val isFlickingUp = flickProgress > 0f
        val isBinaryEinkLocked = state.isBinaryEinkFlick && isAnimatingFlick && absProgress >= 0.99f

        val baseMainSize = resolveFittedLabelSize(
            text = displayMain,
            isT9Digit = spec.style == "t9_digit",
            maxWidth = (boxSize.width - metrics.labelHorizPadPx).coerceAtLeast(8f),
            metrics = metrics,
            paint = paints.labelPaint
        )
        val verticalBias = when {
            hint.isNotEmpty() && downHint.isNotEmpty() -> 0.52f
            hint.isNotEmpty() -> 0.60f
            downHint.isNotEmpty() -> 0.46f
            else -> 0.54f
        }

        if (!isBinaryEinkLocked) {
            val labelPaint = paints.labelPaint
            val mainScale = if (isAnimatingFlick) 1f - 0.28f * absProgress else 1f
            val mainAlpha = if (isAnimatingFlick) (1f - 0.82f * absProgress).coerceIn(0.18f, 1f) else 1f
            val mainShiftY = if (isAnimatingFlick) {
                (if (isFlickingUp) 1f else -1f) * 6.5f * metrics.densityPx * absProgress
            } else {
                0f
            }
            labelPaint.color = colors.mainText.copy(alpha = colors.mainText.alpha * mainAlpha).toArgb()
            labelPaint.textSize = baseMainSize * mainScale
            val centerX = topLeft.x + boxSize.width * 0.5f
            val centerY = topLeft.y + boxSize.height * verticalBias -
                (labelPaint.descent() + labelPaint.ascent()) * 0.5f + mainShiftY
            native.drawText(displayMain, centerX, centerY, labelPaint)
        }

        if (spec.action == "SPACE" && metrics.spacebarScrubEnabled && boxSize.width >= 40f) {
            drawSpacebarScrubChevrons(native, rect, verticalBias, colors, state, metrics, paints)
        }

        if (hint.isNotEmpty() && !isBinaryEinkLocked && (!isAnimatingFlick || !isFlickingUp)) {
            val topAlpha = if (isAnimatingFlick) (1f - absProgress).coerceIn(0f, 1f) else 1f
            if (topAlpha > 0.02f) {
                drawKeycapHintLabel(
                    native = native,
                    rect = rect,
                    hint = hint,
                    subTextColor = colors.subText.copy(alpha = colors.subText.alpha * topAlpha),
                    metrics = metrics,
                    subPaint = paints.subPaint
                )
            }
        }
        if (downHint.isNotEmpty() && !isBinaryEinkLocked && (!isAnimatingFlick || isFlickingUp)) {
            drawKeycapDownHintRegion(
                native = native,
                rect = rect,
                spec = spec,
                downHint = downHint,
                flickFadeAlpha = if (isAnimatingFlick) (1f - absProgress).coerceIn(0f, 1f) else 1f,
                colors = colors,
                state = state,
                metrics = metrics,
                subPaint = paints.subPaint
            )
        }
        if (isAnimatingFlick) {
            drawFlickingSecondaryLabel(
                native = native,
                rect = rect,
                label = activeFlickLabel,
                isFlickingUp = isFlickingUp,
                absProgress = absProgress,
                colors = colors,
                visualTheme = state.visualTheme,
                metrics = metrics,
                paints = paints
            )
        }
    }
}

private fun resolveFittedLabelSize(
    text: String,
    isT9Digit: Boolean,
    maxWidth: Float,
    metrics: KeycapDrawMetrics,
    paint: android.graphics.Paint
): Float {
    val isMultiCjk = text.length >= 2 && text.any { it.code >= 0x2E80 }
    val baseSize = when {
        isMultiCjk -> metrics.compactLabelSizePx
        isT9Digit -> metrics.mainLabelSizePx
        text.length >= 3 -> metrics.compactLabelSizePx
        else -> metrics.mainLabelSizePx
    }
    paint.textSize = baseSize
    val measured = paint.measureText(text)
    return if (measured > maxWidth && measured > 1f) {
        (baseSize * (maxWidth / measured)).coerceAtLeast(metrics.minLabelSizePx)
    } else {
        baseSize
    }
}

@Suppress("LongParameterList")
private fun drawFlickingSecondaryLabel(
    native: android.graphics.Canvas,
    rect: Rect,
    label: String,
    isFlickingUp: Boolean,
    absProgress: Float,
    colors: ResolvedKeycapColors,
    visualTheme: DeckVisualTheme,
    metrics: KeycapDrawMetrics,
    paints: KeycapPaints
) {
    val startSizeBase = if (isFlickingUp) metrics.subLabelSizePx else metrics.subLabelSizePx * 0.88f
    val maxSubW = (rect.width - 7f).coerceAtLeast(6f)
    val flickPaint = paints.flickLabelPaint
    flickPaint.textSize = startSizeBase
    val rawStartW = flickPaint.measureText(label)
    val startSize = if (rawStartW > maxSubW && rawStartW > 1f) {
        (startSizeBase * (maxSubW / rawStartW)).coerceAtLeast(metrics.minLabelSizePx * 0.78f)
    } else {
        startSizeBase
    }
    flickPaint.textSize = startSize
    val startWidth = flickPaint.measureText(label)

    val maxTargetW = (rect.width - metrics.labelHorizPadPx).coerceAtLeast(8f)
    val fittedMainSize = resolveFittedLabelSize(
        text = label,
        isT9Digit = false,
        maxWidth = maxTargetW,
        metrics = metrics,
        paint = flickPaint
    )
    val thresholdPop = if (absProgress >= 0.99f) {
        1.08f
    } else {
        1f + 0.08f * ((absProgress - 0.85f) / 0.15f).coerceIn(0f, 1f)
    }
    val targetSize = fittedMainSize * thresholdPop
    val curSize = startSize + (targetSize - startSize) * absProgress

    val startCenterX = rect.right - 4.0f - startWidth * 0.5f
    val endCenterX = rect.center.x
    val curCenterX = startCenterX + (endCenterX - startCenterX) * absProgress

    val startBaselineY = if (isFlickingUp) {
        rect.top + startSize + 2.2f
    } else {
        rect.bottom - 2.6f * metrics.densityPx
    }
    flickPaint.textSize = curSize
    val endBaselineY = rect.center.y - (flickPaint.descent() + flickPaint.ascent()) * 0.5f
    val curBaselineY = startBaselineY + (endBaselineY - startBaselineY) * absProgress

    val lockAccent = when {
        colors.isLiquidGlass -> if (isFlickingUp) NeonGlassColors.NeonCyan else NeonGlassColors.NeonPink
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.ActiveAccent
        else -> CyberColors.CyberCyan
    }
    val targetColor = if (absProgress >= 0.99f && !visualTheme.isPaperLike) {
        lerp(colors.mainText, lockAccent, 0.35f)
    } else {
        colors.mainText
    }
    flickPaint.color = if (absProgress >= 0.999f) {
        targetColor.toArgb()
    } else {
        lerp(colors.subText, targetColor, absProgress).toArgb()
    }
    native.drawText(label, curCenterX, curBaselineY, flickPaint)
}

@Suppress("LongParameterList")
private fun drawKeycapDownHintRegion(
    native: android.graphics.Canvas,
    rect: Rect,
    spec: KeySpec,
    downHint: String,
    flickFadeAlpha: Float,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    subPaint: android.graphics.Paint
) {
    if (flickFadeAlpha <= 0.02f) return
    val splitSegments = if (spec.action == "TOGGLE_LANG") {
        resolveToggleLangSplitDownHintSegments(
            downHint = downHint,
            isTraditionalChinese = state.modifiers.isTraditionalChinese,
            visualTheme = state.visualTheme,
            isPressed = state.isPressed,
            colors = colors
        )
    } else {
        null
    }
    if (splitSegments != null) {
        drawSplitDownHintLabel(
            native = native,
            rect = rect,
            segments = splitSegments,
            fadeAlpha = flickFadeAlpha,
            metrics = metrics,
            subPaint = subPaint
        )
        return
    }
    val baseDownAlpha = if (state.visualTheme.isEink) 1f else 0.74f
    val downAlpha = (baseDownAlpha * flickFadeAlpha).coerceIn(0f, 1f)
    if (downAlpha > 0.02f) {
        drawKeycapDownHintLabel(
            native = native,
            rect = rect,
            hint = downHint,
            subTextColor = colors.subText.copy(alpha = colors.subText.alpha * downAlpha),
            metrics = metrics,
            subPaint = subPaint
        )
    }
}

@Suppress("LongParameterList")
private fun drawSplitDownHintLabel(
    native: android.graphics.Canvas,
    rect: Rect,
    segments: List<SplitDownHintSegment>,
    fadeAlpha: Float,
    metrics: KeycapDrawMetrics,
    subPaint: android.graphics.Paint
) {
    val prevFakeBold = subPaint.isFakeBoldText
    try {
        val baseSize = metrics.subLabelSizePx * 0.88f
        subPaint.textSize = baseSize
        var rawTotalW = 0f
        for (seg in segments) {
            subPaint.isFakeBoldText = seg.isBold
            rawTotalW += subPaint.measureText(seg.text)
        }
        val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
        if (rawTotalW > maxSubWidth && rawTotalW > 1f) {
            subPaint.textSize = (baseSize * (maxSubWidth / rawTotalW))
                .coerceAtLeast(metrics.minLabelSizePx * 0.75f)
        }
        val baselineY = rect.bottom - 2.6f * metrics.densityPx
        var rightCursor = rect.right - 4.0f
        for (i in segments.lastIndex downTo 0) {
            val seg = segments[i]
            subPaint.isFakeBoldText = seg.isBold
            val drawColor = if (fadeAlpha >= 0.999f) {
                seg.color
            } else {
                seg.color.copy(alpha = seg.color.alpha * fadeAlpha)
            }
            subPaint.color = drawColor.toArgb()
            native.drawText(seg.text, rightCursor, baselineY, subPaint)
            rightCursor -= subPaint.measureText(seg.text)
        }
    } finally {
        subPaint.isFakeBoldText = prevFakeBold
    }
}

@Suppress("LongParameterList")
private fun drawKeycapDownHintLabel(
    native: android.graphics.Canvas,
    rect: Rect,
    hint: String,
    subTextColor: Color,
    metrics: KeycapDrawMetrics,
    subPaint: android.graphics.Paint
) {
    subPaint.color = subTextColor.toArgb()
    val baseSize = metrics.subLabelSizePx * 0.88f
    subPaint.textSize = baseSize
    val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
    val subW = subPaint.measureText(hint)
    if (subW > maxSubWidth && subW > 1f) {
        subPaint.textSize = (baseSize * (maxSubWidth / subW))
            .coerceAtLeast(metrics.minLabelSizePx * 0.75f)
    }
    native.drawText(
        hint,
        rect.right - 4.0f,
        rect.bottom - 2.6f * metrics.densityPx,
        subPaint
    )
}

@Suppress("LongParameterList")
private fun drawSpacebarScrubChevrons(
    native: android.graphics.Canvas,
    rect: Rect,
    verticalBias: Float,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    metrics: KeycapDrawMetrics,
    paints: KeycapPaints
) {
    val chevronColor = if (state.isScrubbing) {
        when {
            colors.isLiquidGlass -> NeonGlassColors.NeonCyan
            state.visualTheme.isEink -> EinkMonochromeColors.PureBlack
            state.visualTheme.isParchment -> ParchmentColors.ActiveAccent
            else -> CyberColors.CyberCyan
        }
    } else {
        if (state.visualTheme.isEink) colors.subText else colors.subText.copy(alpha = 0.48f)
    }
    val spaceChevronPaint = paints.spaceChevronPaint
    spaceChevronPaint.color = chevronColor.toArgb()
    spaceChevronPaint.textSize = metrics.minLabelSizePx * 1.15f
    val chevronPad = (rect.width * 0.14f).coerceIn(7f, 16f)
    val chevronY = rect.top + rect.height * verticalBias -
        (spaceChevronPaint.descent() + spaceChevronPaint.ascent()) * 0.5f
    native.drawText("‹", rect.left + chevronPad, chevronY, spaceChevronPaint)
    native.drawText("›", rect.right - chevronPad, chevronY, spaceChevronPaint)
}

@Suppress("LongParameterList")
private fun drawKeycapHintLabel(
    native: android.graphics.Canvas,
    rect: Rect,
    hint: String,
    subTextColor: Color,
    metrics: KeycapDrawMetrics,
    subPaint: android.graphics.Paint
) {
    subPaint.color = subTextColor.toArgb()
    subPaint.textSize = metrics.subLabelSizePx
    val maxSubWidth = (rect.width - 7f).coerceAtLeast(6f)
    val subW = subPaint.measureText(hint)
    if (subW > maxSubWidth && subW > 1f) {
        subPaint.textSize = (metrics.subLabelSizePx * (maxSubWidth / subW))
            .coerceAtLeast(metrics.minLabelSizePx * 0.8f)
    }
    native.drawText(
        hint,
        rect.right - 4.0f,
        rect.top + subPaint.textSize + 2.2f,
        subPaint
    )
}

internal const val DUAL_SCREEN_SPACEBAR_ROW_WEIGHT = 0.72f

internal fun resolveSpacebarRowHeightWeights(
    rows: List<List<KeySpec>>,
    spacebarRowWeight: Float = DUAL_SCREEN_SPACEBAR_ROW_WEIGHT
): List<Float> {
    if (rows.size < 5) return emptyList()
    val lastRowHasSpace = rows.lastOrNull()?.any { it.action == "SPACE" } == true
    if (!lastRowHasSpace) return emptyList()
    val clamped = spacebarRowWeight.coerceIn(0.45f, 1.0f)
    return List(rows.size) { index -> if (index == rows.lastIndex) clamped else 1f }
}

private class RowVerticalMetrics(
    val rowTops: FloatArray,
    val rowHeights: FloatArray
)

private fun resolveRowVerticalMetrics(
    rowCount: Int,
    totalH: Float,
    gap: Float,
    edgePad: Float,
    rowHeightWeights: List<Float>
): RowVerticalMetrics {
    val uniformCellH = ((totalH - 2f * edgePad - gap * (rowCount - 1)) / rowCount).coerceAtLeast(12f)
    val hasValidWeights = rowHeightWeights.size == rowCount &&
        rowHeightWeights.all { it.isFinite() && it > 0f }
    val rowHeights = if (hasValidWeights) {
        val usableH = (totalH - 2f * edgePad - gap * (rowCount - 1)).coerceAtLeast(12f * rowCount)
        val totalWeight = rowHeightWeights.sum().coerceAtLeast(0.01f)
        FloatArray(rowCount) { idx ->
            (usableH * (rowHeightWeights[idx] / totalWeight)).coerceAtLeast(12f)
        }
    } else {
        FloatArray(rowCount) { uniformCellH }
    }
    val rowTops = FloatArray(rowCount)
    rowTops[0] = edgePad
    for (i in 1 until rowCount) {
        rowTops[i] = rowTops[i - 1] + rowHeights[i - 1] + gap
    }
    return RowVerticalMetrics(rowTops = rowTops, rowHeights = rowHeights)
}

private class HitRowGeometry(
    val rowIndex: Int,
    val rowCount: Int,
    val totalW: Float,
    private val verticalMetrics: RowVerticalMetrics,
    val gap: Float,
    val edgePad: Float
) {
    val top: Float
        get() = verticalMetrics.rowTops[rowIndex]

    fun spanHeight(effectiveRowSpan: Int): Float {
        val endRow = (rowIndex + effectiveRowSpan - 1).coerceIn(rowIndex, rowCount - 1)
        val bottom = verticalMetrics.rowTops[endRow] + verticalMetrics.rowHeights[endRow]
        return bottom - verticalMetrics.rowTops[rowIndex]
    }
}

private fun filterHiddenLeftColumnCells(cells: List<HitCell>, hiddenRowCount: Int): List<HitCell> =
    if (hiddenRowCount <= 0) {
        cells
    } else {
        cells.filterNot { it.colStart == 0 && it.row < hiddenRowCount }
    }

@Suppress("LongParameterList")
internal fun buildHitCells(
    rows: List<List<KeySpec>>,
    totalW: Float,
    totalH: Float,
    gap: Float,
    edgePad: Float = gap,
    rowHeightWeights: List<Float> = emptyList()
): List<HitCell> {
    if (rows.isEmpty() || totalW <= 10f || totalH <= 10f) return emptyList()
    val rowCount = rows.size
    val verticalMetrics = resolveRowVerticalMetrics(
        rowCount = rowCount,
        totalH = totalH,
        gap = gap,
        edgePad = edgePad,
        rowHeightWeights = rowHeightWeights
    )
    val occupiedColsByRow = Array(rowCount) { HashSet<Int>() }
    val out = ArrayList<HitCell>(28)
    var idSeq = 0

    for ((rIdx, row) in rows.withIndex()) {
        if (row.isEmpty()) continue
        val geometry = HitRowGeometry(
            rowIndex = rIdx,
            rowCount = rowCount,
            totalW = totalW,
            verticalMetrics = verticalMetrics,
            gap = gap,
            edgePad = edgePad
        )
        val hasWeightedKeys = row.any { it.weight > 0f && it.weight.isFinite() }
        idSeq = if (hasWeightedKeys) {
            appendWeightedRowCells(out, row, geometry, occupiedColsByRow, idSeq)
        } else {
            appendLegacySpanRowCells(out, row, geometry, occupiedColsByRow, idSeq)
        }
    }
    return out
}

private fun resolveRowSpanAndMarkOccupied(
    spec: KeySpec,
    geometry: HitRowGeometry,
    colStart: Int,
    span: Int,
    occupiedColsByRow: Array<HashSet<Int>>
): Int {
    val effectiveRowSpan = spec.rowSpan.coerceAtLeast(1).coerceAtMost(geometry.rowCount - geometry.rowIndex)
    if (effectiveRowSpan > 1) {
        for (futureRow in (geometry.rowIndex + 1) until (geometry.rowIndex + effectiveRowSpan)) {
            for (c in colStart until (colStart + span)) {
                occupiedColsByRow[futureRow].add(c)
            }
        }
    }
    return effectiveRowSpan
}

private fun appendWeightedRowCells(
    out: MutableList<HitCell>,
    row: List<KeySpec>,
    geometry: HitRowGeometry,
    occupiedColsByRow: Array<HashSet<Int>>,
    startId: Int
): Int {
    fun effectiveWeight(spec: KeySpec): Float =
        if (spec.weight > 0f && spec.weight.isFinite()) spec.weight else spec.span.coerceAtLeast(1).toFloat()

    val occupiedCols = occupiedColsByRow[geometry.rowIndex]
    val occupiedCount = occupiedCols.size
    val totalWeight = (row.sumOf { effectiveWeight(it).toDouble() }.toFloat() + occupiedCount).coerceAtLeast(1f)
    val slotCount = row.size + occupiedCount
    val gapCount = (slotCount - 1).coerceAtLeast(0)
    val availableWidth = (geometry.totalW - 2f * geometry.edgePad - geometry.gap * gapCount).coerceAtLeast(0f)
    val unitSlotW = availableWidth / totalWeight

    var idSeq = startId
    var xCursor = geometry.edgePad
    var colCursor = 0
    for (spec in row) {
        while (colCursor in occupiedCols) {
            xCursor += unitSlotW + geometry.gap
            colCursor++
        }
        val w = effectiveWeight(spec)
        val span = spec.span.coerceAtLeast(1)
        val cellW = availableWidth * (w / totalWeight)
        val effectiveRowSpan = resolveRowSpanAndMarkOccupied(spec, geometry, colCursor, span, occupiedColsByRow)
        val cellH = geometry.spanHeight(effectiveRowSpan)
        out.add(
            HitCell(
                id = idSeq++,
                row = geometry.rowIndex,
                colStart = colCursor,
                span = span,
                rowSpan = effectiveRowSpan,
                rect = Rect(xCursor, geometry.top, xCursor + cellW, geometry.top + cellH),
                spec = spec
            )
        )
        xCursor += cellW + geometry.gap
        colCursor += span
    }
    return idSeq
}

private fun appendLegacySpanRowCells(
    out: MutableList<HitCell>,
    row: List<KeySpec>,
    geometry: HitRowGeometry,
    occupiedColsByRow: Array<HashSet<Int>>,
    startId: Int
): Int {
    val occupiedCols = occupiedColsByRow[geometry.rowIndex]
    var simCol = 0
    for (spec in row) {
        while (simCol in occupiedCols) simCol++
        simCol += spec.span.coerceAtLeast(1)
    }
    while (simCol in occupiedCols) simCol++
    val totalCols = maxOf(simCol, (occupiedCols.maxOrNull() ?: -1) + 1).coerceAtLeast(1)
    val unitW = ((geometry.totalW - 2f * geometry.edgePad - geometry.gap * (totalCols - 1)) / totalCols)
        .coerceAtLeast(8f)
    var idSeq = startId
    var colCursor = 0
    for (spec in row) {
        while (colCursor in occupiedCols) colCursor++
        val span = spec.span.coerceAtLeast(1)
        val effectiveRowSpan = resolveRowSpanAndMarkOccupied(spec, geometry, colCursor, span, occupiedColsByRow)
        val left = geometry.edgePad + colCursor * (unitW + geometry.gap)
        val w = span * unitW + (span - 1) * geometry.gap
        val h = geometry.spanHeight(effectiveRowSpan)
        out.add(
            HitCell(
                id = idSeq++,
                row = geometry.rowIndex,
                colStart = colCursor,
                span = span,
                rowSpan = effectiveRowSpan,
                rect = Rect(left, geometry.top, left + w, geometry.top + h),
                spec = spec
            )
        )
        colCursor += span
    }
    return idSeq
}

private fun findCellAt(cells: List<HitCell>, pos: Offset, maxSnapDistSq: Float = 400f): HitCell? {
    // Exact hit first
    for (c in cells) {
        if (c.rect.contains(pos)) return c
    }
    // Nearest cell within small margin (absorbs inter-key gap so blind-typing never misses!)
    var best: HitCell? = null
    var bestDistSq = Float.MAX_VALUE
    for (c in cells) {
        val cx = pos.x.coerceIn(c.rect.left, c.rect.right)
        val cy = pos.y.coerceIn(c.rect.top, c.rect.bottom)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val d2 = dx * dx + dy * dy
        if (d2 < bestDistSq && d2 <= maxSnapDistSq) {
            bestDistSq = d2
            best = c
        }
    }
    return best
}
